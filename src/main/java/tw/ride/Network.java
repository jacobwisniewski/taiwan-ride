package tw.ride;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.maplibre.geojson.*;

final class Network {
  static final double[][] WEIGHTS = {{0, 1, 1.25, 5, 18}, {0, 1, 1.1, 1.7, 3.5}, {0, 1, 1, 1, 1}};
  Terrain terrain;
  byte[] grades;

  void readGrades(InputStream stream) throws IOException {
    grades = new byte[first(count)];
    try (DataInputStream in = new DataInputStream(stream)) {
      in.readFully(grades);
      if (in.read() != -1) throw new IOException("Grade count mismatch");
    }
  }

  double weight(int edge, int mode, int hills) {
    double w = WEIGHTS[mode][level(edge)];
    if (mode == 2 || grades == null || hills == Hills.IGNORE) return w;
    return w + Hills.penalty[hills][50 + grades[edge]];
  }

  final IntBuffer data;
  final int count, xy, offset, edges;
  final int[] keys, starts;
  static final int MASK = (1 << 26) - 1, REVERSE = 1 << 28;

  Network(InputStream compressed, File cache) throws IOException {
    try (InputStream in = compressed) {
      if (!cache.exists()) {
        File temp = File.createTempFile("roads", ".tmp", cache.getParentFile());
        try {
          try (GZIPInputStream zip = new GZIPInputStream(in, 65536);
              OutputStream out = new FileOutputStream(temp)) {
            byte[] buf = new byte[131072];
            for (int n; (n = zip.read(buf)) != -1; ) out.write(buf, 0, n);
          }
          if (!temp.renameTo(cache)) throw new IOException();
        } finally {
          temp.delete();
        }
      }
    }
    try (FileChannel channel = new FileInputStream(cache).getChannel()) {
      data = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).asIntBuffer();
    }
    count = data.get();
    keys = new int[data.get()];
    starts = new int[keys.length + 1];
    data.get(keys);
    data.get(starts);
    xy = data.position();
    offset = xy + 2 * count;
    edges = offset + count + 1;
  }

  int lat(int i) {
    return data.get(xy + 2 * i);
  }

  int lon(int i) {
    return data.get(xy + 2 * i + 1);
  }

  int first(int i) {
    return data.get(offset + i);
  }

  Point point(int i) {
    return Point.fromLngLat(lon(i) * 1e-6, lat(i) * 1e-6);
  }

  int lower(int key) {
    int i = Arrays.binarySearch(keys, key);
    return i < 0 ? ~i : i;
  }

  int snap(Point p) {
    int y = (int) (p.latitude() * 1e6), x = (int) (p.longitude() * 1e6), id = -1;
    double best = 180;
    for (int row = y / 20000 - 1; row <= y / 20000 + 1; row++) {
      int key = row * 10000 + x / 20000;
      int end = starts[lower(key + 2)];
      for (int i = starts[lower(key - 1)]; i < end; i++) {
        double d = Math.hypot((lat(i) - y) * .1112, (lon(i) - x) * .1015);
        if (d < best) {
          best = d;
          id = i;
        }
      }
    }
    return id;
  }

  // Produce only the visible segments. Each colour uses a single MultiLineString.
  String roads(double west, double south, double east, double north, double zoom) {
    StringBuilder[] lines = new StringBuilder[4];
    for (int k = 0; k < 4; k++) lines[k] = new StringBuilder();
    int left = (int) (west * 1e6),
        right = (int) (east * 1e6),
        top = (int) (north * 1e6),
        bottom = (int) (south * 1e6);
    for (int row = bottom / 20000 - 1; row <= top / 20000 + 1; row++) {
      int end = starts[lower(row * 10000 + right / 20000 + 2)];
      for (int a = starts[lower(row * 10000 + left / 20000 - 1)]; a < end; a++) {
        int y = lat(a), x = lon(a);
        for (int j = first(a); j < first(a + 1); j++) {
          int edge = data.get(edges + j), k = edge >>> 26 & 3;
          if ((edge & REVERSE) != 0 || zoom < 12 && k == 1 || zoom < 10 && k != 3) continue;
          int b = edge & MASK, u = lon(b), v = lat(b);
          if (x < left && u < left
              || x > right && u > right
              || y < bottom && v < bottom
              || y > top && v > top) continue;
          StringBuilder s = lines[k];
          if (s.length() > 0) s.append(',');
          s.append("[[")
              .append(x / 1e6)
              .append(',')
              .append(y / 1e6)
              .append("],[")
              .append(u / 1e6)
              .append(',')
              .append(v / 1e6)
              .append("]]");
        }
      }
    }
    StringBuilder json = new StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[");
    boolean comma = false;
    for (int k = 0; k < 4; k++)
      if (lines[k].length() > 0) {
        if (comma) json.append(',');
        comma = true;
        json.append("{\"type\":\"Feature\",\"properties\":{\"level\":")
            .append(k + 1)
            .append("},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[")
            .append(lines[k])
            .append("]}}");
      }
    return json.append("]}").toString();
  }

  static Feature line(List<Point> pts, int level) {
    Feature f = Feature.fromGeometry(LineString.fromLngLats(pts));
    f.addNumberProperty("level", level);
    return f;
  }

  static class Ride {
    int ascent;
    double descent, maxGrade, steep;
    final List<double[]> climbs = new ArrayList<>();
    final List<double[]> profile = new ArrayList<>();
    List<Feature> lines = new ArrayList<>();
    double[] totals = new double[5];
    double distance, minutes, longest;
    int turns, crossings, difficult;
    String steps = "";

    void append(Ride part, int index) {
      for (Feature line : part.lines) {
        Feature copy = Feature.fromGeometry(line.geometry());
        copy.addNumberProperty("level", line.getNumberProperty("level"));
        copy.addNumberProperty("leg", index);
        lines.add(copy);
      }
      for (int k = 1; k <= 4; k++) totals[k] += part.totals[k];
      for (double[] sample : part.profile)
        profile.add(new double[] {distance + sample[0], sample[1]});
      for (double[] c : part.climbs) climbs.add(new double[] {distance + c[0], distance + c[1]});
      descent += part.descent;
      maxGrade = Math.max(maxGrade, part.maxGrade);
      steep += part.steep;
      distance += part.distance;
      minutes += part.minutes;
      ascent += part.ascent;
      turns += part.turns;
      crossings += part.crossings;
      difficult += part.difficult;
      longest = Math.max(longest, part.longest);
      steps += part.steps;
    }
  }

  double length(int a, int b) {
    return Math.hypot(
        (lat(a) - lat(b)) * .1112,
        (lon(a) - lon(b)) * .1112 * Math.cos(lat(a) * Math.PI / 180000000));
  }

  double estimate(int a, int b) {
    return Math.hypot((lat(a) - lat(b)) * .111, (lon(a) - lon(b)) * .099);
  }

  static class Entry implements Comparable<Entry> {
    int id;
    float cost;
    double score;

    Entry(int i, float c, double h) {
      id = i;
      cost = c;
      score = c + h;
    }

    public int compareTo(Entry other) {
      return Double.compare(score, other.score);
    }
  }

  static final int ROAD = 0xffffff,
      JUNCTION = 1 << 24,
      BUSY = 1 << 25,
      SIGNAL = 1 << 26,
      WIDE = 1 << 27,
      RESTRICTED = 1 << 28;
  static final int TURN = 1, CROSS = 2, HARD = 4;

  int to(int edge) {
    return data.get(edges + edge) & MASK;
  }

  int level(int edge) {
    return 1 + (data.get(edges + edge) >>> 26 & 3);
  }

  int info(int edge) {
    return data.get(edges + first(count) + edge);
  }

  boolean blocked(int in, int out) {
    if ((info(in) & RESTRICTED) == 0) return false;
    int base = edges + 2 * first(count), lo = 0, hi = (data.limit() - base) / 2;
    while (lo < hi) {
      int mid = (lo + hi) >>> 1, pos = base + 2 * mid;
      int x = data.get(pos), y = data.get(pos + 1);
      if (x == in && y == out) return true;
      if (x < in || x == in && y < out) lo = mid + 1;
      else hi = mid;
    }
    return false;
  }

  // Upper bits hold weighted metres. Low bits describe the manoeuvre for the ride summary.
  static int movement(
      int from,
      int next,
      int before,
      int after,
      double angle,
      boolean reverse,
      boolean shortBlock) {
    if (reverse) return (1000 << 3) | TURN | HARD;
    if ((from & JUNCTION) == 0) return 0;
    boolean changed = (from & ROAD) != (next & ROAD);
    double bend = Math.abs(angle);
    boolean turn = bend >= 35 && (changed || bend >= 70);
    boolean crossing = (from & BUSY) != 0 && before < 3 && after < 3 && bend < 45;
    boolean entry = after >= 3 && (before < 3 || turn);
    boolean left = turn && angle > 0 && (before >= 3 || after >= 3);
    boolean wide = left && ((from | next) & WIDE) != 0;
    boolean light = (from & SIGNAL) != 0;
    int risk = wide ? 500 : crossing ? 300 : left ? 250 : entry ? 150 : 0;
    if (light) risk /= 3;
    int effort = turn ? (changed ? 50 : 20) : changed && bend >= 15 ? 12 : 0;
    if (turn && shortBlock) effort += 25;
    return ((risk + effort) << 3)
        | (turn ? TURN : 0)
        | (crossing ? CROSS : 0)
        | (risk >= 100 ? HARD : 0);
  }

  int manoeuvre(int a, int u, int in, int out) {
    int v = to(out), from = info(in);
    if (a != v && (from & JUNCTION) == 0) return 0;
    double east = (lon(u) - lon(a)) * .91, north = lat(u) - lat(a);
    double x = (lon(v) - lon(u)) * .91, y = lat(v) - lat(u);
    double angle = Math.toDegrees(Math.atan2(east * y - north * x, east * x + north * y));
    return movement(
        from,
        info(out),
        level(in),
        level(out),
        angle,
        a == v,
        east * east + north * north < 200000);
  }

  // A state is the directed edge used to reach a junction. Two approaches can
  // have different allowed exits and costs even when they end at the same point.
  Ride solve(int a, int b, int mode) {
    return solve(a, b, mode, Hills.IGNORE, () -> false);
  }

  Ride solve(int a, int b, int mode, int hills, java.util.function.BooleanSupplier cancelled) {
    if (a < 0 || b < 0 || a == b) return null;
    int size = first(count);
    float[] costs = new float[size];
    Arrays.fill(costs, Float.POSITIVE_INFINITY);
    int[] prev = new int[size];
    PriorityQueue<Entry> queue = new PriorityQueue<>();
    for (int j = first(a); j < first(a + 1); j++) {
      int v = to(j);
      prev[j] = -1;
      costs[j] = (float) (length(a, v) * weight(j, mode, hills));
      queue.add(new Entry(j, costs[j], estimate(v, b)));
    }
    while (!queue.isEmpty()) {
      if (cancelled.getAsBoolean()) return null;
      Entry cur = queue.poll();
      int in = cur.id, u = to(in);
      if (cur.cost > costs[in]) continue;
      if (u == b) return trace(a, in, prev);
      int parent = prev[in] < 0 ? a : to(prev[in]);
      for (int j = first(u); j < first(u + 1); j++) {
        if (costs[j] <= cur.cost || blocked(in, j)) continue;
        int v = to(j);
        double penalty = mode == 2 ? 0 : (manoeuvre(parent, u, in, j) >>> 3) * (mode == 0 ? 1 : .6);
        float value = (float) (cur.cost + length(u, v) * weight(j, mode, hills) + penalty);
        if (value >= costs[j]) continue;
        prev[j] = in;
        costs[j] = value;
        queue.add(new Entry(j, value, estimate(v, b)));
      }
    }
    return null;
  }

  Ride trace(int start, int last, int[] prev) {
    Ride r = new Ride();
    Terrain.Gain gain = terrain == null ? null : new Terrain.Gain(terrain.heights.get(to(last)));
    List<Point> path = new ArrayList<>();
    int level = 0;
    if (terrain != null) r.profile.add(new double[] {0, terrain.heights.get(to(last))});
    double run = 0;
    for (int j = last; j >= 0; j = prev[j]) {
      int i = prev[j], v = to(j), u = i < 0 ? start : to(i), k = level(j);
      if (level != k) {
        if (level != 0) {
          Collections.reverse(path);
          r.lines.add(line(path, level));
        }
        level = k;
        path = new ArrayList<>();
        path.add(point(v));
      }
      path.add(point(u));
      if (gain != null) gain.add(terrain.heights.get(u));
      double d = length(u, v);
      r.totals[k] += d;
      r.distance += d;
      if (terrain != null) r.profile.add(new double[] {r.distance, terrain.heights.get(u)});
      run += d;
      if (i < 0) break;
      int flags = manoeuvre(prev[i] < 0 ? start : to(prev[i]), u, i, j);
      if ((flags & TURN) != 0) {
        r.turns++;
        r.longest = Math.max(r.longest, run);
        run = 0;
      }
      if ((flags & CROSS) != 0) r.crossings++;
      if ((flags & HARD) != 0) r.difficult++;
    }
    r.longest = Math.max(r.longest, run);
    Collections.reverse(path);
    r.lines.add(line(path, level));
    Collections.reverse(r.lines);
    if (gain != null) r.ascent = gain.metres();
    Collections.reverse(r.profile);
    for (double[] sample : r.profile) sample[0] = r.distance - sample[0];
    r.minutes = r.distance / 250;
    Hills.measure(r);
    return r;
  }
}
