package tw.ride;

import java.io.*;
import java.security.*;
import org.json.*;

final class Release {
  static final String REPO = "jacobwisniewski/taiwan-ride";
  final String version, url, digest;
  final long size;

  Release(JSONObject data) throws Exception {
    String tag = data.getString("tag_name");
    if (!tag.matches("v[0-9]+[.][0-9]+[.][0-9]+")
        || data.optBoolean("prerelease")
        || data.optBoolean("draft")) throw new IOException();
    version = tag.substring(1);
    url = "https://github.com/" + REPO + "/releases/download/" + tag + "/TaiwanRide.apk";
    JSONArray assets = data.getJSONArray("assets");
    for (int i = 0; i < assets.length(); i++) {
      JSONObject item = assets.getJSONObject(i);
      if (!url.equals(item.optString("browser_download_url"))) continue;
      size = item.getLong("size");
      digest = item.getString("digest");
      if (size <= 0 || size > 250000000 || !digest.matches("sha256:[0-9a-f]{64}"))
        throw new IOException();
      return;
    }
    throw new IOException();
  }

  boolean newer(String installed) {
    String[] a = version.split("[.]"), b = installed.split("[.]");
    for (int i = 0; i < 3; i++) {
      int d = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
      if (d != 0) return d > 0;
    }
    return false;
  }

  void copy(InputStream in, OutputStream out, java.util.function.IntConsumer progress)
      throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[65536];
    long total = 0;
    int last = -1;
    for (int n; (n = in.read(buf)) != -1; ) {
      total += n;
      if (total > size || Thread.currentThread().isInterrupted()) throw new IOException();
      out.write(buf, 0, n);
      md.update(buf, 0, n);
      int pct = (int) (100 * total / size);
      if (last != pct) {
        progress.accept(pct);
        last = pct;
      }
    }
    StringBuilder hex = new StringBuilder("sha256:");
    for (byte b : md.digest()) hex.append(String.format("%02x", b & 255));
    if (total != size || !digest.contentEquals(hex)) throw new IOException();
  }
}
