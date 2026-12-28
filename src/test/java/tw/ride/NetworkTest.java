package tw.ride;

import static org.junit.Assert.*;
import static tw.ride.Network.*;

import java.io.*;
import java.util.*;
import org.junit.Test;
import org.maplibre.geojson.Point;

public class NetworkTest {
  static Network.Ride old(Network n, int a, int b, int mode) {
    if (a < 0 || b < 0 || a == b) return null;
    float[] cost = new float[n.count];
    Arrays.fill(cost, Float.POSITIVE_INFINITY);
    cost[a] = 0;
    int[] parent = new int[n.count];
    int[] prev = new int[n.count];
    PriorityQueue<Entry> q = new PriorityQueue<>();
    q.add(new Entry(a, 0, 0));
    while (!q.isEmpty()) {
      Entry cur = q.poll();
      int u = cur.id;
      if (u == b) break;
      if (cur.cost > cost[u]) continue;
      for (int j = n.first(u); j < n.first(u + 1); j++) {
        int e = n.data.get(n.edges + j), v = e & MASK, k = 1 + (e >>> 26 & 3);
        if (cost[v] <= cur.cost) continue;
        float value =
            (float) (cur.cost + n.length(u, v) * (mode == 1 && k == 4 ? 3 : WEIGHTS[mode][k]));
        if (value >= cost[v]) continue;
        prev[v] = j;
        parent[v] = u;
        cost[v] = value;
        q.add(new Entry(v, value, n.estimate(v, b)));
      }
    }
    if (!Float.isFinite(cost[b])) return null;
    int[] path = new int[n.first(n.count)];
    for (int v = b; v != a; v = parent[v]) path[prev[v]] = parent[v] == a ? -1 : prev[parent[v]];
    return n.trace(a, prev[b], path);
  }

  @Test
  public void nationalCoverage() throws Exception {
    File cache = new File("build/test-road-network");
    cache.delete();
    Network n = new Network(new FileInputStream("src/main/assets/taiwan.pack"), cache);
    n.terrain = new Terrain(new FileInputStream("src/main/assets/heights.bin"), n.count);
    n.readGrades(new FileInputStream("src/main/assets/grades.bin"));
    assertTrue(n.count > 4000000);
    for (double[] pair :
        new double[][] {
          {121.517, 25.047, 120.3, 22.63},
          {121.61, 23.98, 121.15, 22.755},
          {121.517, 25.047, 121.61, 23.98},
          {120.3, 22.63, 121.15, 22.755},
          {121.51, 25.04, 121.53, 25.05}
        }) {
      int a = n.snap(Point.fromLngLat(pair[0], pair[1])),
          b = n.snap(Point.fromLngLat(pair[2], pair[3]));
      double last = Double.MAX_VALUE;
      for (int mode = 0; mode < 3; mode++) {
        Network.Ride r = n.solve(a, b, mode);
        assertNotNull(r);
        if (mode < 2) {
          Network.Ride moderate = r;
          for (int h = 1; h >= 0; h--) {
            Network.Ride alt = n.solve(a, b, mode, h, () -> false);
            assertNotNull(alt);
            alt = Hills.choose(r, alt);
            if (h == 1) moderate = alt;
            else if (alt == r) alt = moderate;
            assertTrue(alt.totals[4] <= r.totals[4] + Math.max(100, r.totals[4] * .02));
            assertTrue(alt.maxGrade < 25);
            assertTrue(alt.minutes > 0);
            System.out.printf(
                "H %d %d %d %.1f %.1f %d %d %.0f %.0f %.0f %.0f %.1f%n",
                a,
                mode,
                h,
                r.distance / 1000,
                alt.distance / 1000,
                r.ascent,
                alt.ascent,
                r.totals[4],
                alt.totals[4],
                r.steep,
                alt.steep,
                alt.maxGrade);
          }
        }

        if (pair[0] == 121.51) {
          org.w3c.dom.NodeList pts = GpxTest.track(r);
          assertEquals(r.profile.size(), pts.getLength());
          assertEquals(
              n.point(a).longitude(),
              Double.parseDouble(((org.w3c.dom.Element) pts.item(0)).getAttribute("lon")),
              1e-7);
          assertEquals(
              n.point(b).latitude(),
              Double.parseDouble(
                  ((org.w3c.dom.Element) pts.item(pts.getLength() - 1)).getAttribute("lat")),
              1e-7);
        }
        assertTrue(r.ascent > 0);
        System.out.println("climb " + r.ascent);
        Network.Ride base = old(n, a, b, mode);
        if (mode < 2) {
          assertTrue(r.turns <= base.turns);
          assertTrue(r.difficult <= base.difficult);
          assertTrue(r.totals[4] <= base.totals[4] + 100);
          assertTrue(r.distance < base.distance * 1.1);
        }
        System.out.printf(
            "%d %d %.1f %.1f %d %d %d %d %.0f %.0f%n",
            a,
            mode,
            base.distance / 1000,
            r.distance / 1000,
            base.turns,
            r.turns,
            base.difficult,
            r.difficult,
            base.totals[4],
            r.totals[4]);
        assertTrue(r.distance > 3000);
        assertEquals(r.distance, java.util.Arrays.stream(r.totals).sum(), 0.1);
        if (mode == 2) assertTrue(r.distance <= last + 1);
        last = r.distance;
      }
    }
    for (double[] p :
        new double[][] {
          {119.566, 23.566},
          {118.318, 24.432},
          {119.95, 26.16},
          {121.470283, 22.675331},
          {121.51, 22.055},
          {120.37, 22.34}
        }) assertTrue(n.snap(Point.fromLngLat(p[0], p[1])) >= 0);
    assertTrue(n.roads(121.51, 25.04, 121.53, 25.05, 14).length() > 500);
  }
}
