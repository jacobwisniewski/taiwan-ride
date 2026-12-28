package tw.ride;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.maplibre.geojson.Point;
import org.w3c.dom.*;

public class GpxTest {
  static NodeList track(Network.Ride ride) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Gpx.write(ride, out);
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    return factory
        .newDocumentBuilder()
        .parse(new ByteArrayInputStream(out.toByteArray()))
        .getElementsByTagNameNS("http://www.topografix.com/GPX/1/1", "trkpt");
  }

  @Test
  public void multiStopLoopPreservesElevationAndJoins() throws Exception {
    Point a = Point.fromLngLat(121, 25),
        b = Point.fromLngLat(121.1, 25),
        c = Point.fromLngLat(121.2, 25);
    Network.Ride first = new Network.Ride(),
        second = new Network.Ride(),
        route = new Network.Ride();
    first.lines.add(Network.line(Arrays.asList(a, b), 1));
    first.lines.add(Network.line(Arrays.asList(b, c), 2));
    second.lines.add(Network.line(Arrays.asList(c, a), 1));
    first.profile.addAll(
        Arrays.asList(new double[] {0, 4}, new double[] {1, 6}, new double[] {2, 8}));
    second.profile.addAll(Arrays.asList(new double[] {0, 8}, new double[] {1, 4}));
    route.append(first, 0);
    route.append(second, 1);
    NodeList pts = track(route);
    assertEquals(4, pts.getLength());
    for (int i = 0; i < 4; i++) {
      Element p = (Element) pts.item(i);
      assertEquals(
          new double[] {121, 121.1, 121.2, 121}[i], Double.parseDouble(p.getAttribute("lon")), 0);
      assertEquals(new String[] {"4", "6", "8", "4"}[i], p.getTextContent());
    }
  }

  @Test
  public void onlineTrackOmitsUnknownHeights() throws Exception {
    Network.Ride r = new Network.Ride();
    r.lines.add(
        Network.line(Arrays.asList(Point.fromLngLat(121, 25), Point.fromLngLat(121, 24)), 0));
    NodeList pts = track(r);
    assertEquals(2, pts.getLength());
    assertEquals("", pts.item(1).getTextContent());
  }
}
