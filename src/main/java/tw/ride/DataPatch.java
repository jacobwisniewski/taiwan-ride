package tw.ride;

import java.io.*;
import org.json.*;

final class DataPatch {
  static final class Result {
    final String places, waypoints, notes, photos;

    Result(String places, String waypoints, String notes, String photos) {
      this.places = places;
      this.waypoints = waypoints;
      this.notes = notes;
      this.photos = photos;
    }
  }

  static Result apply(String patch, String places, String waypoints, String notes, String photos)
      throws Exception {
    StringBuilder placeLines = new StringBuilder(places);
    StringBuilder waypointLines = new StringBuilder(waypoints);
    JSONObject noteMap = new JSONObject(notes);
    JSONObject photoMap = new JSONObject(photos);
    try (BufferedReader reader = new BufferedReader(new StringReader(patch))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.trim().isEmpty()) continue;
        JSONObject op = new JSONObject(line);
        String kind = op.getString("op");
        if (kind.equals("places") || kind.equals("waypoints")) {
          StringBuilder target = kind.equals("places") ? placeLines : waypointLines;
          if (target.length() > 0 && target.charAt(target.length() - 1) != '\n')
            target.append('\n');
          JSONArray lines = op.getJSONArray("lines");
          for (int i = 0; i < lines.length(); i++) {
            String value = lines.getString(i);
            if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0)
              throw new IOException("Invalid patch line");
            target.append(value).append('\n');
          }
        } else if (kind.equals("notes") || kind.equals("photos")) {
          JSONObject target = kind.equals("notes") ? noteMap : photoMap;
          JSONObject entries = op.getJSONObject("entries");
          for (java.util.Iterator<String> it = entries.keys(); it.hasNext(); ) {
            String key = it.next();
            if (target.has(key)) throw new IOException("Duplicate patch key");
            target.put(key, entries.get(key));
          }
        } else throw new IOException("Unknown patch operation");
      }
    }
    return new Result(placeLines.toString(), waypointLines.toString(), noteMap.toString(), photoMap.toString());
  }
}
