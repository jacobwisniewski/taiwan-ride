package tw.ride;

import static org.maplibre.android.style.layers.PropertyFactory.*;

import android.app.*;
import android.graphics.drawable.GradientDrawable;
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
  Bundle restore;

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt("profile", mode);
    out.putBoolean("remote", online);
    out.putBoolean("roads", roads);
    out.putBoolean("stations", bikes);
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
  final double[][] centers = {
    {25.047, 121.517},
    {24.14, 120.68},
    {22.995, 120.21},
    {22.63, 120.3},
    {23.98, 121.61},
    {22.755, 121.15},
    {24.804, 120.97},
    {24.754, 121.75},
    {23.48, 120.45},
    {21.945, 120.797},
    {23.566, 119.566},
    {24.432, 118.318},
    {26.16, 119.95},
    {22.675331, 121.470283},
    {22.075567, 121.507007},
    {22.345494, 120.372820},
    {23.65, 120.98}
  };
  int mode, epoch, request;
  boolean roads = true, base = true, bikes, mark, online;
  final List<Point> pins = new ArrayList<>(), hazards = new ArrayList<>();
  final List<Feature> stations = new ArrayList<>();
  Network.Ride ride;
  TextView cityButton;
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
    cityButton =
        button(
            "",
            v ->
                new AlertDialog.Builder(this)
                    .setItems(
                        array(R.array.cities),
                        (d, i) -> {
                          d.dismiss();
                          jump(i);
                        })
                    .show());
    floating(root, cityButton, Gravity.TOP | Gravity.START, -2, dp(48));
    TextView menu = button("⋮", this::options);
    menu.setTextSize(25);
    menu.setContentDescription(getString(R.string.layers));
    floating(root, menu, Gravity.TOP | Gravity.END, dp(48), dp(48));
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
    cityButton.setEnabled(false);
    menu.setEnabled(false);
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
                  cityButton.setEnabled(true);
                  menu.setEnabled(true);
                  map.addOnMapClickListener(
                      p -> {
                        tap(Point.fromLngLat(p.getLongitude(), p.getLatitude()));
                        return true;
                      });
                  map.addOnCameraIdleListener(this::drawRoads);
                  load();
                });
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  String mapStyle() throws IOException {
    String json = asset("style.json");
    android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
    if (cm.getActiveNetwork() == null) {
      try {
        JSONObject obj = new JSONObject(json);
        obj.getJSONObject("sources").remove("tiles");
        obj.remove("glyphs");
        JSONArray layers = obj.getJSONArray("layers");
        for (int i = layers.length() - 1; i >= 0; i--)
          if (layers.getJSONObject(i).getString("id").startsWith("base-")) layers.remove(i);
        base = false;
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

  void jump(int i) {
    map.moveCamera(
        CameraUpdateFactory.newLatLngZoom(
            new LatLng(centers[i][0], centers[i][1]), i == centers.length - 1 ? 6.6 : 14));
  }

  void load() {
    int id = ++epoch;
    cityButton.setText("  " + getString(R.string.taiwan) + "   ▾  ");
    reset();
    jump(centers.length - 1);
    worker.execute(
        () -> {
          try {
            Network n =
                new Network(
                    getAssets().open("taiwan.pack"), new File(getCacheDir(), "taiwan-261227.bin"));
            String overview = asset("overview.json");
            List<Feature> list = new ArrayList<>();
            {
              String raw = asset("stations.js");
              JSONArray a =
                  new JSONArray(raw.substring(raw.indexOf('['), raw.lastIndexOf(']') + 1));
              for (int j = 0; j < a.length(); j++) {
                JSONArray c = a.getJSONArray(j);
                Feature f = Feature.fromGeometry(Point.fromLngLat(c.getDouble(1), c.getDouble(0)));
                f.addStringProperty("name", c.getString(2));
                list.add(f);
              }
            }
            runOnUiThread(
                () -> {
                  if (id != epoch) return;
                  net = n;
                  stations.clear();
                  stations.addAll(list);
                  ((GeoJsonSource) style.getSource("overview")).setGeoJson(overview);
                  drawRoads();
                  if (restore != null) {
                    mode = restore.getInt("profile");
                    online = restore.getBoolean("remote");
                    roads = restore.getBoolean("roads", true);
                    bikes = restore.getBoolean("stations");
                    ArrayList<String> saved = restore.getStringArrayList("pins");
                    if (saved != null) for (String str : saved) pins.add(Point.fromJson(str));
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
    if (bikes)
      for (Feature f : stations)
        if (close(p, (Point) f.geometry())) {
          Toast.makeText(this, f.getStringProperty("name"), Toast.LENGTH_SHORT).show();
          return;
        }
    if (!online) {
      int id = net.snap(p);
      if (id < 0) {
        toast(R.string.outside);
        return;
      }
      p = net.point(id);
    }
    if (pins.size() == 2) reset();
    if (pins.contains(p)) return;
    pins.add(p);
    calculate();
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

  void calculate() {
    int id = ++request;
    ride = null;
    render();
    if (pins.size() != 2) return;
    Point a = pins.get(0), b = pins.get(1);
    Network n = net;
    int profile = mode;
    boolean remote = online;
    worker.execute(
        () -> {
          Network.Ride result = null;
          try {
            result = remote ? directions(a, b) : n.solve(n.snap(a), n.snap(b), profile);
          } catch (Exception e) {
            android.util.Log.w("Ride", "route", e);
          }
          Network.Ride r = result;
          runOnUiThread(
              () -> {
                if (id != request) return;
                if (r == null) {
                  pins.remove(1);
                  toast(R.string.failed);
                }
                ride = r;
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

  Network.Ride directions(Point a, Point b) throws Exception {
    URLConnection c =
        new URL(
                "https://routing.openstreetmap.de/routed-bike/route/v1/driving/"
                    + a.longitude()
                    + ","
                    + a.latitude()
                    + ";"
                    + b.longitude()
                    + ","
                    + b.latitude()
                    + "?overview=full&geometries=geojson&steps=true")
            .openConnection();
    c.setConnectTimeout(10000);
    c.setReadTimeout(12000);
    JSONObject route =
        new JSONObject(read(c.getInputStream())).getJSONArray("routes").getJSONObject(0);
    Network.Ride r = new Network.Ride();
    r.lines.add(
        Network.line(
            LineString.fromJson(route.getJSONObject("geometry").toString()).coordinates(), 0));
    r.distance = route.getDouble("distance");
    r.minutes = route.getDouble("duration") / 60;
    JSONArray steps = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
    String[] names = array(R.array.directions);
    for (int i = 0; i < steps.length(); i++) {
      JSONObject s = steps.getJSONObject(i), m = s.getJSONObject("maneuver");
      String turn = m.optString("modifier");
      int k =
          m.optString("type").equals("arrive")
              ? 4
              : turn.contains("left")
                  ? 1
                  : turn.contains("right")
                      ? 2
                      : turn.equals("straight") ? 3 : turn.equals("uturn") ? 5 : 0;
      r.steps +=
          getString(
                  R.string.step, names[k], s.optString("name"), Math.round(s.getDouble("distance")))
              + "\n\n";
    }
    return r;
  }

  void options(View v) {
    PopupMenu menu = new PopupMenu(this, v);
    for (int id :
        new int[] {
          R.string.roads,
          R.string.base,
          R.string.bikes,
          R.string.hazard,
          R.string.online,
          R.string.about,
          R.string.updates
        }) {
      MenuItem item = menu.getMenu().add(0, id, 0, id);
      if (id != R.string.updates && id != R.string.about && id != R.string.hazard)
        item.setCheckable(true)
            .setChecked(
                id == R.string.roads
                    ? roads
                    : id == R.string.base ? base : id == R.string.bikes ? bikes : online);
    }
    menu.setOnMenuItemClickListener(
        item -> {
          int id = item.getItemId();
          if (id == R.string.roads) roads = !roads;
          if (id == R.string.base) {
            if (style.getSource("tiles") == null) {
              recreate();
              return true;
            }
            base = !base;
          }
          if (id == R.string.bikes) {
            if (!bikes) jump(0);
            bikes = !bikes;
          }
          if (id == R.string.hazard) mark = !mark;
          if (id == R.string.online) {
            online = !online;
            reset();
          }
          if (id == R.string.updates) {
            updates.check(true);
            return true;
          }
          if (id == R.string.about)
            new AlertDialog.Builder(this)
                .setTitle(R.string.about)
                .setMessage(R.string.help)
                .setPositiveButton(android.R.string.ok, null)
                .show();
          render();
          return true;
        });
    menu.show();
  }

  String summary(Network.Ride r) {
    int minutes = (int) Math.ceil(r.minutes);
    return minutes < 60
        ? getString(R.string.summary, r.distance / 1000, minutes)
        : getString(R.string.long_summary, r.distance / 1000, minutes / 60, minutes % 60);
  }

  void render() {
    List<Feature> dots = new ArrayList<>(), flags = new ArrayList<>();
    for (Point p : pins) {
      Feature f = Feature.fromGeometry(p);
      f.addNumberProperty("index", dots.size());
      dots.add(f);
    }
    for (Point h : hazards) flags.add(Feature.fromGeometry(h));
    source("dots", dots);
    source("hazards", flags);
    source("bikes", bikes ? stations : Collections.emptyList());
    source("route", ride == null ? Collections.emptyList() : ride.lines);
    for (Layer layer : style.getLayers())
      if (layer.getId().startsWith("base-"))
        layer.setProperties(visibility(base ? "visible" : "none"));
    style.getLayer("arteries").setProperties(visibility(roads ? "visible" : "none"));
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
                pins.size() == 2
                    ? R.string.routing
                    : net == null
                        ? R.string.loading
                        : pins.isEmpty() ? R.string.start : R.string.finish);
    TextView label = text(mark ? getString(R.string.mark) : heading, 17, ink);
    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    label.setPadding(dp(6), 0, 0, 0);
    flex(title, label, 48);
    if (mark || !pins.isEmpty()) {
      if (pins.size() == 2 && !mark)
        action(
            title,
            "↶",
            R.string.undo,
            v -> {
              pins.remove(1);
              calculate();
            });
      if (pins.size() == 2 && !mark)
        action(
            title,
            "⇄",
            R.string.reverse,
            v -> {
              Collections.reverse(pins);
              calculate();
            });
      action(
          title,
          "×",
          R.string.clear,
          v -> {
            if (mark) {
              mark = false;
              render();
            } else reset();
          });
    } else if (!online) {
      TextView key = text("ⓘ", 20, accent);
      key.setContentDescription(getString(R.string.about));
      key.setOnClickListener(v -> details());
      title.addView(key, dp(44), dp(44));
    }
    if (!online) {
      LinearLayout tabs = row();
      tabs.setBackground(bg(0xffedf1f2, 18));
      sheet.addView(tabs, -1, dp(42));
      for (int i = 0; i < 3; i++) {
        int k = i;
        TextView t =
            button(
                array(R.array.profiles)[i],
                v -> {
                  mode = k;
                  calculate();
                });
        t.setPadding(0, 0, 0, 0);
        t.setTextSize(14);
        t.setSelected(i == mode);
        t.setBackground(bg(i == mode ? accent : 0, 18));
        t.setTextColor(i == mode ? -1 : ink);
        flex(tabs, t, 42);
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
        TextView detail =
            button(
                getString(R.string.exposure, Math.round(ride.totals[4])) + "   ›", v -> details());
        sheet.addView(detail, -1, dp(42));
      }
    } else
      sheet.addView(
          button(
              getString(R.string.online) + "   ›",
              v -> {
                if (ride != null) details();
                else options(v);
              }),
          -1,
          dp(44));
  }

  void action(LinearLayout l, String symbol, int id, View.OnClickListener f) {
    TextView t = button(symbol, f);
    t.setContentDescription(getString(id));
    t.setTextSize(22);
    l.addView(t, dp(48), dp(48));
  }

  void details() {
    String msg = "";
    if (ride != null && !online)
      for (int i = 1; i <= 4; i++)
        msg +=
            getString(
                    R.string.breakdown,
                    array(R.array.levels)[i - 1],
                    Math.round(ride.totals[i]),
                    100 * ride.totals[i] / ride.distance)
                + "\n";
    new AlertDialog.Builder(this)
        .setTitle(online ? R.string.online : R.string.about)
        .setMessage(online ? ride.steps : msg + "\n" + getString(R.string.help))
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  public void onBackPressed() {
    if (mark) {
      mark = false;
      render();
    } else if (!pins.isEmpty()) {
      pins.remove(pins.size() - 1);
      calculate();
    } else super.onBackPressed();
  }

  protected void onStart() {
    super.onStart();
    view.onStart();
  }

  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused && updates.offered != null && !updates.visible && !updates.busy) updates.prompt();
  }

  protected void onResume() {
    super.onResume();
    view.onResume();
    updates.resume();
  }

  protected void onPause() {
    view.onPause();
    super.onPause();
  }

  protected void onStop() {
    view.onStop();
    super.onStop();
  }

  protected void onDestroy() {
    epoch++;
    request++;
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
