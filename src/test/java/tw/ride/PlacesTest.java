package tw.ride;

import static org.junit.Assert.*;

import java.io.*;
import org.json.JSONArray;
import org.junit.Test;

public class PlacesTest {
  @Test
  public void requestSmallerImagesOnlyFromTheResizeService() {
    String base = "https://d2exd72xrrp1s7.cloudfront.net/www/example/0";
    String url = base + "?width=1024&height=768&crop=true";
    assertEquals(base + "?width=160&height=120&crop=true", Places.photoUrl(url, 160));
    assertEquals(base + "?width=768&height=576&crop=true", Places.photoUrl(url, 768));
    String fixed = "https://assets.rollingaround.dev/example.webp";
    assertEquals(fixed, Places.photoUrl(fixed, 160));
  }

  @Test
  public void offlinePlacesUsePublicSourcesAndValidCoordinates() throws Exception {
    JSONArray defs =
        new JSONArray(
            new String(
                java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("data/place-categories.json")),
                "UTF-8"));
    assertEquals(11, defs.length());
    assertEquals("sights", defs.getJSONObject(0).getString("id"));
    assertEquals("hot_spring_baths", defs.getJSONObject(9).getString("id"));
    assertEquals("natural_hot_springs", defs.getJSONObject(10).getString("id"));
    assertEquals("bathrooms", defs.getJSONObject(6).getJSONObject("group").getString("id"));
    assertEquals("hot_springs", defs.getJSONObject(9).getJSONObject("group").getString("id"));
    int[] counts = new int[defs.length()];
    int total = 0, merged = 0;
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(new FileInputStream("data/places.jsonl"), "UTF-8"))) {
      String line;
      while ((line = reader.readLine()) != null) {
        JSONArray row = new JSONArray(line);
        assertTrue(row.getDouble(0) >= 118 && row.getDouble(0) <= 122.1);
        assertTrue(row.getDouble(1) >= 21.8 && row.getDouble(1) <= 26.5);
        int kind = row.getInt(2);
        assertTrue(kind >= 0 && kind < defs.length());
        counts[kind]++;
        total++;
        String source = row.getString(4);
        assertTrue(
            source.equals("© OpenStreetMap contributors")
                || source.equals("Taiwan Tourism Administration")
                || source.equals("© OpenStreetMap contributors · Taiwan Tourism Administration"));
        if (source.contains(" · ")) merged++;
        assertEquals("", row.getString(6));
      }
    }
    for (int i = 0; i < counts.length; i++)
      if (i == 3) assertEquals(0, counts[i]);
      else assertTrue(counts[i] > 0);
    assertEquals(22561, total);
    assertEquals(2291, counts[2]);
    assertEquals(155, merged);
    assertEquals(33, counts[9]);
    assertEquals(84, counts[10]);
  }

  @Test
  public void communityIndexExcludesPrivateContent() throws Exception {
    org.json.JSONObject photos =
        new org.json.JSONObject(
            new String(
                java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("data/place-photos.json")),
                "UTF-8"));
    org.json.JSONObject notes =
        new org.json.JSONObject(
            new String(
                java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("data/place-notes.json")),
                "UTF-8"));
    int notesCount = 0, longNotes = 0;
    java.util.Set<String> links = new java.util.HashSet<>();
    int count = 0, wild = 0;
    try (BufferedReader in =
        new BufferedReader(new FileReader("data/waypoints.jsonl"))) {
      for (String line; (line = in.readLine()) != null; ) {
        JSONArray row = new JSONArray(line);
        assertEquals(7, row.length());
        assertTrue(row.getDouble(0) >= 117 && row.getDouble(0) <= 123);
        assertTrue(row.getDouble(1) >= 20 && row.getDouble(1) <= 27);
        assertTrue(row.getInt(2) >= 0 && row.getInt(2) < 9);
        if (row.getInt(2) == 3) wild++;
        assertEquals("", row.getString(5));
        assertEquals("", row.getString(6));
        String key =
            row.getString(4)
                + "|"
                + row.getString(3)
                + "|"
                + Math.round(row.getDouble(0) * 1e6)
                + "|"
                + Math.round(row.getDouble(1) * 1e6);
        org.json.JSONObject data = (org.json.JSONObject) notes.remove(key);
        if (data != null) {
          for (java.util.Iterator<String> keys = data.keys(); keys.hasNext(); )
            assertTrue(
                java.util.Arrays.asList("comments", "likes", "dislikes").contains(keys.next()));
          JSONArray comments = data.getJSONArray("comments");
          String last = "9999-12-31";
          for (int j = 0; j < comments.length(); j++) {
            JSONArray note = comments.getJSONArray(j);
            assertEquals(2, note.length());
            String date = note.getString(0);
            java.time.LocalDate.parse(date);
            assertTrue(last.compareTo(date) >= 0);
            last = date;
            assertFalse(note.getString(1).contains("@"));
            assertFalse(note.getString(1).contains("://"));
            notesCount++;
            if (note.getString(1).length() > 200) longNotes++;
          }
        }
        JSONArray gallery = (JSONArray) photos.remove(key);
        if (gallery != null) {
          assertTrue(gallery.length() > 0);
          for (int i = 0; i < gallery.length(); i++) {
            java.net.URI uri = java.net.URI.create(gallery.getString(i));
            assertEquals("https", uri.getScheme());
            assertNull(uri.getUserInfo());
            assertNull(uri.getFragment());
            assertTrue(
                uri.getQuery() == null || uri.getQuery().equals("width=1024&height=768&crop=true"));
            assertTrue(links.add(uri.toString()));
          }
        }
        count++;
      }
    }
    assertEquals(0, notes.length());
    assertEquals(822, notesCount);
    assertTrue(longNotes >= 133);
    assertEquals(0, photos.length());
    assertEquals(3342, links.size());
    assertEquals(1361, count);
    assertEquals(69, wild);
  }
}
