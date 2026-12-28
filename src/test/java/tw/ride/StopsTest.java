package tw.ride;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;
import org.maplibre.geojson.Point;

public class StopsTest {
  @Test
  public void joinsInTravelOrderWithoutChangingCachedLeg() {
    Network.Ride route = new Network.Ride(), leg = new Network.Ride();
    leg.distance = 100;
    leg.minutes = 2;
    leg.ascent = 15;
    leg.totals[1] = 100;
    leg.profile.add(new double[] {0, 10});
    leg.profile.add(new double[] {100, 25});
    leg.lines.add(
        Network.line(Arrays.asList(Point.fromLngLat(121, 25), Point.fromLngLat(121.001, 25)), 1));
    route.append(leg, 0);
    route.append(leg, 1);
    assertEquals(200, route.distance, 0);
    assertEquals(30, route.ascent);
    assertEquals(4, route.minutes, 0);
    assertEquals(200, route.totals[1], 0);
    assertEquals(200, route.profile.get(3)[0], 0);
    assertEquals(100, leg.profile.get(1)[0], 0);
    assertEquals(1, route.lines.get(1).getNumberProperty("leg").intValue());
    assertFalse(leg.lines.get(0).hasProperty("leg"));
  }
}
