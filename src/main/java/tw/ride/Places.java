package tw.ride;

import static org.maplibre.android.style.expressions.Expression.*;
import static org.maplibre.android.style.layers.PropertyFactory.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.target.CustomTarget;
import java.io.*;
import java.util.*;
import org.json.*;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.SymbolLayer;
import org.maplibre.android.style.sources.*;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.Point;

final class Places {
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
    pins.setMinZoom(6f);
    pins.setProperties(iconAllowOverlap(true), iconIgnorePlacement(true));
    updateIcons();
    a.map.addOnCameraIdleListener(this::previews);
    a.style.addLayerBelow(pins, "hazards");
    refresh();
  }

  final SymbolLayer pins = new SymbolLayer("places-layer", "places");
  final Map<String, JSONArray> galleries = new HashMap<>();
  final Map<String, CustomTarget<Bitmap>> requests = new HashMap<>();
  final Map<String, Integer> slots = new HashMap<>();

  void updateIcons() {
    Expression marker = get("marker");
    for (Map.Entry<String, Integer> entry : slots.entrySet())
      marker =
          switchCase(
              eq(get("gallery"), literal(entry.getKey())),
              literal("preview" + entry.getValue()),
              marker);
    pins.setProperties(
        iconImage(
            switchCase(
                has("point_count"),
                concat(
                    literal("group"), Expression.toString(min(get("point_count"), literal(100)))),
                marker)));
  }

  void previews() {
    if (a.isDestroyed() || a.isFinishing() || a.places != this) return;
    Set<String> visible = new LinkedHashSet<>();
    if (photos && (mask & 1) != 0 && a.map.getCameraPosition().zoom >= 11) {
      for (Feature f :
          a.map.queryRenderedFeatures(
              new RectF(0, 0, a.view.getWidth(), a.view.getHeight()), "places-layer")) {
        if (f.hasProperty("gallery") && "kind0".equals(f.getStringProperty("marker")))
          visible.add(f.getStringProperty("gallery"));
        if (visible.size() == 16) break;
      }
    }
    for (String key : new HashSet<>(requests.keySet())) {
      if (visible.contains(key)) continue;
      Glide.with(a).clear(requests.remove(key));
    }
    if (slots.keySet().retainAll(visible)) updateIcons();
    for (String key : visible) {
      if (requests.containsKey(key)) continue;
      CustomTarget<Bitmap> target =
          new CustomTarget<Bitmap>(160, 160) {
            public void onLoadCleared(android.graphics.drawable.Drawable d) {}

            public void onResourceReady(
                Bitmap image, com.bumptech.glide.request.transition.Transition<? super Bitmap> t) {
              if (requests.get(key) != this
                  || a.isDestroyed()
                  || a.places != Places.this
                  || !photos) return;
              int slot = 0;
              while (slots.containsValue(slot)) slot++;
              a.style.addImage("preview" + slot, icon(0, null, image));
              slots.put(key, slot);
              updateIcons();
            }
          };
      requests.put(key, target);
      Glide.with(a)
          .asBitmap()
          .load(galleries.get(key).optString(0))
          .diskCacheStrategy(DiskCacheStrategy.DATA)
          .centerCrop()
          .into(target);
    }
  }

  class Gallery extends LinearLayout {
    final JSONArray urls;
    final ImageView picture = new ImageView(a);
    final TextView counter = new TextView(a);
    int position;

    Gallery(JSONArray urls, String name) {
      super(a);
      this.urls = urls;
      setOrientation(VERTICAL);
      picture.setContentDescription(name);
      picture.setBackgroundColor(0xffeff2f2);
      picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
      addView(
          picture, -1, Math.min(a.dp(232), a.getResources().getDisplayMetrics().heightPixels / 3));
      counter.setGravity(Gravity.CENTER);
      LinearLayout nav = a.row();
      if (urls.length() > 1)
        nav.addView(a.button(a.getString(R.string.prev_photo), v -> display(position - 1)));
      nav.addView(counter, new LinearLayout.LayoutParams(0, a.dp(48), 1));
      if (urls.length() > 1)
        nav.addView(a.button(a.getString(R.string.next_photo), v -> display(position + 1)));
      addView(nav);
      display(0);
    }

    void display(int i) {
      position = (i + urls.length()) % urls.length();
      counter.setText((position + 1) + " / " + urls.length());
      picture.setOnClickListener(v -> display(position + 1));
      Glide.with(a)
          .asBitmap()
          .load(urls.optString(position))
          .diskCacheStrategy(DiskCacheStrategy.DATA)
          .override(1280, 1024)
          .fitCenter()
          .listener(
              new com.bumptech.glide.request.RequestListener<Bitmap>() {
                public boolean onLoadFailed(
                    com.bumptech.glide.load.engine.GlideException e,
                    Object model,
                    com.bumptech.glide.request.target.Target<Bitmap> t,
                    boolean first) {
                  counter.setText(R.string.retry);
                  picture.setOnClickListener(v -> display(position));
                  counter.setOnClickListener(v -> display(position));
                  return false;
                }

                public boolean onResourceReady(
                    Bitmap b,
                    Object model,
                    com.bumptech.glide.request.target.Target<Bitmap> t,
                    com.bumptech.glide.load.DataSource src,
                    boolean first) {
                  counter.setOnClickListener(null);
                  return false;
                }
              })
          .into(picture);
    }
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

  // Preserve the built-in pack across signed updates that only contain the public map.
  void seedPlaces() throws IOException {
    if (extra.exists()) return;
    InputStream asset;
    try {
      asset = a.getAssets().open("community.jsonl");
    } catch (FileNotFoundException absent) {
      return;
    }
    File stage = File.createTempFile("places-", ".tmp", a.getNoBackupFilesDir());
    try (InputStream in = asset;
        FileOutputStream out = new FileOutputStream(stage)) {
      byte[] bytes = new byte[16384];
      int n;
      while ((n = in.read(bytes)) != -1) out.write(bytes, 0, n);
      out.getFD().sync();
      if (!extra.exists() && !stage.renameTo(extra)) throw new IOException("Cannot save places");
    } finally {
      stage.delete();
    }
  }

  void refresh() {
    int token = ++revision, enabled = mask;
    boolean show = photos;
    a.drawing.execute(
        () -> {
          try {
            seedPlaces();
            if (galleries.isEmpty()) {
              try (BufferedReader in =
                  new BufferedReader(
                      new InputStreamReader(a.getAssets().open("place-photos.json")))) {
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = in.readLine()) != null) data.append(line);
                JSONObject index = new JSONObject(data.toString());
                for (Iterator<String> it = index.keys(); it.hasNext(); ) {
                  String key = it.next();
                  galleries.put(key, index.getJSONArray(key));
                }
              }
            }
            List<Feature> rows = new ArrayList<>();
            Map<String, Bitmap> images = new HashMap<>();
            read(a.getAssets().open("places.jsonl"), enabled, rows, images, false);
            // A full local pack already contains the indexed locations.
            InputStream waypoints =
                extra.exists() ? new FileInputStream(extra) : a.getAssets().open("waypoints.jsonl");
            read(waypoints, enabled, rows, images, show);
            String json = org.maplibre.geojson.FeatureCollection.fromFeatures(rows).toJson();
            a.runOnUiThread(
                () -> {
                  if (token != revision || a.isDestroyed()) return;
                  images.forEach((key, b) -> a.style.addImage(key, b));
                  source.setGeoJson(json);
                  a.view.postDelayed(this::previews, 600);
                });
          } catch (Exception e) {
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
        if (k == 0 || r.getString(4).equals("Rolling Around")) {
          String key =
              r.getString(4)
                  + "|"
                  + r.getString(3)
                  + "|"
                  + Math.round(x * 1e6)
                  + "|"
                  + Math.round(y * 1e6);
          if (galleries.containsKey(key)) item.addStringProperty("gallery", key);
        }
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
    AlertDialog.Builder dialog = new AlertDialog.Builder(a);
    if (f.hasProperty("gallery")) {
      JSONArray urls = galleries.get(f.getStringProperty("gallery"));
      if (urls != null) {
        Gallery gallery = new Gallery(urls, title.isEmpty() ? names[k] : title);
        dialog
            .setView(gallery)
            .setOnDismissListener(
                d -> {
                  if (!a.isDestroyed()) Glide.with(a).clear(gallery.picture);
                });
      }
    }
    dialog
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
      list.addView(row);
    }
    Switch pic = new Switch(a);
    pic.setText(R.string.photo_pins);
    pic.setChecked(photos);
    list.addView(pic, -1, a.dp(48));
    ScrollView scroll = new ScrollView(a);
    scroll.addView(list);
    new AlertDialog.Builder(a)
        .setTitle(R.string.places)
        .setView(scroll)
        .setPositiveButton(
            android.R.string.ok,
            (d, i) -> {
              mask = 0;
              for (int j = 0; j < checks.length; j++) if (checks[j].isChecked()) mask |= 1 << j;
              photos = pic.isChecked();
              prefs.edit().putInt("places", mask).putBoolean("pictures", photos).apply();
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }
}
