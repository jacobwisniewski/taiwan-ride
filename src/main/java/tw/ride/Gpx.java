package tw.ride;

import java.io.*;
import java.util.List;
import org.maplibre.geojson.*;

final class Gpx {
  static final String MIME = "application/gpx+xml";

  static void write(Network.Ride ride, OutputStream stream) throws IOException {
    BufferedWriter out =
        new BufferedWriter(new OutputStreamWriter(stream, java.nio.charset.StandardCharsets.UTF_8));
    out.write(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<gpx version=\"1.1\" creator=\"Taiwan Ride\""
            + " xmlns=\"http://www.topografix.com/GPX/1/1\">\n"
            + "<trk><name>Taiwan Ride</name><type>cycling</type><trkseg>\n");
    int sample = 0, leg = -1, count = 0;
    Point previous = null;
    for (Feature f : ride.lines) {
      int index = f.hasProperty("leg") ? f.getNumberProperty("leg").intValue() : 0;
      List<Point> pts = ((LineString) f.geometry()).coordinates();
      // Stress sections share a vertex. Each separate leg has its own elevation samples.
      for (int i = index == leg ? 1 : 0; i < pts.size(); i++) {
        Point p = pts.get(i);
        int height = sample++;
        if (p.equals(previous)) continue;
        previous = p;
        count++;
        out.write("<trkpt lat=\"" + p.latitude() + "\" lon=\"" + p.longitude() + "\">");
        if (!ride.profile.isEmpty()) {
          if (height >= ride.profile.size()) throw new IOException("Missing elevation");
          out.write("<ele>" + Math.round(ride.profile.get(height)[1]) + "</ele>");
        }
        out.write("</trkpt>\n");
      }
      leg = index;
    }
    if (count < 2 || !ride.profile.isEmpty() && sample != ride.profile.size())
      throw new IOException("Incomplete track");
    out.write("</trkseg></trk></gpx>\n");
    out.flush();
  }
}
