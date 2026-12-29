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
}
