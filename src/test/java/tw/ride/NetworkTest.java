package tw.ride;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import org.maplibre.geojson.Point;

public class NetworkTest {
  @Test
  public void oneWay() throws Exception {
    Network g =
        new Network("[[[25,121],[25,121.01],[25.005,121.005]],[[4,1,'',[0,1]],[1,1,'',[0,2,1]]]]");
    assertNull(g.solve(1, 0, 0));
    assertEquals(0, g.solve(0, 1, 0).totals[4], 0);
    assertTrue(g.solve(0, 1, 2).totals[4] > 0);
    assertEquals(-1, g.snap(Point.fromLngLat(0, 0)));
  }

  @Test
  public void cityRoutes() throws Exception {
    for (int i = 0; i < 6; i++) {
      Network n =
          new Network(
              new String(
                  Files.readAllBytes(new File("src/main/assets/city" + i + ".js").toPath())));
      assertTrue(n.roads.size() > 100);
      if (i == 0) {
        int a = n.snap(Point.fromLngLat(121.51, 25.04)),
            b = n.snap(Point.fromLngLat(121.53, 25.05));
        double[] high = {0, 57, 1082};
        for (int j = 0; j < 3; j++) assertEquals(high[j], n.solve(a, b, j).totals[4], 1);
      }
    }
  }
}
