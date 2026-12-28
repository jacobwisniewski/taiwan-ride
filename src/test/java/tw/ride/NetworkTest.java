package tw.ride;

import static org.junit.Assert.*;

import java.io.*;
import org.junit.Test;
import org.maplibre.geojson.Point;

public class NetworkTest {
  @Test
  public void nationalCoverage() throws Exception {
    File cache = new File("build/test-road-network");
    cache.delete();
    Network n = new Network(new FileInputStream("src/main/assets/taiwan.pack"), cache);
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
