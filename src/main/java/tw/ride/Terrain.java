package tw.ride;

import java.io.*;
import java.nio.*;
import java.util.Locale;

final class Terrain {
  final ShortBuffer heights;

  Terrain(InputStream stream, int nodes) throws IOException {
    byte[] raw = new byte[2 * nodes];
    try (DataInputStream in = new DataInputStream(stream)) {
      in.readFully(raw);
      if (in.read() != -1) throw new IOException("Terrain size mismatch");
    }
    heights = ByteBuffer.wrap(raw).asShortBuffer();
  }

  // Trace visits the destination first. A drop in reverse is a forward climb.
  static class Gain {
    int peak, low, total;

    Gain(int height) {
      peak = low = height;
    }

    void add(int height) {
      if (height >= low + 5) {
        total += peak - low;
        peak = low = height;
      } else {
        low = Math.min(low, height);
        peak = Math.max(peak, height);
      }
    }

    int metres() {
      return total + peak - low;
    }
  }

  static String distance(Locale locale, double metres, String m, String km) {
    return metres > 1000
        ? String.format(locale, metres >= 10000 ? "%.1f %s" : "%.2f %s", metres / 1000, km)
        : String.format(locale, "%d %s", Math.round(metres), m);
  }
}
