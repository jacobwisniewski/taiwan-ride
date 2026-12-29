package tw.ride;

import static org.junit.Assert.*;

import java.io.*;
import org.json.JSONArray;
import org.junit.Test;

public class PlacesTest {
  @Test
  public void offlinePlacesUsePublicSourcesAndValidCoordinates() throws Exception {
    int[] counts = new int[8];
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(new FileInputStream("src/main/assets/places.jsonl"), "UTF-8"))) {
      String line;
      while ((line = reader.readLine()) != null) {
        JSONArray row = new JSONArray(line);
        assertTrue(row.getDouble(0) >= 118 && row.getDouble(0) <= 122.1);
        assertTrue(row.getDouble(1) >= 21.8 && row.getDouble(1) <= 26.5);
        counts[row.getInt(2)]++;
        assertTrue(
            row.getString(4).equals("© OpenStreetMap contributors")
                || row.getString(4).equals("Taiwan Tourism Administration"));
        assertEquals("", row.getString(6));
      }
    }
    for (int i = 0; i < counts.length; i++)
      if (i == 3) assertEquals(0, counts[i]);
      else assertTrue(counts[i] > 0);
  }

  @Test
  public void communityIndexExcludesPrivateContent() throws Exception {
    int count = 0, wild = 0;
    try (BufferedReader in =
        new BufferedReader(new FileReader("src/main/assets/waypoints.jsonl"))) {
      for (String line; (line = in.readLine()) != null; ) {
        JSONArray row = new JSONArray(line);
        assertEquals(7, row.length());
        assertTrue(row.getDouble(0) >= 117 && row.getDouble(0) <= 123);
        assertTrue(row.getDouble(1) >= 20 && row.getDouble(1) <= 27);
        assertTrue(row.getInt(2) >= 0 && row.getInt(2) < 8);
        if (row.getInt(2) == 3) wild++;
        assertEquals("", row.getString(5));
        assertEquals("", row.getString(6));
        count++;
      }
    }
    assertEquals(1361, count);
    assertEquals(69, wild);
  }
}
