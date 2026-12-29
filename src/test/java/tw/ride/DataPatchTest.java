package tw.ride;

import static org.junit.Assert.*;

import org.json.*;
import org.junit.Test;

public class DataPatchTest {
  @Test
  public void applyAdditivePatch() throws Exception {
    String places = "[121,25,0,\"A\",\"OSM\",\"\",\"\"]\n";
    String waypoints = "[121,25,1,\"B\",\"Komoot\",\"\",\"\"]\n";
    JSONObject notes = new JSONObject().put("k1", new JSONObject().put("likes", 1));
    JSONObject photos = new JSONObject().put("k1", new JSONArray().put("https://a/1"));
    String patch =
        new JSONObject().put("op", "places").put("lines", new JSONArray().put("[122,26,0,\"C\",\"OSM\",\"\",\"\"]")).toString()
            + "\n"
            + new JSONObject().put("op", "waypoints").put("lines", new JSONArray().put("[122,26,1,\"D\",\"Komoot\",\"\",\"\"]")).toString()
            + "\n"
            + new JSONObject().put("op", "notes").put("entries", new JSONObject().put("k2", new JSONObject().put("likes", 2))).toString()
            + "\n"
            + new JSONObject().put("op", "photos").put("entries", new JSONObject().put("k2", new JSONArray().put("https://a/2"))).toString()
            + "\n";
    DataPatch.Result result = DataPatch.apply(patch, places, waypoints, notes.toString(), photos.toString());
    assertEquals(2, result.places.trim().split("\n").length);
    assertTrue(result.places.endsWith("\"C\",\"OSM\",\"\",\"\"]\n"));
    assertEquals(2, result.waypoints.trim().split("\n").length);
    assertEquals(2, new JSONObject(result.notes).getJSONObject("k2").getInt("likes"));
    assertEquals(1, new JSONObject(result.photos).getJSONArray("k2").length());
  }

  @Test
  public void rejectDuplicateOrUnknownOperations() throws Exception {
    String empty = "";
    String patch = new JSONObject().put("op", "notes").put("entries", new JSONObject().put("k", 1)).toString();
    assertThrows(Exception.class, () -> DataPatch.apply(patch, empty, empty, "{\"k\":0}", "{}"));
    assertThrows(Exception.class, () -> DataPatch.apply("{\"op\":\"nope\"}\n", empty, empty, "{}", "{}"));
    assertThrows(Exception.class, () -> DataPatch.apply(new JSONObject().put("op", "places").put("lines", new JSONArray().put("a\nb")).toString(), empty, empty, "{}", "{}"));
  }
}
