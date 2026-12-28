package tw.ride;

import java.util.*;
import org.json.*;
import org.maplibre.geojson.*;

final class Network {
  static final double[][] WEIGHTS = {{0, 1, 1.25, 5, 18}, {0, 1, 1.1, 1.7, 3}, {0, 1, 1, 1, 1}};
  final List<Feature> roads = new ArrayList<>();
  final List<List<Edge>> adj = new ArrayList<>();
  final List<Point> points = new ArrayList<>();

  static class Edge {
    int from, to, k;
    double d;

    Edge(int a, int b, int k, double d) {
      from = a;
      to = b;
      this.k = k;
      this.d = d;
    }
  }

  static Feature line(List<Point> pts, int level) {
    Feature f = Feature.fromGeometry(LineString.fromLngLats(pts));
    f.addNumberProperty("level", level);
    return f;
  }

  Network(String raw) throws JSONException {
    JSONArray root = new JSONArray(raw.substring(raw.indexOf('['), raw.lastIndexOf(']') + 1));
    JSONArray coords = root.getJSONArray(0), ways = root.getJSONArray(1);
    for (int i = 0; i < coords.length(); i++) {
      JSONArray c = coords.getJSONArray(i);
      points.add(Point.fromLngLat(c.getDouble(1), c.getDouble(0)));
      adj.add(new ArrayList<>());
    }
    for (int i = 0; i < ways.length(); i++) {
      JSONArray row = ways.getJSONArray(i), ids = row.getJSONArray(3);
      int k = row.getInt(0);
      List<Point> path = new ArrayList<>();
      for (int j = 0; j < ids.length(); j++) {
        int b = ids.getInt(j);
        path.add(points.get(b));
        if (j == 0) continue;
        int a = ids.getInt(j - 1);
        double d = distance(points.get(a), points.get(b));
        adj.get(a).add(new Edge(a, b, k, d));
        if (row.getInt(1) == 0) adj.get(b).add(new Edge(b, a, k, d));
      }
      if (path.size() > 1) roads.add(line(path, k));
    }
  }

  static double distance(Point a, Point b) {
    return 111200
        * Math.hypot(
            a.latitude() - b.latitude(),
            (a.longitude() - b.longitude()) * Math.cos(Math.toRadians(a.latitude())));
  }

  int snap(Point p) {
    int id = -1;
    double best = 180;
    for (int i = 0; i < points.size(); i++) {
      double d = distance(points.get(i), p);
      if (d < best) {
        id = i;
        best = d;
      }
    }
    return id;
  }

  static class Ride {
    List<Feature> lines = new ArrayList<>();
    double[] totals = new double[5];
    double distance, minutes;
    String steps = "";
  }

  Ride solve(int a, int b, int mode) {
    double[] costs = new double[points.size()];
    Arrays.fill(costs, Double.POSITIVE_INFINITY);
    costs[a] = 0;
    Edge[] prev = new Edge[costs.length];
    PriorityQueue<double[]> q = new PriorityQueue<>(Comparator.comparingDouble(x -> x[0]));
    q.add(new double[] {0, a});
    while (!q.isEmpty()) {
      double[] item = q.poll();
      int u = (int) item[1];
      if (u == b) break;
      if (item[0] > costs[u]) continue;
      for (Edge e : adj.get(u)) {
        double cost = item[0] + e.d * WEIGHTS[mode][e.k];
        if (cost >= costs[e.to]) continue;
        costs[e.to] = cost;
        prev[e.to] = e;
        q.add(new double[] {cost, e.to});
      }
    }
    if (prev[b] == null) return null;
    Ride ride = new Ride();
    for (int v = b; v != a; ) {
      Edge e = prev[v];
      ride.totals[e.k] += e.d;
      ride.distance += e.d;
      ride.lines.add(line(Arrays.asList(points.get(e.from), points.get(v)), e.k));
      v = e.from;
    }
    ride.minutes = ride.distance / 250;
    return ride;
  }
}
