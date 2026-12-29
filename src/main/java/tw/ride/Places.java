package tw.ride;

import static org.maplibre.android.style.expressions.Expression.*;
import static org.maplibre.android.style.layers.PropertyFactory.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.style.layers.SymbolLayer;
import org.maplibre.android.style.sources.*;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.Point;

final class Places {
  static final int IMPORT = 837;
  final Main a;
  final String[] names;
  final SharedPreferences prefs;
  final File extra;
  int mask;
  boolean photos;
  final GeoJsonSource source;
  int revision;
  static final int[] colors = {
    0xff006953, 0xff665197, 0xff386933, 0xffa55b09, 0xff315c80, 0xff17659d, 0xff526573, 0xff86643c
  };
  static final String[] paths = {
    "M2 19L10 6L14 13L17 9L22 19Z M17 4h1",
    "M3 5V20M21 20V13Q21 10 18 10H12V16M3 16H21 M6 11a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
    "M3 20L14 3M21 20L10 3M3 20H21M8 20L12 13L16 20",
    "M3 20L12 5L21 20Z M12 11V14 M12 17h.1",
    "M14 4A5 5 0 0 0 9 11L3 17L7 21L13 15A5 5 0 0 0 20 9L16 12L12 8L15 4Z",
    "M12 3C9 8 5 12 5 15A7 7 0 0 0 19 15C19 12 15 8 12 3Z",
    "M4 6L6 18L9 11L12 18L14 6M21 7Q16 4 16 12Q16 20 21 17",
    "M3 11L12 4L21 11M6 10V20M18 10V20M4 20H20"
  };

  Places(Main main) {
    a = main;
    names = a.array(R.array.place_types);
    prefs = a.getPreferences(0);
    mask = prefs.getInt("places", 31);
    photos = prefs.getBoolean("pictures", true);
    extra = new File(a.getNoBackupFilesDir(), "community.jsonl");
    source =
        new GeoJsonSource(
            "places",
            new GeoJsonOptions().withCluster(true).withClusterRadius(90).withClusterMaxZoom(16));
    a.style.addSource(source);
    for (int i = 0; i < names.length; i++) a.style.addImage("kind" + i, icon(i, null, null));
    for (int i = 2; i <= 100; i++)
      a.style.addImage("group" + i, icon(0, i == 100 ? "99+" : "" + i, null));
    SymbolLayer pins = new SymbolLayer("places-layer", "places");
    pins.setMinZoom(6f);
    pins.setProperties(
        iconImage(
            switchCase(
                has("point_count"),
                concat(
                    literal("group"),
                    org.maplibre.android.style.expressions.Expression.toString(
                        min(get("point_count"), literal(100)))),
                get("marker"))),
        iconAllowOverlap(true),
        iconIgnorePlacement(true));
    a.style.addLayerBelow(pins, "hazards");
    refresh(null);
  }

  Bitmap icon(int kind, String number, Bitmap photo) {
    int size = a.dp(photo == null ? 32 : 46);
    Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    c.scale(size / 32f, size / 32f);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    p.setColor(Color.WHITE);
    c.drawCircle(16, 16, 16, p);
    if (photo != null) {
      Path path = new Path();
      path.addCircle(16, 16, 14, Path.Direction.CW);
      c.clipPath(path);
      c.drawBitmap(photo, null, new Rect(2, 2, 30, 30), p);
      return b;
    }
    p.setColor(number == null ? colors[kind] : 0xff243e40);
    c.drawCircle(16, 16, 14, p);
    p.setColor(Color.WHITE);
    if (number != null) {
      p.setTextAlign(Paint.Align.CENTER);
      p.setTextSize(12);
      p.setFakeBoldText(true);
      c.drawText(number, 16, 20, p);
    } else {
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeJoin(Paint.Join.ROUND);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeWidth(2);
      c.translate(6, 6);
      c.scale(.83f, .83f);
      c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(paths[kind]), p);
    }
    return b;
  }

  void refresh(Uri uri) {
    int token = ++revision, enabled = mask;
    boolean show = photos;
    a.drawing.execute(
        () -> {
          File temp = new File(a.getCacheDir(), "import-" + UUID.randomUUID());
          try {
            if (uri != null)
              try (InputStream in = a.getContentResolver().openInputStream(uri);
                  FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) != -1) {
                  if ((total += n) > 16000000) throw new IOException();
                  out.write(buf, 0, n);
                }
              }
            List<Feature> rows = new ArrayList<>();
            Map<String, Bitmap> images = new HashMap<>();
            read(a.getAssets().open("places.jsonl"), enabled, rows, images, false);
            File f = uri == null ? extra : temp;
            if (f.exists()) read(new FileInputStream(f), enabled, rows, images, show);
            String json = org.maplibre.geojson.FeatureCollection.fromFeatures(rows).toJson();
            a.runOnUiThread(
                () -> {
                  if (token != revision || a.isDestroyed()) {
                    temp.delete();
                    return;
                  }
                  if (uri != null && !temp.renameTo(extra)) {
                    temp.delete();
                    a.toast(R.string.pack_error);
                    return;
                  }
                  images.forEach((key, b) -> a.style.addImage(key, b));
                  source.setGeoJson(json);
                  if (uri != null) {
                    a.toast(R.string.imported);
                    filters();
                  }
                });
          } catch (Exception e) {
            temp.delete();
            android.util.Log.w("Places", "load", e);
            a.runOnUiThread(
                () -> {
                  if (!a.isDestroyed()) a.toast(R.string.pack_error);
                });
          }
        });
  }

  void read(
      InputStream in, int enabled, List<Feature> rows, Map<String, Bitmap> images, boolean show)
      throws Exception {
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {
      String line;
      int count = 0;
      while ((line = reader.readLine()) != null) {
        if (++count > 40000 || line.length() > 100000) throw new IOException();
        JSONArray r = new JSONArray(line);
        int k = r.getInt(2);
        double x = r.getDouble(0), y = r.getDouble(1);
        if (k < 0 || k >= names.length || !(x >= 117 && x <= 123 && y >= 20 && y <= 27))
          throw new IOException();
        if (!(r.get(3) instanceof String) || !(r.get(4) instanceof String)) throw new IOException();
        boolean visible = (enabled & (1 << k)) != 0;
        if (!visible && r.optString(6).isEmpty()) continue;
        Feature item = Feature.fromGeometry(Point.fromLngLat(x, y));
        item.addNumberProperty("kind", k);
        item.addStringProperty("name", r.getString(3));
        item.addStringProperty("credit", r.getString(4));
        item.addStringProperty("note", r.optString(5));
        String marker = "kind" + k;
        if (k == 0 && !r.optString(6).isEmpty()) {
          byte[] bytes = android.util.Base64.decode(r.getString(6), 0);
          BitmapFactory.Options opts = new BitmapFactory.Options();
          opts.inJustDecodeBounds = true;
          BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
          if (opts.outWidth < 1
              || opts.outHeight < 1
              || opts.outWidth > 512
              || opts.outHeight > 512) throw new IOException();
          if (show && visible && images.size() < 128) {
            Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (b != null) {
              marker = "photo" + images.size();
              images.put(marker, icon(k, null, b));
            }
          }
        }
        item.addStringProperty("marker", marker);
        if (visible) rows.add(item);
      }
      if (count == 0) throw new IOException();
    }
  }

  boolean tap(Point p) {
    PointF q = a.map.getProjection().toScreenLocation(a.coord(p));
    List<Feature> hits = a.map.queryRenderedFeatures(q, "places-layer");
    if (hits.isEmpty()) return false;
    Feature f = hits.get(0);
    Point point = (Point) f.geometry();
    if (f.hasProperty("cluster_id")) {
      int zoom = source.getClusterExpansionZoom(f);
      a.map.animateCamera(
          CameraUpdateFactory.newLatLngZoom(
              a.coord(point), Math.max(zoom + .25, a.map.getCameraPosition().zoom + 1)));
      return true;
    }
    int k = f.getNumberProperty("kind").intValue();
    String title = f.getStringProperty("name"), note = f.getStringProperty("note");
    String detail =
        names[k]
            + " · "
            + f.getStringProperty("credit")
            + (k == 3 ? "\n\n" + a.getString(R.string.unverified) : "")
            + (note.isEmpty() ? "" : "\n\n" + note);
    new AlertDialog.Builder(a)
        .setTitle(title.isEmpty() ? names[k] : title)
        .setMessage(detail)
        .setPositiveButton(
            a.pins.isEmpty() ? R.string.start_place : R.string.add_place, (d, i) -> a.place(point))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
    return true;
  }

  void filters() {
    LinearLayout list = new LinearLayout(a);
    list.setOrientation(LinearLayout.VERTICAL);
    int pad = a.dp(16);
    list.setPadding(pad, 0, pad, 0);
    Switch[] checks = new Switch[names.length];
    LinearLayout actions = a.row();
    for (int value : new int[] {255, 0})
      actions.addView(
          a.button(
              a.getString(value == 0 ? R.string.hide_all : R.string.show_all),
              v -> {
                for (Switch b : checks) b.setChecked(value != 0);
              }));
    list.addView(actions);
    for (int i = 0; i < checks.length; i++) {
      int index = i;
      LinearLayout row = a.row();
      Switch b = checks[i] = new Switch(a);
      b.setText("  " + names[i]);
      b.setChecked((mask & (1 << i)) != 0);
      b.setCompoundDrawablesWithIntrinsicBounds(
          new android.graphics.drawable.BitmapDrawable(a.getResources(), icon(i, null, null)),
          null,
          null,
          null);
      row.addView(b, new LinearLayout.LayoutParams(0, a.dp(49), 1));
      row.addView(
          a.button(
              a.getString(R.string.only),
              v -> {
                for (int j = 0; j < checks.length; j++) checks[j].setChecked(j == index);
              }));
      if (i != 3 || extra.exists()) list.addView(row);
    }
    Switch pic = new Switch(a);
    pic.setText(R.string.photo_pins);
    pic.setChecked(photos);
    CheckBox remove = new CheckBox(a);
    if (extra.exists()) {
      list.addView(pic, -1, a.dp(48));
      remove.setText(R.string.remove_places);
      list.addView(remove, -1, a.dp(48));
    }
    ScrollView scroll = new ScrollView(a);
    scroll.addView(list);
    new AlertDialog.Builder(a)
        .setTitle(R.string.places)
        .setView(scroll)
        .setPositiveButton(
            android.R.string.ok,
            (d, i) -> {
              if (remove.isChecked() && !extra.delete()) {
                a.toast(R.string.pack_error);
                return;
              }
              mask = 0;
              for (int j = 0; j < checks.length; j++) if (checks[j].isChecked()) mask |= 1 << j;
              photos = pic.isChecked();
              prefs.edit().putInt("places", mask).putBoolean("pictures", photos).apply();
              refresh(null);
            })
        .setNeutralButton(
            R.string.import_places,
            (d, i) ->
                a.startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE),
                    IMPORT))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }
}
