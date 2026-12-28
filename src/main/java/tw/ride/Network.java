package tw.ride;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.maplibre.geojson.*;

final class Network {
  static final double[][] WEIGHTS = {{0, 1, 1.25, 5, 18}, {0, 1, 1.1, 1.7, 3}, {0, 1, 1, 1, 1}};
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
    List<Feature> lines = new ArrayList<>();
    double[] totals = new double[5];
    double distance, minutes;
    String steps = "";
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

  Ride solve(int a, int b, int mode) {
    if (a < 0 || b < 0 || a == b) return null;
    float[] cost = new float[count];
    Arrays.fill(cost, Float.POSITIVE_INFINITY);
    cost[a] = 0;
    int[] prev = new int[count];
    PriorityQueue<Entry> q = new PriorityQueue<>();
    q.add(new Entry(a, 0, 0));
    while (!q.isEmpty()) {
      Entry cur = q.poll();
      int u = cur.id;
      if (u == b) break;
      if (cur.cost > cost[u]) continue;
      for (int j = first(u); j < first(u + 1); j++) {
        int e = data.get(edges + j), v = e & MASK, k = 1 + (e >>> 26 & 3);
        if (cost[v] <= cur.cost) continue;
        float value = (float) (cur.cost + length(u, v) * WEIGHTS[mode][k]);
        if (value >= cost[v]) continue;
        prev[v] = u | (k << 26);
        cost[v] = value;
        q.add(new Entry(v, value, estimate(v, b)));
      }
    }
    if (!Float.isFinite(cost[b])) return null;
    Ride r = new Ride();
    List<Point> path = new ArrayList<>();
    int level = 0;
    for (int v = b; v != a; ) {
      int u = prev[v] & MASK, k = prev[v] >>> 26;
      if (level != k) {
        if (level != 0) r.lines.add(line(path, level));
        level = k;
        path = new ArrayList<>();
        path.add(point(v));
      }
      path.add(point(u));
      double d = length(u, v);
      r.totals[k] += d;
      r.distance += d;
      v = u;
    }
    r.lines.add(line(path, level));
    r.minutes = r.distance / 250;
    return r;
  }
}
