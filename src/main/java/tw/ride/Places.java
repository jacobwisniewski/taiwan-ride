package tw.ride;

import static org.maplibre.android.style.expressions.Expression.*;
import static org.maplibre.android.style.layers.PropertyFactory.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import androidx.viewpager.widget.*;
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
  static final class Group {
    final String id, name, icon;
    final int color;

    Group(String id, String name, int color, String icon) {
      this.id = id;
      this.name = name;
      this.color = color;
      this.icon = icon;
    }
  }

  static final class Category {
    final String id, name, icon;
    final int color;
    final boolean byDefault;
    final Group group;

    Category(String id, String name, int color, String icon, boolean byDefault, Group group) {
      this.id = id;
      this.name = name;
      this.color = color;
      this.icon = icon;
      this.byDefault = byDefault;
      this.group = group;
    }
  }

  final Main a;
  final SharedPreferences prefs;
  final List<Category> categories = new ArrayList<>();
  final Map<String, Integer> categoryIds = new HashMap<>();
  final Map<String, Group> groups = new LinkedHashMap<>();
  int mask;
  boolean photos;
  GeoJsonSource source;
  SymbolLayer pins;
  volatile String data = "";
  int clusterBand, revision;

  Places(Main main) {
    a = main;
    prefs = a.getPreferences(0);
    try {
      JSONArray defs = new JSONArray(a.data.read("place-categories.json"));
      boolean zh =
          a.getResources().getConfiguration().getLocales().get(0).getLanguage().startsWith("zh");
      for (int i = 0; i < defs.length(); i++) {
        JSONObject def = defs.getJSONObject(i);
        String id = def.getString("id");
        String name = zh ? def.optString("name_zh", "") : def.getString("name");
        if (name.isEmpty()) name = def.getString("name");
        Group group = null;
        if (def.has("group")) {
          JSONObject g = def.getJSONObject("group");
          String gid = g.getString("id");
          group = groups.get(gid);
          if (group == null) {
            String gname = zh ? g.optString("name_zh", "") : g.getString("name");
            if (gname.isEmpty()) gname = g.getString("name");
            group =
                new Group(
                    gid,
                    gname,
                    Color.parseColor(g.getString("color")),
                    g.getString("icon"));
            groups.put(gid, group);
          }
        }
        Category category =
            new Category(
                id,
                name,
                Color.parseColor(def.getString("color")),
                def.getString("icon"),
                def.optBoolean("default", false),
                group);
        categoryIds.put(id, categories.size());
        categories.add(category);
      }
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    int defaultMask = 0;
    for (int i = 0; i < categories.size(); i++)
      if (categories.get(i).byDefault) defaultMask |= 1 << i;
    mask = prefs.getInt("places", defaultMask);
    photos = prefs.getBoolean("pictures", true);
    for (int i = 0; i < categories.size(); i++)
      a.style.addImage("kind" + i, icon(categories.get(i), null, null));
    for (int i = 2; i <= 100; i++)
      a.style.addImage(
          "group" + i, icon(categories.get(categoryIds.get("sights")), i == 100 ? "99+" : "" + i, null));
    installClusters();
    a.map.addOnCameraIdleListener(this::previews);
    refresh();
  }

  void installClusters() {
    if (pins != null) {
      a.style.removeLayer(pins);
      a.style.removeSource(source);
    }
    GeoJsonOptions options = new GeoJsonOptions().withCluster(true).withClusterMaxZoom(14);
    if (clusterBand == 0) options.withClusterRadius(40).withClusterMinPoints(5);
    else options.withClusterRadius(70).withClusterMinPoints(4);
    source = new GeoJsonSource("places", options);
    a.style.addSource(source);
    pins = new SymbolLayer("places-layer", "places");
    pins.setMinZoom(6f);
    pins.setProperties(iconAllowOverlap(true), iconIgnorePlacement(true));
    updateIcons();
    a.style.addLayerBelow(pins, "hazards");
    if (!data.isEmpty()) source.setGeoJson(data);
  }

  boolean updateClusterBand() {
    int band = a.map.getCameraPosition().zoom < 7f ? 0 : 1;
    if (band == clusterBand) return false;
    clusterBand = band;
    installClusters();
    return true;
  }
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

  static String photoUrl(String url, int width) {
    if (!url.startsWith("https://d2exd72xrrp1s7.cloudfront.net/")) return url;
    return url.replace(
        "?width=1024&height=768&crop=true",
        "?width=" + width + "&height=" + (width * 3 / 4) + "&crop=true");
  }

  void previews() {
    if (a.isDestroyed() || a.isFinishing() || a.places != this) return;
    if (updateClusterBand()) {
      a.view.postDelayed(this::previews, 250);
      return;
    }
    Set<String> visible = new LinkedHashSet<>();
    if (photos && (mask & 1) != 0 && a.map.getCameraPosition().zoom >= 11) {
      for (Feature f :
          a.map.queryRenderedFeatures(
              new RectF(0, 0, a.view.getWidth(), a.view.getHeight()), "places-layer")) {
        if (f.hasProperty("gallery")
            && ("kind" + categoryIds.get("sights")).equals(f.getStringProperty("marker")))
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
              a.style.addImage(
                  "preview" + slot, icon(categories.get(categoryIds.get("sights")), null, image));
              slots.put(key, slot);
              updateIcons();
            }
          };
      requests.put(key, target);
      Glide.with(a)
          .asBitmap()
          .load(photoUrl(galleries.get(key).optString(0), 160))
          .priority(com.bumptech.glide.Priority.LOW)
          .diskCacheStrategy(DiskCacheStrategy.DATA)
          .centerCrop()
          .into(target);
    }
  }

  class Gallery extends FrameLayout {
    final ViewPager pager = new ViewPager(a);

    void openPhoto(JSONArray urls, String name, int index) {
      Dialog dialog = new Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen);
      Gallery viewer = new Gallery(urls, name, dialog);
      viewer.setBackgroundColor(Color.BLACK);
      viewer.setFitsSystemWindows(true);
      viewer.pager.setCurrentItem(index, false);
      TextView close = a.button("×", v -> dialog.dismiss());
      close.setTextSize(28);
      close.setTextColor(Color.WHITE);
      close.setBackground(a.bg(0x802f3538, 24));
      close.setContentDescription(a.getString(R.string.close_photo));
      FrameLayout.LayoutParams pos =
          new FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.TOP | Gravity.END);
      pos.setMargins(a.dp(14), a.dp(14), a.dp(14), a.dp(14));
      viewer.addView(close, pos);
      dialog.setContentView(viewer);
      dialog.setOnDismissListener(
          d -> {
            if (!a.isDestroyed() && pager.getAdapter() != null)
              pager.setCurrentItem(viewer.pager.getCurrentItem(), false);
            viewer.pager.setAdapter(null);
          });
      dialog.show();
    }

    Gallery(JSONArray urls, String name, Dialog lightbox) {
      super(a);
      boolean full = lightbox != null;
      ImageView.ScaleType scale =
          full ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP;
      addView(pager, -1, -1);
      pager.setAdapter(
          new PagerAdapter() {
            public int getCount() {
              return urls.length();
            }

            public boolean isViewFromObject(View v, Object item) {
              return v == item;
            }

            public Object instantiateItem(ViewGroup parent, int index) {
              ImageView photo = full ? new ZoomPhoto(a) : new ImageView(a);
              photo.setContentDescription(name + " " + (index + 1));
              photo.setBackgroundColor(full ? Color.BLACK : 0xffe7efec);
              photo.setScaleType(scale);
              parent.addView(photo);
              load(photo, index);
              return photo;
            }

            void load(ImageView photo, int index) {
              photo.setScaleType(scale);
              photo.setOnClickListener(
                  v -> {
                    if (full) lightbox.dismiss();
                    else openPhoto(urls, name, index);
                  });
              String original = urls.optString(index);
              String preview = photoUrl(original, 160);
              String main = full ? original : photoUrl(original, 768);
              com.bumptech.glide.RequestBuilder<Bitmap> cached =
                  Glide.with(a)
                      .asBitmap()
                      .load(full ? photoUrl(original, 768) : original)
                      .diskCacheStrategy(DiskCacheStrategy.DATA)
                      .onlyRetrieveFromCache(true)
                      .fitCenter();
              if (!preview.equals(original))
                cached.thumbnail(
                    Glide.with(a)
                        .asBitmap()
                        .load(preview)
                        .diskCacheStrategy(DiskCacheStrategy.DATA)
                        .onlyRetrieveFromCache(true)
                        .override(160, 160)
                        .fitCenter());
              Glide.with(a)
                  .asBitmap()
                  .load(main)
                  .priority(
                      index == pager.getCurrentItem()
                          ? com.bumptech.glide.Priority.IMMEDIATE
                          : com.bumptech.glide.Priority.NORMAL)
                  .thumbnail(cached)
                  .diskCacheStrategy(DiskCacheStrategy.DATA)
                  .fitCenter()
                  .listener(
                      new com.bumptech.glide.request.RequestListener<Bitmap>() {
                        public boolean onLoadFailed(
                            com.bumptech.glide.load.engine.GlideException e,
                            Object model,
                            com.bumptech.glide.request.target.Target<Bitmap> t,
                            boolean first) {
                          if (!first) return true;
                          photo.setScaleType(ImageView.ScaleType.CENTER);
                          photo.setImageResource(android.R.drawable.ic_popup_sync);
                          photo.setContentDescription(a.getString(R.string.retry));
                          photo.setOnClickListener(v -> load(photo, index));
                          return true;
                        }

                        public boolean onResourceReady(
                            Bitmap b,
                            Object model,
                            com.bumptech.glide.request.target.Target<Bitmap> t,
                            com.bumptech.glide.load.DataSource src,
                            boolean first) {
                          photo.setScaleType(scale);
                          photo.setContentDescription(name + " " + (index + 1));
                          return false;
                        }
                      })
                  .into(photo);
            }

            public void destroyItem(ViewGroup parent, int i, Object item) {
              if (!a.isDestroyed()) Glide.with(a).clear((ImageView) item);
              parent.removeView((View) item);
            }
          });
      if (urls.length() > 1) {
        TextView count = a.text("1 / " + urls.length(), 13, Color.WHITE);
        count.setBackground(a.bg(0x990f1d23, 16));
        count.setPadding(a.dp(12), 0, a.dp(12), 0);
        FrameLayout.LayoutParams pos =
            new FrameLayout.LayoutParams(-2, a.dp(30), Gravity.BOTTOM | Gravity.END);
        pos.setMargins(0, 0, a.dp(14), a.dp(14));
        addView(count, pos);
        pager.addOnPageChangeListener(
            new ViewPager.SimpleOnPageChangeListener() {
              public void onPageSelected(int i) {
                count.setText((i + 1) + " / " + urls.length());
              }
            });
      }
    }
  }

  JSONObject notes;

  JSONObject index(String file) throws Exception {
    try (BufferedReader in = new BufferedReader(new InputStreamReader(a.data.open(file), "UTF-8"))) {
      StringBuilder data = new StringBuilder();
      String line;
      while ((line = in.readLine()) != null) data.append(line);
      return new JSONObject(data.toString());
    }
  }

  void addNotes(LinearLayout body, JSONObject data, boolean komoot) {
    int pad = a.dp(20);
    JSONArray comments = data.optJSONArray("comments");
    if (comments.length() == 0) return;
    LinearLayout section = new LinearLayout(a);
    section.setOrientation(LinearLayout.VERTICAL);
    section.setPadding(pad, 0, pad, a.dp(12));
    body.addView(section);
    TextView label =
        a.text(
            a.getString(komoot ? R.string.ride_tips : R.string.ride_comments, comments.length()),
            14,
            komoot ? 0xff486825 : 0xff146779);
    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    section.addView(label, -1, a.dp(28));
    LinearLayout more = new LinearLayout(a);
    more.setOrientation(LinearLayout.VERTICAL);
    for (int i = 0; i < comments.length(); i++) {
      JSONArray row = comments.optJSONArray(i);
      TextView content = a.text(row.optString(1), 15, a.ink);
      content.setTypeface(Typeface.DEFAULT);
      content.setGravity(Gravity.START);
      content.setLineSpacing(a.dp(2), 1);
      TextView date = a.text(row.optString(0), 12, 0xff657471);
      date.setGravity(Gravity.START);
      date.setPadding(0, a.dp(4), 0, a.dp(8));
      LinearLayout target = i == 0 ? section : more;
      target.addView(content);
      content.setMaxLines(4);
      content.setEllipsize(android.text.TextUtils.TruncateAt.END);
      LinearLayout footer = a.row();
      footer.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
      TextView read = a.button(a.getString(R.string.read_note), null);
      read.setTextColor(a.accent);
      read.setVisibility(View.GONE);
      footer.addView(read, -2, a.dp(48));
      target.addView(footer);
      View.OnClickListener toggle =
          v -> {
            boolean expand = content.getMaxLines() == 4;
            content.setMaxLines(expand ? Integer.MAX_VALUE : 4);
            read.setText(expand ? R.string.collapse_note : R.string.read_note);
          };
      read.setOnClickListener(toggle);
      content.addOnLayoutChangeListener(
          (view, l, t, r, b, ol, ot, or, ob) -> {
            android.text.Layout layout = content.getLayout();
            if (layout == null || content.getMaxLines() != 4) return;
            boolean clipped =
                layout.getLineCount() > 0 && layout.getEllipsisCount(layout.getLineCount() - 1) > 0;
            read.post(() -> read.setVisibility(clipped ? View.VISIBLE : View.GONE));
            content.setOnClickListener(clipped ? toggle : null);
            content.setClickable(clipped);
          });
    }
    if (comments.length() > 1) {
      more.setVisibility(View.GONE);
      section.addView(more);
      TextView expand =
          a.button(
              a.getString(R.string.more_notes),
              v -> {
                boolean open = more.getVisibility() == View.VISIBLE;
                more.setVisibility(open ? View.GONE : View.VISIBLE);
                ((TextView) v).setText(open ? R.string.more_notes : R.string.fewer_notes);
              });
      expand.setTextColor(a.accent);
      expand.setPadding(0, 0, 0, 0);
      section.addView(expand, -2, a.dp(48));
    }
  }

  void showPlace(
      String name, String detail, JSONArray urls, Point point, JSONObject data, String credit) {
    Dialog sheet = new Dialog(a);
    sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
    Window window = sheet.getWindow();
    window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    window.setGravity(Gravity.BOTTOM);
    window.setDimAmount(.18f);
    sheet.setCanceledOnTouchOutside(true);
    ScrollView scroll = new ScrollView(a);
    LinearLayout panel = new LinearLayout(a);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setBackground(a.bg(Color.WHITE, 26));
    panel.setClipToOutline(true);
    panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
    LinearLayout body = new LinearLayout(a);
    body.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(body);
    int pad = a.dp(20);
    if (urls != null) {
      Gallery gallery = new Gallery(urls, name, null);
      body.addView(
          gallery, -1, Math.min(a.dp(265), a.getResources().getDisplayMetrics().heightPixels / 3));
      sheet.setOnDismissListener(d -> gallery.pager.setAdapter(null));
    }
    LinearLayout heading = a.row();
    heading.setPadding(pad, a.dp(10), a.dp(8), 0);
    TextView title = a.text(name, 23, a.ink);
    title.setGravity(Gravity.START);
    heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    TextView close = a.button("×", v -> sheet.dismiss());
    close.setTextSize(24);
    close.setContentDescription(a.getString(android.R.string.cancel));
    heading.addView(close, a.dp(48), a.dp(48));
    body.addView(heading);
    TextView info = a.text(detail, 15, 0xff526564);
    info.setTypeface(Typeface.DEFAULT);
    info.setGravity(Gravity.START);
    info.setPadding(pad, 0, pad, pad);
    boolean komoot = credit.equals("Komoot");
    if (komoot || credit.equals("Rolling Around")) {
      android.text.SpannableString styled = new android.text.SpannableString(detail);
      int start = detail.indexOf(credit);
      styled.setSpan(
          new android.text.style.ForegroundColorSpan(komoot ? 0xff486825 : 0xff146779),
          start,
          start + credit.length(),
          0);
      styled.setSpan(
          new android.text.style.StyleSpan(Typeface.BOLD), start, start + credit.length(), 0);
      info.setText(styled);
    }
    body.addView(info);
    if (data != null) addNotes(body, data, komoot);
    TextView route =
        a.button(
            a.getString(a.pins.isEmpty() ? R.string.start_place : R.string.add_place),
            v -> {
              sheet.dismiss();
              a.place(point);
            });
    route.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff), a.bg(a.accent, 28), null));
    route.setTextColor(Color.WHITE);
    route.setTextSize(17);
    LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-1, a.dp(54));
    button.setMargins(pad, 0, pad, a.dp(4));
    panel.addView(route, button);
    TextView maps = a.button(a.getString(R.string.open_maps), v -> {
      sheet.dismiss();
      openMaps(point, name);
    });
    maps.setTextColor(a.accent);
    maps.setTextSize(15);
    maps.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    LinearLayout.LayoutParams link = new LinearLayout.LayoutParams(-1, a.dp(46));
    link.setMargins(pad, 0, pad, a.dp(6));
    panel.addView(maps, link);
    sheet.setContentView(panel);
    sheet.show();
    window.setLayout(
        Math.min(a.dp(540), a.getResources().getDisplayMetrics().widthPixels - a.dp(24)), -2);
    WindowManager.LayoutParams params = window.getAttributes();
    params.y = a.dp(14);
    window.setAttributes(params);
  }

  void openMaps(Point point, String name) {
    String coordinates = point.latitude() + "," + point.longitude();
    Intent maps =
        new Intent(
            Intent.ACTION_VIEW,
            Uri.parse(
                "geo:"
                    + coordinates
                    + "?q="
                    + coordinates
                    + "("
                    + Uri.encode(name)
                    + ")"));
    maps.setPackage("com.google.android.apps.maps");
    try {
      a.startActivity(maps);
      return;
    } catch (ActivityNotFoundException ignored) {
    }
    try {
      a.startActivity(
          new Intent(
              Intent.ACTION_VIEW,
              Uri.parse("https://www.google.com/maps/search/?api=1&query=" + coordinates)));
    } catch (ActivityNotFoundException absent) {
      a.toast(R.string.maps_missing);
    }
  }

  Bitmap icon(Category category, String number, Bitmap photo) {
    int size = a.dp(photo != null ? 39 : number == null ? 26 : 28);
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
    p.setColor(number == null ? (category.color & 0xffffff) | 0x20000000 : 0xff486568);
    c.drawCircle(16, 16, 14, p);
    p.setColor(number == null ? category.color : Color.WHITE);
    if (number != null) {
      p.setTextAlign(Paint.Align.CENTER);
      p.setTextSize(12);
      p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
      c.drawText(number, 16, 20, p);
    } else {
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeJoin(Paint.Join.ROUND);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeWidth(1.75f);
      c.translate(6, 6);
      c.scale(.83f, .83f);
      c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(category.icon), p);
    }
    return b;
  }

  void refresh() {
    int token = ++revision, enabled = mask;
    boolean show = photos;
    a.drawing.execute(
        () -> {
          try {
            notes = index("place-notes.json");
            galleries.clear();
            JSONObject index = index("place-photos.json");
            for (Iterator<String> it = index.keys(); it.hasNext(); ) {
              String key = it.next();
              galleries.put(key, index.getJSONArray(key));
            }
            List<Feature> rows = new ArrayList<>();
            Map<String, Bitmap> images = new HashMap<>();
            read(a.data.open("places.jsonl"), enabled, rows, images, false);
            read(a.data.open("waypoints.jsonl"), enabled, rows, images, show);
            String json = org.maplibre.geojson.FeatureCollection.fromFeatures(rows).toJson();
            a.runOnUiThread(
                () -> {
                  if (token != revision || a.isDestroyed()) return;
                  images.forEach((key, b) -> a.style.addImage(key, b));
                  data = json;
                  source.setGeoJson(data);
                  a.view.postDelayed(this::previews, 600);
                });
          } catch (Exception e) {
            android.util.Log.w("Places", "load", e);
            if (a.data.updating()) {
              a.view.postDelayed(this::refresh, 800);
            } else {
              a.runOnUiThread(
                  () -> {
                    if (!a.isDestroyed()) a.toast(R.string.pack_error);
                  });
            }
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
        if (k < 0 || k >= categories.size() || !(x >= 117 && x <= 123 && y >= 20 && y <= 27))
          throw new IOException();
        if (!(r.get(3) instanceof String) || !(r.get(4) instanceof String)) throw new IOException();
        boolean visible = (enabled & (1 << k)) != 0;
        if (!visible && r.optString(6).isEmpty()) continue;
        Feature item = Feature.fromGeometry(Point.fromLngLat(x, y));
        item.addNumberProperty("kind", k);
        item.addStringProperty("name", r.getString(3));
        item.addStringProperty("credit", r.getString(4));
        item.addStringProperty("note", r.optString(5));
        Category category = categories.get(k);
        if ("sights".equals(category.id) || r.getString(4).equals("Rolling Around")) {
          String key =
              r.getString(4)
                  + "|"
                  + r.getString(3)
                  + "|"
                  + Math.round(x * 1e6)
                  + "|"
                  + Math.round(y * 1e6);
          if (notes.has(key)) item.addStringProperty("notes", key);
          if (galleries.containsKey(key)) item.addStringProperty("gallery", key);
        }
        String marker = "kind" + k;
        if ("sights".equals(category.id) && !r.optString(6).isEmpty()) {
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
              images.put(marker, icon(category, null, b));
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
    JSONObject data =
        f.hasProperty("notes") ? notes.optJSONObject(f.getStringProperty("notes")) : null;
    String credit = f.getStringProperty("credit");
    String votes =
        data != null && (data.optInt("likes") > 0 || data.optInt("dislikes") > 0)
            ? "   ↑ " + data.optInt("likes") + "  ↓ " + data.optInt("dislikes")
            : "";
    String detail =
        categories.get(k).name
            + " · "
            + credit
            + votes
            + (note.isEmpty() ? "" : "\n\n" + note);
    showPlace(
        title.isEmpty() ? categories.get(k).name : title,
        detail,
        f.hasProperty("gallery") ? galleries.get(f.getStringProperty("gallery")) : null,
        point,
        data,
        credit);
    return true;
  }

  TextView link(int label, View.OnClickListener action) {
    TextView v = a.text(a.getString(label), 13, a.accent);
    v.setPadding(a.dp(10), 0, a.dp(10), 0);
    v.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    v.setOnClickListener(action);
    return v;
  }

  View filterRow(int kind, String label, Switch sw, boolean child) {
    LinearLayout row = a.row();
    row.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    if (child) row.addView(new View(a), a.dp(22), a.dp(1));
    if (kind >= 0) {
      ImageView icon = new ImageView(a);
      icon.setImageDrawable(
          new android.graphics.drawable.BitmapDrawable(
              a.getResources(),
              icon(categories.get(kind), null, null)));
      row.addView(icon, a.dp(28), a.dp(26));
    } else row.addView(new View(a), a.dp(28), a.dp(1));
    TextView name = a.text(label, 15, a.ink);
    name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    name.setPadding(a.dp(10), 0, 0, 0);
    row.addView(name, new LinearLayout.LayoutParams(0, -1, 1));
    sw.setPadding(0, 0, 0, 0);
    sw.setContentDescription(label);
    row.addView(sw, -2, -2);
    row.setOnClickListener(v -> sw.toggle());
    return row;
  }

  LinearLayout groupHeader(Group group, Switch master, ImageView chevron) {
    LinearLayout row = a.row();
    row.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    chevron.setImageResource(R.drawable.ic_chevron_right);
    row.addView(chevron, a.dp(22), a.dp(22));
    ImageView icon = new ImageView(a);
    icon.setImageDrawable(
        new android.graphics.drawable.BitmapDrawable(
            a.getResources(),
            icon(
                new Category(group.id, group.name, group.color, group.icon, false, null),
                null,
                null)));
    row.addView(icon, a.dp(28), a.dp(26));
    TextView name = a.text(group.name, 15, a.ink);
    name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    name.setPadding(a.dp(10), 0, 0, 0);
    row.addView(name, new LinearLayout.LayoutParams(0, -1, 1));
    master.setPadding(0, 0, 0, 0);
    master.setContentDescription(group.name);
    row.addView(master, -2, -2);
    return row;
  }

  void filters() {
    Dialog dialog = new Dialog(a);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(
        new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    window.setGravity(Gravity.BOTTOM);
    window.setDimAmount(.18f);
    dialog.setCanceledOnTouchOutside(true);
    LinearLayout panel = new LinearLayout(a);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setBackground(a.bg(Color.WHITE, 26));
    panel.setClipToOutline(true);
    int pad = a.dp(20);
    panel.setPadding(pad, a.dp(8), pad, a.dp(12));

    Switch[] checks = new Switch[categories.size()];
    LinearLayout heading = a.row();
    TextView title = a.text(a.getString(R.string.places), 21, a.ink);
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    a.flex(heading, title, 48);
    heading.addView(
        link(
            R.string.show_all,
            v -> {
              for (Switch b : checks) if (b != null) b.setChecked(true);
            }),
        -2,
        a.dp(48));
    heading.addView(
        link(
            R.string.hide_all,
            v -> {
              for (Switch b : checks) if (b != null) b.setChecked(false);
            }),
        -2,
        a.dp(48));
    panel.addView(heading, -1, a.dp(48));

    LinearLayout list = new LinearLayout(a);
    list.setOrientation(LinearLayout.VERTICAL);
    int maxList =
        Math.max(a.dp(46 * 4), a.getResources().getDisplayMetrics().heightPixels - a.dp(196));
    final ScrollView[] scrollRef = new ScrollView[1];
    final int[] listHeight = {0};
    Set<String> renderedGroups = new HashSet<>();
    for (int i = 0; i < categories.size(); i++) {
      Category category = categories.get(i);
      if (category.group == null) {
        Switch sw = new Switch(a);
        sw.setChecked((mask & (1 << i)) != 0);
        checks[i] = sw;
        list.addView(filterRow(i, category.name, sw, false), -1, a.dp(46));
        listHeight[0] += a.dp(46);
        continue;
      }
      Group group = category.group;
      if (!renderedGroups.add(group.id)) continue;
      List<Integer> kids = new ArrayList<>();
      for (int j = i; j < categories.size(); j++)
        if (categories.get(j).group == group) kids.add(j);
      final Switch[] childSwitches = new Switch[kids.size()];
      final boolean[] syncing = {false};
      Switch master = new Switch(a);
      LinearLayout children = new LinearLayout(a);
      children.setOrientation(LinearLayout.VERTICAL);
      boolean all = true;
      for (int k = 0; k < kids.size(); k++) {
        int index = kids.get(k);
        Switch sw = new Switch(a);
        sw.setChecked((mask & (1 << index)) != 0);
        checks[index] = sw;
        childSwitches[k] = sw;
        sw.setOnCheckedChangeListener(
            (b, c) -> {
              if (syncing[0]) return;
              boolean every = true;
              for (Switch child : childSwitches) if (!child.isChecked()) every = false;
              syncing[0] = true;
              master.setChecked(every);
              syncing[0] = false;
            });
        if (!sw.isChecked()) all = false;
        children.addView(filterRow(index, categories.get(index).name, sw, true), -1, a.dp(46));
      }
      syncing[0] = true;
      master.setChecked(all);
      syncing[0] = false;
      master.setOnCheckedChangeListener(
          (b, c) -> {
            if (syncing[0]) return;
            syncing[0] = true;
            for (Switch child : childSwitches) child.setChecked(c);
            syncing[0] = false;
            master.setChecked(c);
          });
      ImageView chevron = new ImageView(a);
      LinearLayout header = groupHeader(group, master, chevron);
      children.setVisibility(View.GONE);
      int childHeight = a.dp(46) * kids.size();
      header.setOnClickListener(
          v -> {
            boolean show = children.getVisibility() != View.VISIBLE;
            children.setVisibility(show ? View.VISIBLE : View.GONE);
            chevron.animate().rotation(show ? 90 : 0).setDuration(150).start();
            listHeight[0] += show ? childHeight : -childHeight;
            ScrollView scroll = scrollRef[0];
            if (scroll != null)
              scroll.post(
                  () -> {
                    ViewGroup.LayoutParams params = scroll.getLayoutParams();
                    params.height = Math.min(maxList, listHeight[0]);
                    scroll.setLayoutParams(params);
                  });
          });
      list.addView(header, -1, a.dp(46));
      list.addView(children, -1, -2);
      listHeight[0] += a.dp(46);
    }
    Switch pic = new Switch(a);
    pic.setChecked(photos);
    list.addView(filterRow(-1, a.getString(R.string.photo_pins), pic, false), -1, a.dp(46));
    listHeight[0] += a.dp(46);

    ScrollView scroll = new ScrollView(a);
    scroll.addView(list);
    scrollRef[0] = scroll;
    panel.addView(scroll, -1, Math.min(maxList, listHeight[0]));

    LinearLayout footer = a.row();
    footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    footer.addView(link(android.R.string.cancel, v -> dialog.dismiss()), -2, a.dp(48));
    footer.addView(
        link(
            android.R.string.ok,
            v -> {
              mask = 0;
              for (int j = 0; j < checks.length; j++) if (checks[j].isChecked()) mask |= 1 << j;
              photos = pic.isChecked();
              prefs.edit().putInt("places", mask).putBoolean("pictures", photos).apply();
              dialog.dismiss();
              refresh();
            }),
        -2,
        a.dp(48));
    panel.addView(footer, -1, a.dp(48));

    dialog.setContentView(panel);
    dialog.show();
    window.setLayout(
        Math.min(a.dp(540), a.getResources().getDisplayMetrics().widthPixels - a.dp(24)), -2);
    WindowManager.LayoutParams params = window.getAttributes();
    params.y = a.dp(14);
    window.setAttributes(params);
  }
}
