package tw.ride;

import static org.junit.Assert.*;

import java.io.*;
import org.json.*;
import org.junit.Test;

public class ReleaseTest {
  JSONObject metadata() throws Exception {
    JSONObject item =
        new JSONObject()
            .put(
                "browser_download_url",
                "https://github.com/jacobwisniewski/taiwan-ride/releases/download/v0.2.10/TaiwanRide.apk")
            .put("size", 3)
            .put(
                "digest",
                "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    return new JSONObject().put("tag_name", "v0.2.10").put("assets", new JSONArray().put(item));
  }

  @Test
  public void versions() throws Exception {
    Release r = new Release(metadata());
    assertTrue(r.newer("0.2.9"));
    assertFalse(r.newer("0.2.10"));
    assertFalse(r.newer("0.3.0"));
  }

  @Test
  public void verifyBytes() throws Exception {
    Release r = new Release(metadata());
    r.copy(new ByteArrayInputStream("abc".getBytes()), new ByteArrayOutputStream(), p -> {});
    for (String bad : new String[] {"ab", "abcd", "xyz"})
      assertThrows(
          IOException.class,
          () ->
              r.copy(
                  new ByteArrayInputStream(bad.getBytes()), new ByteArrayOutputStream(), p -> {}));
  }

  @Test
  public void rejectUntrustedAssets() throws Exception {
    JSONObject m = metadata();
    m.getJSONArray("assets")
        .getJSONObject(0)
        .put("browser_download_url", "https://example.org/TaiwanRide.apk");
    assertThrows(IOException.class, () -> new Release(m));
    assertThrows(IOException.class, () -> new Release(metadata().put("prerelease", true)));
  }
}
