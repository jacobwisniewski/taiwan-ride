package tw.ride;

import static org.maplibre.android.style.layers.PropertyFactory.*;

import android.app.*;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.*;
import org.maplibre.android.geometry.*;
import org.maplibre.android.maps.*;
import org.maplibre.android.style.layers.*;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.*;

public class Main extends Activity {
  Places places;
  RiderLocation rider;
  Bundle restore;
  DataStore data;
  FrameLayout loading;
  TextView loadingStatus, loadingRetry;
  ProgressBar loadingBar;
  boolean styleReady, dataReady;

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    if (pickerOpen) out.putString("gpx", pendingGpx);
    out.putBoolean("expanded", expanded);
    out.putInt("profile", mode);
    out.putBoolean("roads", roads);
    out.putBoolean("satellite", satellite);
    ArrayList<String> saved = new ArrayList<>();
    for (Point pin : pins) saved.add(pin.toJson());
    out.putStringArrayList("pins", saved);
  }

  final Updates updates = new Updates(this);
  MapView view;
  MapLibreMap map;
  Style style;
  Network net;
  final ExecutorService worker = Executors.newSingleThreadExecutor();
  int mode, epoch;
  volatile int hills;
  volatile int request;
  boolean roads = true, satellite, mark;
  final List<Point> pins = new ArrayList<>(), hazards = new ArrayList<>();
  Network.Ride ride;
  LinearLayout sheet;
  int ink = 0xff182939, accent = 0xff006953;
  int[] colors = {0xff087f60, 0xff3789be, 0xffdc8223, 0xffce4350};

  int dp(int d) {
    return Math.round(d * getResources().getDisplayMetrics().density);
  }

  String[] array(int id) {
    return getResources().getStringArray(id);
  }

  GradientDrawable bg(int color, int r) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(r));
    return d;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  TextView text(String s, int size, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setGravity(Gravity.CENTER);
    t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
    return t;
  }

  TextView button(String label, View.OnClickListener action) {
    Button b = new Button(this);
    b.setAllCaps(false);
    b.setText(label);
    b.setTextColor(ink);
    b.setTextSize(15);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setPadding(dp(10), 0, dp(10), 0);
    b.setBackground(bg(0xffffffff, 24));
    b.setStateListAnimator(null);
    b.setOnClickListener(action);
    return b;
  }

  void floating(FrameLayout root, View v, int gravity, int width, int height) {
    FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width, height, gravity);
    int m = dp(14);
    p.setMargins(m, m, m, m);
    v.setElevation(dp(4));
    root.addView(v, p);
  }

  void flex(LinearLayout group, View v, int h) {
    group.addView(v, new LinearLayout.LayoutParams(0, dp(h), 1));
  }

  String read(InputStream in) throws IOException {
    try (BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
      StringBuilder s = new StringBuilder();
      String line;
      while ((line = r.readLine()) != null) s.append(line);
      return s.toString();
    }
  }

  String asset(String file) throws IOException {
    return read(getAssets().open(file));
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    hills = getPreferences(0).getInt("hills", Hills.BALANCED);
    if (state != null) {
      pendingGpx = state.getString("gpx");
      pickerOpen = pendingGpx != null;
    }
    restore = state;
    MapLibre.getInstance(this);

    try {
      JSONArray a = new JSONArray(getPreferences(0).getString("hazards", "[]"));
      for (int i = 0; i < a.length(); i++) hazards.add(Point.fromJson(a.getString(i)));
    } catch (Exception ignored) {
    }
    FrameLayout root = new FrameLayout(this);
    root.setBackgroundColor(0xfff2f4f1);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i;
        });
    getWindow().getDecorView().setSystemUiVisibility(0x2000 | 0x10);
    setContentView(root);
    view = new MapView(this);
    root.addView(view);
    view.onCreate(null);
    TextView menu = button("⋮", this::options);
    menu.setTextSize(25);
    menu.setContentDescription(getString(R.string.layers));
    floating(root, menu, Gravity.TOP | Gravity.END, dp(48), dp(48));
    ImageButton discover = new ImageButton(this);
    discover.setImageResource(R.drawable.ic_places);
    discover.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22006953), bg(0xffffffff, 24), null));
    discover.setPadding(0, 0, 0, 0);
    discover.setContentDescription(getString(R.string.places));
    discover.setTooltipText(getString(R.string.places));
    discover.setOnClickListener(v -> places.filters());
    discover.setEnabled(false);
    floating(root, discover, Gravity.TOP | Gravity.START, dp(48), dp(48));
    ImageButton locate = new ImageButton(this);
    locate.setImageResource(R.drawable.ic_locate);
    locate.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22006953), bg(0xffffffff, 24), null));
    locate.setPadding(0, 0, 0, 0);
    locate.setContentDescription(getString(R.string.locate));
    locate.setTooltipText(getString(R.string.locate));
    locate.setEnabled(false);
    floating(root, locate, Gravity.TOP | Gravity.END, dp(48), dp(48));
    ((FrameLayout.LayoutParams) locate.getLayoutParams()).topMargin = dp(72);
    sheet = row();
    sheet.setOrientation(LinearLayout.VERTICAL);
    sheet.setBackground(bg(0xffffffff, 24));
    sheet.setPadding(dp(12), dp(8), dp(12), dp(12));
    floating(root, sheet, Gravity.BOTTOM, -1, -2);
    sheet.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (map != null && b - t != ob - ot) {
            map.setPadding(0, dp(64), 0, b - t + dp(20));
            map.getUiSettings().setAttributionMargins(dp(12), 0, 0, b - t + dp(24));
            map.getUiSettings().setLogoMargins(dp(46), 0, 0, b - t + dp(24));
          }
        });
    menu.setEnabled(false);
    setupLoading(root);
    data = new DataStore(this);
    data.start(dataListener);
    view.getMapAsync(
        m -> {
          map = m;
          m.getUiSettings().setRotateGesturesEnabled(false);
          m.getUiSettings().setTiltGesturesEnabled(false);
          m.getUiSettings().setCompassEnabled(false);
          try {
            m.setStyle(
                new Style.Builder().fromJson(mapStyle()),
                s -> {
                  style = s;
                  rider = new RiderLocation(this, locate);
                  locate.setEnabled(true);
                  discover.setEnabled(true);
                  menu.setEnabled(true);
                  map.addOnMapClickListener(
                      p -> {
                        tap(Point.fromLngLat(p.getLongitude(), p.getLatitude()));
                        return true;
                      });
                  view.setOnTouchListener(this::touchPin);
                  map.addOnCameraIdleListener(this::drawRoads);
                  styleReady = true;
                  maybeBegin();
                });
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  final DataStore.Listener dataListener =
      new DataStore.Listener() {
        public void onProgress(String message, long done, long total) {
          showDataProgress(message, done, total);
        }

        public void onReady() {
          loading.setVisibility(View.GONE);
          dataReady = true;
          maybeBegin();
        }

        public void onUpdated(boolean routingChanged, boolean schemaChanged) {
          loading.setVisibility(View.GONE);
          Toast.makeText(Main.this, R.string.data_updated, Toast.LENGTH_SHORT).show();
          if (schemaChanged) {
            recreate();
            return;
          }
          if (routingChanged) load();
          else if (places != null) places.refresh();
        }

        public void onUpToDate() {
          loading.setVisibility(View.GONE);
          Toast.makeText(Main.this, R.string.data_current, Toast.LENGTH_SHORT).show();
        }

        public void onError(String message, boolean initial) {
          if (initial) {
            loading.setVisibility(View.VISIBLE);
            loadingBar.setVisibility(View.GONE);
            loadingStatus.setText(message);
            loadingRetry.setVisibility(View.VISIBLE);
          } else {
            loading.setVisibility(View.GONE);
            Toast.makeText(Main.this, message, Toast.LENGTH_SHORT).show();
          }
        }
      };

  void setupLoading(FrameLayout root) {
    loading = new FrameLayout(this);
    loading.setBackgroundColor(0xfff2f4f1);
    loading.setClickable(true);
    loading.setFocusable(true);
    loading.setElevation(dp(12));
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setGravity(Gravity.CENTER_HORIZONTAL);
    card.setPadding(dp(28), dp(24), dp(28), dp(24));
    TextView title = text("Taiwan Ride", 24, ink);
    card.addView(title, -2, -2);
    loadingStatus = text(getString(R.string.data_checking), 15, 0xff526564);
    loadingStatus.setPadding(0, dp(12), 0, dp(18));
    card.addView(loadingStatus, -1, -2);
    loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    loadingBar.setMax(100);
    loadingBar.setIndeterminate(true);
    card.addView(loadingBar, new LinearLayout.LayoutParams(dp(260), dp(8)));
    loadingRetry = button(getString(R.string.data_retry), v -> retryData());
    loadingRetry.setVisibility(View.GONE);
    LinearLayout.LayoutParams retry =
        new LinearLayout.LayoutParams(dp(160), dp(48));
    retry.topMargin = dp(16);
    card.addView(loadingRetry, retry);
    loading.addView(card, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    root.addView(loading, new FrameLayout.LayoutParams(-1, -1));
  }

  void retryData() {
    loadingRetry.setVisibility(View.GONE);
    loadingBar.setVisibility(View.VISIBLE);
    loadingBar.setIndeterminate(true);
    loadingStatus.setText(R.string.data_checking);
    data.retry();
  }

  void maybeBegin() {
    if (!styleReady || !dataReady || places != null || isDestroyed()) return;
    places = new Places(this);
    load();
  }

  void showDataProgress(String message, long done, long total) {
    if (loading == null) return;
    loading.setVisibility(View.VISIBLE);
    loadingRetry.setVisibility(View.GONE);
    loadingBar.setVisibility(View.VISIBLE);
    if (total > 0) {
      int percent = (int) Math.min(100, done * 100 / total);
      loadingBar.setIndeterminate(false);
      loadingBar.setProgress(percent);
      loadingStatus.setText(
          message + "\n" + percent + "% · " + size(done) + " / " + size(total));
    } else {
      loadingBar.setIndeterminate(true);
      loadingStatus.setText(message);
    }
  }

  String size(long bytes) {
    if (bytes >= 1048576) return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
    if (bytes >= 1024) return Math.round(bytes / 1024.0) + " KB";
    return bytes + " B";
  }

  String mapStyle() throws IOException {
    String json = asset("style.json");
    android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
    if (cm.getActiveNetwork() == null) {
      try {
        JSONObject obj = new JSONObject(json);
        JSONObject sources = obj.getJSONObject("sources");
        sources.remove("tiles");
        sources.remove("satellite");
        obj.remove("glyphs");
        JSONArray layers = obj.getJSONArray("layers");
        for (int i = layers.length() - 1; i >= 0; i--) {
          String id = layers.getJSONObject(i).getString("id");
          if (id.startsWith("base-") || id.equals("satellite")) layers.remove(i);
        }
        return obj.toString();
      } catch (JSONException e) {
        throw new IOException(e);
      }
    }
    return json;
  }

  void source(String id, List<Feature> items) {
    ((GeoJsonSource) style.getSource(id)).setGeoJson(FeatureCollection.fromFeatures(items));
  }

  LatLng coord(Point p) {
    return new LatLng(p.latitude(), p.longitude());
  }

  volatile int frame;
  final ExecutorService drawing = Executors.newSingleThreadExecutor();

  void drawRoads() {
    int token = ++frame;
    if (net == null) return;
    double zoom = map.getCameraPosition().zoom;
    if (zoom < 11) {
      source("roads", Collections.emptyList());
      return;
    }
    LatLngBounds b = map.getProjection().getVisibleRegion().latLngBounds;
    double w = b.longitudeWest, e = b.longitudeEast, n = b.latitudeNorth, s = b.latitudeSouth;
    drawing.execute(
        () -> {
          if (frame != token) return;
          String json = net.roads(w, s, e, n, zoom);
          runOnUiThread(
              () -> {
                if (frame == token) ((GeoJsonSource) style.getSource("roads")).setGeoJson(json);
              });
        });
  }

  void load() {
    int id = ++epoch;
    reset();
    map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(23.65, 120.98), 6.6));
    worker.execute(
        () -> {
          try {
            Network n =
                new Network(
                    data.open("routing.pack"),
                    new File(getCacheDir(), "taiwan-turns-261227.bin"));
            new File(getCacheDir(), "taiwan-261227.bin").delete();
            n.readGrades(data.open("grades.bin"));
            n.terrain = new Terrain(data.open("heights.bin"), n.count);
            String overview = data.read("overview.json");
            runOnUiThread(
                () -> {
                  if (id != epoch) return;
                  net = n;
                  ((GeoJsonSource) style.getSource("overview")).setGeoJson(overview);
                  drawRoads();
                  if (restore != null) {
                    expanded = restore.getBoolean("expanded");
                    mode = restore.getInt("profile");
                    roads = restore.getBoolean("roads", true);
                    satellite =
                        restore.getBoolean("satellite")
                            && style != null
                            && style.getLayer("satellite") != null;
                    ArrayList<String> saved = restore.getStringArrayList("pins");
                    if (saved != null)
                      for (String str : saved) {
                        saveEdit();
                        pins.add(Point.fromJson(str));
                      }
                    restore = null;
                    calculate();
                    return;
                  }
                  render();
                });
          } catch (Exception e) {
            android.util.Log.e("Ride", "load", e);
            runOnUiThread(
                () -> {
                  if (id == epoch) {
                    toast(R.string.failed);
                    sheet.removeAllViews();
                    sheet.addView(button(getString(R.string.retry), v -> load()));
                  }
                });
          }
        });
  }

  void toast(int id) {
    Toast.makeText(this, id, Toast.LENGTH_SHORT).show();
  }

  void reset() {
    expanded = false;
    pending = -1;
    history.reset();
    moving = -1;
    inserting = -1;
    pins.clear();
    ride = null;
    mark = false;
    request++;
    render();
  }

  void tap(Point p) {
    if (net == null) return;
    for (Point h : hazards)
      if (close(p, h)) {
        new AlertDialog.Builder(this)
            .setMessage(R.string.remove)
            .setPositiveButton(
                android.R.string.ok,
                (d, i) -> {
                  hazards.remove(h);
                  saveHazards();
                })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
        return;
      }
    if (mark) {
      hazards.add(p);
      mark = false;
      saveHazards();
      return;
    }
    if (moving < 0 && inserting < 0) {
      for (int i = 0; i < pins.size(); i++)
        if (close(p, pins.get(i))) {
          editPin(i);
          return;
        }
      if (ride != null) {
        android.graphics.PointF q = map.getProjection().toScreenLocation(coord(p));
        float d = dp(9);
        List<Feature> hits =
            map.queryRenderedFeatures(
                new android.graphics.RectF(q.x - d, q.y - d, q.x + d, q.y + d), "path");
        for (Feature hit : hits)
          if (hit.hasProperty("leg")) {
            inserting = hit.getNumberProperty("leg").intValue() + 1;
            if (inserting >= pins.size()) {
              inserting = -1;
              break;
            }
            render();
            return;
          }
      }
      if (places.tap(p)) return;
    }
    place(p);
  }

  final RouteHistory history = new RouteHistory();
  int moving = -1, inserting = -1, drag = -1;
  float downX, downY;
  boolean dragged;

  void saveEdit() {
    history.save(pins);
  }

  void undo() {
    moving = inserting = -1;
    history.undo(pins);
    calculate();
  }

  void redo() {
    moving = inserting = -1;
    history.redo(pins);
    calculate();
  }

  void editPin(int index) {
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.stop, index + 1))
        .setItems(
            new String[] {getString(R.string.move_stop), getString(R.string.delete_stop)},
            (d, item) -> {
              if (item == 0) {
                moving = index;
                render();
              } else {
                saveEdit();
                pins.remove(index);
                calculate(true);
              }
            })
        .show();
  }

  boolean touchPin(View v, MotionEvent e) {
    if (map == null || net == null || mark || moving >= 0 || inserting >= 0) return false;
    android.graphics.PointF pos = new android.graphics.PointF(e.getX(), e.getY());
    LatLng ll = map.getProjection().fromScreenLocation(pos);
    Point p = Point.fromLngLat(ll.getLongitude(), ll.getLatitude());
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      drag = -1;
      dragged = false;
      downX = e.getX();
      downY = e.getY();
      for (int i = 0; i < pins.size(); i++)
        if (close(p, pins.get(i))) {
          drag = i;
          break;
        }
    }
    if (drag < 0) return false;
    if (e.getActionMasked() == MotionEvent.ACTION_CANCEL || e.getPointerCount() > 1) {
      drag = -1;
      render();
      return true;
    }
    if (Math.hypot(e.getX() - downX, e.getY() - downY)
        > ViewConfiguration.get(this).getScaledTouchSlop()) dragged = true;
    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
      int i = drag;
      drag = -1;
      if (dragged) {
        moving = i;
        place(p);
        if (moving >= 0) {
          moving = -1;
          render();
        }
      } else editPin(i);
    } else if (dragged) drawPins(p);
    return true;
  }

  void place(Point p) {
    int id = net.snap(p);
    if (id < 0) {
      toast(R.string.outside);
      return;
    }
    p = net.point(id);
    int i = moving >= 0 ? moving : inserting >= 0 ? inserting : pins.size();
    int next = moving >= 0 ? i + 1 : i;
    if (i > 0 && pins.get(i - 1).equals(p) || next < pins.size() && pins.get(next).equals(p)) {
      toast(R.string.duplicate);
      return;
    }
    saveEdit();
    if (moving >= 0) pins.set(i, p);
    else pins.add(i, p);
    moving = inserting = -1;
    calculate(true);
  }

  boolean close(Point a, Point b) {
    android.graphics.PointF x = map.getProjection().toScreenLocation(coord(a)),
        y = map.getProjection().toScreenLocation(coord(b));
    return Math.hypot(x.x - y.x, x.y - y.y) < dp(14);
  }

  void saveHazards() {
    JSONArray a = new JSONArray();
    for (Point p : hazards) a.put(p.toJson());
    getPreferences(0).edit().putString("hazards", a.toString()).apply();
    render();
  }

  Network.Ride[] choices = new Network.Ride[3];
  List<Point> itinerary = Collections.emptyList();
  final Map<String, Network.Ride> legs =
      new LinkedHashMap<String, Network.Ride>(24, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Network.Ride> entry) {
          return size() > 24;
        }
      };

  Network.Ride route(List<Point> stops, int profile, int token) {
    int preference = profile == 2 ? Hills.IGNORE : hills;
    Network.Ride total = new Network.Ride();
    for (int i = 1; i < stops.size(); i++) {
      if (token != request) return null;
      Point a = stops.get(i - 1), b = stops.get(i);
      String key = preference + "/" + profile + "/" + a.toJson() + "/" + b.toJson();
      Network.Ride leg = legs.get(key);
      if (leg == null) {
        try {
          leg = net.solve(net.snap(a), net.snap(b), profile, preference, () -> token != request);
        } catch (Exception ex) {
          android.util.Log.w("Ride", "leg", ex);
          return null;
        }
        if (leg == null) return null;
        if (preference != Hills.IGNORE) {
          String baseline = Hills.IGNORE + key.substring(key.indexOf('/'));
          Network.Ride base = legs.get(baseline);
          if (base == null) {
            base =
                net.solve(net.snap(a), net.snap(b), profile, Hills.IGNORE, () -> token != request);
            if (base == null) return null;
            legs.put(baseline, base);
          }
          leg = Hills.choose(base, leg);
          if (leg == base && preference == Hills.FLAT) {
            String moderate = Hills.BALANCED + key.substring(key.indexOf('/'));
            Network.Ride fallback = legs.get(moderate);
            if (fallback == null) {
              fallback =
                  net.solve(
                      net.snap(a), net.snap(b), profile, Hills.BALANCED, () -> token != request);
              if (fallback == null) return null;
              fallback = Hills.choose(base, fallback);
              legs.put(moderate, fallback);
            }
            leg = fallback;
          }
        }
        legs.put(key, leg);
      }
      total.append(leg, i - 1);
    }
    return total;
  }

  void calculate() {
    calculate(false);
  }

  void calculate(boolean reject) {
    pending = -1;
    int id = ++request;
    failed = false;
    ride = null;
    render();
    if (pins.size() < 2) return;
    List<Point> stops = new ArrayList<>(pins);
    if (!stops.equals(itinerary)) {
      choices = new Network.Ride[3];
      itinerary = stops;
    }
    int profile = mode;
    Network.Ride saved = choices[profile];
    worker.execute(
        () -> {
          if (id != request) return;
          Network.Ride r = saved != null ? saved : route(stops, profile, id);
          runOnUiThread(
              () -> {
                if (id != request) return;
                if (r == null) {
                  toast(R.string.failed);
                  if (reject) {
                    if (history.canUndo()) history.rollback(pins);
                    else pins.remove(pins.size() - 1);
                    calculate();
                    return;
                  }
                  failed = true;
                  render();
                  return;
                }
                choices[profile] = r;
                ride = r;
                alternatives(id);
                render();
                if (r != null)
                  sheet.post(
                      () -> {
                        if (id != request) return;
                        LatLngBounds.Builder bounds = new LatLngBounds.Builder();
                        for (Feature f : r.lines)
                          for (Point p : ((LineString) f.geometry()).coordinates())
                            bounds.include(coord(p));
                        CameraPosition fit =
                            map.getCameraForLatLngBounds(
                                bounds.build(), new int[] {dp(40), dp(96), dp(40), dp(138)});
                        if (fit != null)
                          map.easeCamera(
                              CameraUpdateFactory.newCameraPosition(
                                  new CameraPosition.Builder(fit)
                                      .zoom(Math.min(17, fit.zoom - .85))
                                      .build()),
                              350);
                      });
              });
        });
  }

  static final int SAVE_GPX = 73;
  String pendingGpx;
  boolean pickerOpen;

  void exportTrack() {
    Network.Ride selected = ride;
    if (selected == null || pendingGpx != null) return;
    pendingGpx = "ride-" + UUID.randomUUID() + ".gpx";
    File file = new File(getCacheDir(), pendingGpx);
    String name = "Taiwan Ride " + distance(selected.distance) + ".gpx";
    drawing.execute(
        () -> {
          try {
            try (OutputStream out = new FileOutputStream(file)) {
              Gpx.write(selected, out);
            }
            runOnUiThread(
                () -> {
                  if (isDestroyed() || isFinishing()) {
                    file.delete();
                    return;
                  }
                  try {
                    pickerOpen = true;
                    startActivityForResult(
                        new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(Gpx.MIME)
                            .putExtra(Intent.EXTRA_TITLE, name),
                        SAVE_GPX);
                  } catch (RuntimeException ex) {
                    file.delete();
                    pendingGpx = null;
                    toast(R.string.gpx_error);
                  }
                });
          } catch (IOException ex) {
            file.delete();
            runOnUiThread(
                () -> {
                  pendingGpx = null;
                  toast(R.string.gpx_error);
                });
          }
        });
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code != SAVE_GPX || pendingGpx == null) return;
    pickerOpen = false;
    File file = new File(getCacheDir(), pendingGpx);
    pendingGpx = null;
    if (result != RESULT_OK || data == null || data.getData() == null) {
      file.delete();
      return;
    }
    Uri uri = data.getData();
    drawing.execute(
        () -> {
          try {
            try (InputStream in = new FileInputStream(file);
                OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
              if (out == null) throw new IOException();
              byte[] buffer = new byte[32768];
              for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            }
            runOnUiThread(
                () -> {
                  if (isDestroyed() || isFinishing()) return;
                  new AlertDialog.Builder(this)
                      .setTitle(R.string.gpx_saved)
                      .setMessage(R.string.gpx_info)
                      .setNegativeButton(android.R.string.ok, null)
                      .setPositiveButton(
                          R.string.gpx_open,
                          (dialog, id) -> {
                            Intent open =
                                new Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(uri, Gpx.MIME)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try {
                              startActivity(
                                  Intent.createChooser(open, getString(R.string.gpx_open)));
                            } catch (RuntimeException e) {
                              toast(R.string.gpx_saved);
                            }
                          })
                      .show();
                });
          } catch (IOException | SecurityException e) {
            runOnUiThread(() -> toast(R.string.gpx_error));
          } finally {
            file.delete();
          }
        });
  }

  boolean connected() {
    android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
    return cm != null && cm.getActiveNetwork() != null;
  }

  void setSatellite(boolean on) {
    if (on == satellite) return;
    if (on && !connected()) {
      toast(R.string.satellite_offline);
      return;
    }
    satellite = on;
    if (on && (style == null || style.getLayer("satellite") == null)) {
      recreate();
      return;
    }
    render();
  }

  void chooseTerrain() {
    new AlertDialog.Builder(this)
        .setTitle(R.string.terrain)
        .setSingleChoiceItems(
            array(R.array.hills),
            hills,
            (dialog, i) -> {
              dialog.dismiss();
              if (i == hills) return;
              hills = i;
              getPreferences(0).edit().putInt("hills", i).apply();
              choices = new Network.Ride[3];
              if (pins.size() >= 2) calculate();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  void optionAction(LinearLayout panel, int title, Runnable action) {
    LinearLayout line = row();
    line.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    TextView label = text(getString(title), 15, ink);
    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    label.setPadding(dp(4), 0, 0, 0);
    line.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
    line.setOnClickListener(v -> action.run());
    panel.addView(line, -1, dp(44));
  }

  void options(View anchor) {
    Dialog dialog = new Dialog(this);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(
        new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
    window.setGravity(Gravity.BOTTOM);
    window.setDimAmount(.18f);
    dialog.setCanceledOnTouchOutside(true);
    LinearLayout panel = new LinearLayout(this);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setBackground(bg(0xffffffff, 26));
    panel.setClipToOutline(true);
    int pad = dp(20);
    panel.setPadding(pad, dp(8), pad, dp(12));

    LinearLayout heading = row();
    TextView title = text(getString(R.string.layers), 21, ink);
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    flex(heading, title, 48);
    action(heading, R.drawable.ic_clear_route, android.R.string.cancel, v -> dialog.dismiss());
    panel.addView(heading, -1, dp(48));

    LinearLayout styles = row();
    styles.setBackground(bg(0xffedf1f2, 18));
    TextView[] tabs = new TextView[2];
    Runnable paintTabs =
        () -> {
          for (int i = 0; i < tabs.length; i++) {
            boolean selected = (i == 1) == satellite;
            tabs[i].setBackground(bg(selected ? accent : 0, 18));
            tabs[i].setTextColor(selected ? -1 : ink);
          }
        };
    for (int i = 0; i < 2; i++) {
      final boolean sat = i == 1;
      TextView tab =
          button(
              getString(sat ? R.string.map_satellite : R.string.map_streets),
              v -> {
                setSatellite(sat);
                paintTabs.run();
              });
      tab.setPadding(0, 0, 0, 0);
      tab.setTextSize(14);
      tabs[i] = tab;
      flex(styles, tab, 44);
    }
    paintTabs.run();
    panel.addView(styles, -1, dp(44));

    Switch stress = new Switch(this);
    stress.setText(R.string.roads);
    stress.setTextSize(15);
    stress.setTextColor(ink);
    stress.setPadding(dp(4), 0, 0, 0);
    stress.setChecked(roads);
    stress.setMinimumHeight(dp(48));
    stress.setOnCheckedChangeListener(
        (b, c) -> {
          roads = c;
          render();
        });
    panel.addView(stress, -1, dp(48));

    LinearLayout terrain = row();
    terrain.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x14006953), null, null));
    TextView terrainLabel = text(getString(R.string.terrain), 15, ink);
    terrainLabel.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    terrainLabel.setPadding(dp(4), 0, 0, 0);
    terrain.addView(terrainLabel, new LinearLayout.LayoutParams(0, -1, 1));
    terrain.addView(text(array(R.array.hills)[hills], 14, 0xff52656c), -2, -1);
    ImageView chevron = new ImageView(this);
    chevron.setImageResource(R.drawable.ic_chevron_right);
    terrain.addView(chevron, dp(32), dp(44));
    terrain.setOnClickListener(
        v -> {
          dialog.dismiss();
          chooseTerrain();
        });
    panel.addView(terrain, -1, dp(46));

    View divider = new View(this);
    divider.setBackgroundColor(0xffedf1f2);
    LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, dp(1));
    line.setMargins(0, dp(6), 0, dp(6));
    panel.addView(divider, line);

    if (ride != null)
      optionAction(
          panel,
          R.string.export_gpx,
          () -> {
            dialog.dismiss();
            exportTrack();
          });
    optionAction(
        panel,
        R.string.hazard,
        () -> {
          dialog.dismiss();
          moving = inserting = -1;
          mark = !mark;
          render();
        });
    optionAction(
        panel,
        R.string.about,
        () -> {
          dialog.dismiss();
          details();
        });
    optionAction(
        panel,
        R.string.data_update,
        () -> {
          dialog.dismiss();
          data.check(true);
        });
    optionAction(
        panel,
        R.string.updates,
        () -> {
          dialog.dismiss();
          updates.check(true);
        });

    dialog.setContentView(panel);
    dialog.show();
    window.setLayout(
        Math.min(dp(540), getResources().getDisplayMetrics().widthPixels - dp(24)), -2);
    WindowManager.LayoutParams params = window.getAttributes();
    params.y = dp(14);
    window.setAttributes(params);
  }

  String distance(double m) {
    return Terrain.distance(
        getResources().getConfiguration().getLocales().get(0),
        m,
        getString(R.string.metres),
        getString(R.string.km));
  }

  String time(int m) {
    if (m >= 60 && m % 60 == 0) return getString(R.string.whole_hours, m / 60);
    return m < 60 ? getString(R.string.minutes, m) : getString(R.string.hours, m / 60, m % 60);
  }

  String sign(double value) {
    return value > 0 ? "+" : value < 0 ? "−" : "";
  }

  boolean expanded, failed;
  int pending = -1;

  void switchProfile(int k) {
    if (ride == null) {
      if (mode != k) {
        mode = k;
        calculate();
      }
      return;
    }
    if (choices[k] == null) {
      pending = k;
      return;
    }
    pending = -1;
    mode = k;
    ride = choices[k];
    render();
  }

  final TextView[] profileButtons = new TextView[3];
  final boolean[] finished = new boolean[3];

  void alternatives(int token) {
    List<Point> stops = itinerary;
    for (int i = 0; i < 3; i++) {
      int k = i;
      finished[k] = choices[k] != null;
      if (finished[k]) continue;
      worker.execute(
          () -> {
            if (token != request) return;
            Network.Ride result = route(stops, k, token);
            runOnUiThread(
                () -> {
                  if (token != request) return;
                  choices[k] = result;
                  finished[k] = true;
                  updateButton(k);
                  if (pending == k && result != null) switchProfile(k);
                });
          });
    }
  }

  void updateButton(int k) {
    String title = array(R.array.profiles)[k];
    Network.Ride option = choices[k];
    String metrics;
    if (option == null) metrics = finished[k] ? "—" : "…";
    else {
      boolean active = k == mode;
      int min = (int) Math.ceil(option.minutes) - (active ? 0 : (int) Math.ceil(ride.minutes));
      double d = option.distance - (active ? 0 : ride.distance);
      int gain = option.ascent - (active ? 0 : ride.ascent);
      metrics =
          (active ? "" : sign(min))
              + time(Math.abs(min))
              + "\n"
              + (active ? "" : sign(Math.round(d)))
              + distance(Math.abs(d))
              + "\n↑ "
              + (active ? "" : sign(gain))
              + distance(Math.abs(gain));
    }
    android.text.SpannableString label = new android.text.SpannableString(title + "\n" + metrics);
    label.setSpan(
        new android.text.style.RelativeSizeSpan(.87f), title.length() + 1, label.length(), 0);
    label.setSpan(
        new android.text.style.ForegroundColorSpan(k == mode ? 0xffe0fff5 : 0xff495d68),
        title.length() + 1,
        label.length(),
        0);
    profileButtons[k].setText(label);
  }

  String summary(Network.Ride r) {
    int minutes = (int) Math.ceil(r.minutes);
    return distance(r.distance) + " · " + time(minutes) + " · ↑ " + distance(r.ascent);
  }

  void drawPins(Point preview) {
    List<Feature> dots = new ArrayList<>();
    for (int i = 0; i < pins.size(); i++) {
      Feature f = Feature.fromGeometry(preview != null && i == drag ? preview : pins.get(i));
      f.addNumberProperty("index", i == 0 ? 0 : i == pins.size() - 1 ? 1 : 2);
      dots.add(f);
    }
    source("dots", dots);
  }

  void render() {
    drawPins(null);
    List<Feature> flags = new ArrayList<>();
    for (Point h : hazards) flags.add(Feature.fromGeometry(h));

    source("hazards", flags);
    source("route", ride == null ? Collections.emptyList() : ride.lines);
    Layer satelliteLayer = style.getLayer("satellite");
    if (satelliteLayer != null)
      satelliteLayer.setProperties(visibility(satellite ? "visible" : "none"));
    for (Layer layer : style.getLayers()) {
      String id = layer.getId();
      if (id.startsWith("base-")) {
        boolean label = id.equals("base-place") || id.equals("base-transportation_name");
        layer.setProperties(visibility(!satellite || label ? "visible" : "none"));
      }
    }
    style
        .getLayer("arteries")
        .setProperties(visibility(roads && !satellite ? "visible" : "none"));
    style
        .getLayer("network")
        .setProperties(
            visibility(roads ? "visible" : "none"), lineOpacity(ride == null ? .64f : .16f));
    sheet.removeAllViews();
    LinearLayout title = row();
    sheet.addView(title, -1, dp(48));
    String heading =
        ride != null
            ? summary(ride)
            : getString(
                pins.size() >= 2
                    ? failed ? R.string.no_route : R.string.routing
                    : net == null
                        ? R.string.loading
                        : pins.isEmpty() ? R.string.start : R.string.finish);
    if (moving >= 0 || inserting >= 0) heading = getString(R.string.place_stop);
    TextView label = text(mark ? getString(R.string.mark) : heading, 17, ink);
    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    label.setPadding(dp(6), 0, 0, 0);
    if (ride != null && !mark && moving < 0 && inserting < 0) {
      label.setMaxLines(1);
      label.setHorizontallyScrolling(false);
      label.setAutoSizeTextTypeUniformWithConfiguration(
          10, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      label.setOnClickListener(v -> toggleDetails());
      label.setContentDescription(
          heading + " " + getString(expanded ? R.string.collapse : R.string.expand));
    }
    flex(title, label, 48);
    boolean editing = !mark && moving < 0 && inserting < 0;
    boolean preview = editing && ride != null;
    if (editing && (history.canUndo() || history.canRedo() || !pins.isEmpty()))
      editActions(title);
    if (mark || !pins.isEmpty()) {
      action(
          title,
          R.drawable.ic_clear_route,
          editing ? R.string.clear : android.R.string.cancel,
          v -> {
            if (moving >= 0 || inserting >= 0) {
              moving = inserting = -1;
              render();
              return;
            }
            if (mark) {
              mark = false;
              render();
            } else {
              saveEdit();
              pins.clear();
              expanded = false;
              calculate();
            }
          });
    } else if (!history.canRedo() && !history.canUndo()) {
      TextView key = text("ⓘ", 20, accent);
      key.setContentDescription(getString(R.string.about));
      key.setOnClickListener(v -> details());
      title.addView(key, dp(44), dp(44));
    }
    LinearLayout tabs = row();
    tabs.setBackground(bg(0xffedf1f2, 18));
    int height = ride == null ? 42 : 92;
    sheet.addView(tabs, -1, dp(height));
    for (int i = 0; i < 3; i++) {
      int k = i;
      TextView t =
          button(
              array(R.array.profiles)[i],
              v -> {
                switchProfile(k);
              });
      t.setPadding(0, 0, 0, 0);
      t.setTextSize(14);
      t.setSelected(i == mode);
      t.setBackground(bg(i == mode ? accent : 0, 18));
      t.setTextColor(i == mode ? -1 : ink);
      profileButtons[i] = t;
      if (ride != null) {
        t.setMaxLines(4);
        t.setSingleLine(false);
        t.setGravity(Gravity.CENTER);
        t.setAutoSizeTextTypeUniformWithConfiguration(
            10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        updateButton(i);
      }
      flex(tabs, t, height);
    }
    if (roads || ride != null) {
      LinearLayout key = row();
      sheet.addView(key, -1, dp(36));
      for (int i = 0; i < 4; i++) {
        LinearLayout pair = row();
        pair.setGravity(Gravity.CENTER);
        View dot = new View(this);
        dot.setBackground(bg(colors[i], 5));
        pair.addView(dot, dp(8), dp(8));
        pair.addView(text(" " + array(R.array.levels)[i], 12, ink));
        flex(key, pair, 36);
      }
      key.setOnClickListener(v -> details());
    }
    if (ride != null) {
      LinearLayout bar = row();
      sheet.addView(bar, -1, dp(6));
      for (int i = 1; i <= 4; i++) {
        View part = new View(this);
        part.setBackgroundColor(colors[i - 1]);
        bar.addView(
            part, new LinearLayout.LayoutParams(0, -1, (float) (ride.totals[i] / ride.distance)));
      }
      if (preview) {
        LinearLayout toggle = row();
        toggle.setContentDescription(getString(expanded ? R.string.collapse : R.string.expand));
        toggle.setOnClickListener(v -> toggleDetails());
        if (!expanded) flex(toggle, new ProfileView(this, ride, true), 36);
        else {
          int peak = 0;
          for (double[] point : ride.profile) peak = Math.max(peak, (int) point[1]);
          TextView elevation = text(getString(R.string.elevation, peak), 13, ink);
          elevation.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
          elevation.setPadding(dp(6), 0, 0, 0);
          flex(toggle, elevation, 48);
        }
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_expand_route);
        arrow.setRotation(expanded ? 180 : 0);
        toggle.addView(arrow, dp(48), dp(48));
        sheet.addView(toggle, -1, dp(48));
        if (expanded) showElevation();
      }
    }
  }

  void showElevation() {
    sheet.addView(new ProfileView(this, ride), -1, dp(100));
    String grade = ride.distance < 100 ? "—" : getString(R.string.grade, ride.maxGrade);
    TextView slopes =
        text(
            getString(R.string.slopes, distance(ride.descent), grade, distance(ride.steep)),
            12,
            ink);
    slopes.setOnClickListener(v -> details());
    sheet.addView(slopes, -1, dp(42));
    TextView stats =
        text(
            getString(R.string.trip_stats, pins.size(), ride.turns, ride.difficult, ride.crossings),
            13,
            ink);
    stats.setOnClickListener(v -> details());
    sheet.addView(stats, -1, dp(48));
  }

  void toggleDetails() {
    int oldHeight = sheet.getHeight();
    expanded = !expanded;
    render();
    sheet.post(() -> map.scrollBy(0, (oldHeight - sheet.getHeight()) / 2f));
  }

  void editActions(LinearLayout row) {
    action(row, R.drawable.ic_undo, R.string.undo, v -> undo()).setEnabled(history.canUndo());
    action(row, R.drawable.ic_redo, R.string.redo, v -> redo()).setEnabled(history.canRedo());
  }

  ImageButton action(LinearLayout l, int icon, int id, View.OnClickListener f) {
    ImageButton b = new ImageButton(this);
    b.setImageResource(icon);
    b.setPadding(0, 0, 0, 0);
    b.setImageTintList(
        new android.content.res.ColorStateList(
            new int[][] {{-android.R.attr.state_enabled}, {}}, new int[] {0xffb6c3c5, ink}));
    b.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22006953), null, null));
    b.setContentDescription(getString(id));
    b.setTooltipText(getString(id));
    b.setOnClickListener(f);
    l.addView(b, dp(48), dp(48));
    return b;
  }

  void details() {
    String msg = "";
    if (ride != null) {
      msg =
          getString(
                  R.string.manoeuvres,
                  ride.turns,
                  ride.difficult,
                  ride.crossings,
                  distance(ride.longest))
              + "\n\n";
      for (int i = 1; i <= 4; i++)
        msg +=
            getString(
                    R.string.breakdown,
                    array(R.array.levels)[i - 1],
                    distance(ride.totals[i]),
                    100 * ride.totals[i] / ride.distance)
                + "\n";
    }
    new AlertDialog.Builder(this)
        .setTitle(R.string.about)
        .setMessage(msg + "\n" + getString(R.string.help))
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  public void onBackPressed() {
    if (expanded && ride != null && moving < 0 && inserting < 0 && !mark) {
      toggleDetails();
      return;
    }
    if (moving >= 0 || inserting >= 0) {
      moving = inserting = -1;
      render();
      return;
    }
    if (mark) {
      mark = false;
      render();
    } else if (!pins.isEmpty() && history.canUndo()) {
      undo();
    } else super.onBackPressed();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if (code == RiderLocation.REQUEST && rider != null) {
      if (rider.granted()) rider.locate();
      else toast(R.string.location_permission);
    }
  }

  protected void onStart() {
    super.onStart();
    view.onStart();
    if (rider != null) rider.start();
  }

  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused && updates.offered != null && !updates.visible && !updates.busy) updates.prompt();
  }

  protected void onResume() {
    super.onResume();
    view.onResume();
    if (data != null) data.check(false);
    updates.resume();
  }

  protected void onPause() {
    view.onPause();
    super.onPause();
  }

  protected void onStop() {
    if (rider != null) rider.stop();
    view.onStop();
    super.onStop();
  }

  protected void onDestroy() {
    epoch++;
    request++;
    if (data != null) data.close();
    updates.close();
    ++frame;
    drawing.shutdownNow();
    worker.shutdownNow();
    view.onDestroy();
    super.onDestroy();
  }

  public void onLowMemory() {
    super.onLowMemory();
    view.onLowMemory();
  }
}
