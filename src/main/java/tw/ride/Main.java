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
  int mode, epoch;
  volatile int request;
  boolean roads = true, base = true, bikes, mark, online;
  final List<Point> pins = new ArrayList<>(), hazards = new ArrayList<>();
  final List<Feature> stations = new ArrayList<>();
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

  void load() {
    int id = ++epoch;
    reset();
    map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(23.65, 120.98), 6.6));
    worker.execute(
        () -> {
          try {
            Network n =
                new Network(
                    getAssets().open("taiwan.pack"),
                    new File(getCacheDir(), "taiwan-turns-261227.bin"));
            new File(getCacheDir(), "taiwan-261227.bin").delete();
            n.terrain = new Terrain(getAssets().open("heights.bin"), n.count);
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

  Network.Ride[] choices = new Network.Ride[3];
  Point start, end;

  void calculate() {
    int id = ++request;
    ride = null;
    render();
    if (pins.size() != 2) return;
    Point a = pins.get(0), b = pins.get(1);
    if (!a.equals(start) || !b.equals(end)) {
      choices = new Network.Ride[3];
      start = a;
      end = b;
    }
    Network n = net;
    int profile = mode;
    boolean remote = online;
    Network.Ride saved = choices[profile];
    worker.execute(
        () -> {
          if (id != request) return;
          Network.Ride result = null;
          try {
            result =
                remote
                    ? directions(a, b)
                    : saved != null
                        ? saved
                        : n.solve(n.snap(a), n.snap(b), profile, () -> id != request);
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
                if (!remote) choices[profile] = r;
                ride = r;
                if (!remote && r != null) alternatives(id);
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
          getString(R.string.step, names[k], s.optString("name"), distance(s.getDouble("distance")))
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
            if (!bikes)
              map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(25.047, 121.517), 14));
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

  String distance(double m) {
    return Terrain.distance(
        getResources().getConfiguration().getLocales().get(0),
        m,
        getString(R.string.metres),
        getString(R.string.km));
  }

  String time(int m) {
    return m < 60 ? getString(R.string.minutes, m) : getString(R.string.hours, m / 60, m % 60);
  }

  String sign(double value) {
    return value > 0 ? "+" : value < 0 ? "−" : "";
  }

  void compare() {
    Network.Ride selected = ride;
    LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    int pad = dp(20);
    rows.setPadding(pad, dp(10), pad, 0);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(R.string.compareTitle)
            .setNegativeButton(android.R.string.cancel, null)
            .create();
    TextView[] labels = new TextView[3];
    for (int i = 0; i < 3; i++) {
      int k = i;
      TextView name =
          text(array(R.array.profiles)[i] + (i == mode ? "  ✓" : ""), 15, i == mode ? accent : ink);
      name.setGravity(Gravity.START);
      name.setPadding(0, dp(10), 0, 0);
      rows.addView(name);
      TextView t = labels[i] = text(getString(R.string.routing), 14, ink);
      t.setGravity(Gravity.START);
      t.setPadding(0, dp(3), 0, dp(8));
      rows.addView(t);
      View.OnClickListener pick =
          v -> {
            if (choices[k] != null) {
              dialog.dismiss();
              mode = k;
              calculate();
            }
          };
      t.setOnClickListener(pick);
      name.setOnClickListener(pick);
    }
    TextView note = text(getString(R.string.estimates), 12, 0xff52616c);
    note.setGravity(Gravity.START);
    rows.addView(note);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(rows);
    dialog.setView(scroll);
    dialog.show();
    comparison = labels;
    dialog.setOnDismissListener(
        d -> {
          if (comparison == labels) comparison = null;
        });
    for (int i = 0; i < 3; i++)
      if (choices[i] != null || finished[i]) showChoice(labels[i], choices[i], selected);
  }

  TextView[] comparison;
  final TextView[] profileButtons = new TextView[3];
  final boolean[] finished = new boolean[3];

  void alternatives(int token) {
    Network graph = net;
    Point a = start, b = end;
    for (int i = 0; i < 3; i++) {
      int k = i;
      finished[k] = choices[k] != null;
      if (finished[k]) continue;
      worker.execute(
          () -> {
            if (token != request) return;
            Network.Ride result =
                graph.solve(graph.snap(a), graph.snap(b), k, () -> token != request);
            runOnUiThread(
                () -> {
                  if (token != request) return;
                  choices[k] = result;
                  finished[k] = true;
                  updateButton(k);
                  if (comparison != null) showChoice(comparison[k], result, ride);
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

  void showChoice(TextView t, Network.Ride r, Network.Ride selected) {
    if (r == null) {
      t.setText(R.string.failed);
      return;
    }
    String value = summary(r) + "  ·  ↑ " + distance(r.ascent);
    if (r != selected) {
      double d = r.distance - selected.distance;
      int minutes = (int) Math.ceil(r.minutes) - (int) Math.ceil(selected.minutes),
          climb = r.ascent - selected.ascent;
      value +=
          "\n"
              + sign(Math.round(d))
              + distance(Math.abs(d))
              + "  ·  "
              + sign(minutes)
              + time(Math.abs(minutes))
              + "  ·  ↑ "
              + sign(climb)
              + distance(Math.abs(climb));
    }
    android.text.SpannableString display = new android.text.SpannableString(value);
    int split = value.indexOf('\n');
    if (split >= 0) {
      display.setSpan(
          new android.text.style.ForegroundColorSpan(0xff546775), split + 1, value.length(), 0);
      display.setSpan(new android.text.style.RelativeSizeSpan(.92f), split + 1, value.length(), 0);
    }
    t.setText(display);
  }

  String summary(Network.Ride r) {
    int minutes = (int) Math.ceil(r.minutes);
    return minutes < 60
        ? getString(R.string.summary, distance(r.distance), minutes)
        : getString(R.string.long_summary, distance(r.distance), minutes / 60, minutes % 60);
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
      int height = ride == null ? 42 : 92;
      sheet.addView(tabs, -1, dp(height));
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
        TextView detail =
            button(getString(R.string.exposure, distance(ride.totals[4])) + "   ›", v -> details());
        LinearLayout actions = row();
        detail.setTextSize(13);
        detail.setPadding(0, 0, 0, 0);
        actions.addView(detail, new LinearLayout.LayoutParams(0, dp(46), 1));
        TextView compare = button(getString(R.string.compare), v -> compare());
        compare.setTextColor(accent);
        actions.addView(compare, -2, dp(46));
        sheet.addView(actions);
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
    String msg =
        ride != null && !online
            ? getString(
                    R.string.manoeuvres,
                    ride.turns,
                    ride.difficult,
                    ride.crossings,
                    distance(ride.longest))
                + "\n\n"
            : "";
    if (ride != null && !online)
      for (int i = 1; i <= 4; i++)
        msg +=
            getString(
                    R.string.breakdown,
                    array(R.array.levels)[i - 1],
                    distance(ride.totals[i]),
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
