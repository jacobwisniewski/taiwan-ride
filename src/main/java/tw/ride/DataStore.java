package tw.ride;

import android.content.SharedPreferences;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class DataStore {
  interface Listener {
    void onProgress(String message, long done, long total);

    void onReady();

    void onUpdated(boolean routingChanged, boolean schemaChanged);

    void onUpToDate();

    void onError(String message, boolean initial);
  }

  static final String REPO = "jacobwisniewski/taiwan-ride";
  static final String BASE = "https://github.com/" + REPO + "/releases/download/data-v2/";
  static final String[] KEYS = {
    "routing",
    "heights",
    "grades",
    "overview",
    "places",
    "waypoints",
    "notes",
    "photos",
    "categories"
  };
  static final String[] NAMES = {
    "routing.pack",
    "heights.bin",
    "grades.bin",
    "overview.json",
    "places.jsonl",
    "waypoints.jsonl",
    "place-notes.json",
    "place-photos.json",
    "place-categories.json"
  };
  static final String[] PATCHED = {"places", "waypoints", "notes", "photos"};

  final Main a;
  final File dir;
  final ExecutorService io = Executors.newSingleThreadExecutor();
  Listener listener;
  boolean ready, closed, busy;
  volatile boolean updating;
  long version;
  JSONObject files = new JSONObject();
  final Object lock = new Object();

  DataStore(Main main) {
    a = main;
    dir = new File(main.getFilesDir(), "data");
    dir.mkdirs();
  }

  void start(Listener value) {
    listener = value;
    io.execute(this::init);
  }

  void retry() {
    if (closed) return;
    io.execute(this::init);
  }

  boolean updating() {
    return updating;
  }

  void close() {
    closed = true;
    io.shutdownNow();
  }

  InputStream open(String name) throws IOException {
    return new FileInputStream(new File(dir, name));
  }

  String read(String name) throws IOException {
    try (InputStream in = open(name)) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[65536];
      for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
      return new String(out.toByteArray(), "UTF-8");
    }
  }

  void check(boolean manual) {
    if (closed || !ready) return;
    SharedPreferences prefs = a.getPreferences(0);
    long now = System.currentTimeMillis();
    if (!manual && now - prefs.getLong("lastDataCheck", 0) < 3600000L) return;
    synchronized (lock) {
      if (busy) return;
      busy = true;
    }
    io.execute(
        () -> {
          try {
            checkUpdate(manual);
          } finally {
            synchronized (lock) {
              busy = false;
            }
          }
        });
  }

  void init() {
    if (closed) return;
    try {
      JSONObject state = readState();
      if (state != null && valid(state)) {
        version = state.getLong("version");
        files = state.getJSONObject("files");
        ready = true;
        post(
            () -> {
              if (listener != null) listener.onReady();
              check(false);
            });
        return;
      }
    } catch (Exception e) {
      android.util.Log.w("DataStore", "state", e);
    }
    bootstrap();
  }

  void bootstrap() {
    try {
      post(() -> progress(a.getString(R.string.data_checking), 0, 0));
      JSONObject manifest = fetchManifest();
      long total = 0;
      for (String key : KEYS) total += info(manifest, key).getLong("size");
      long totalBytes = total;
      long[] done = {0};
      post(() -> progress(a.getString(R.string.data_downloading), 0, totalBytes));
      JSONObject next = new JSONObject();
      for (String key : KEYS) {
        JSONObject item = info(manifest, key);
        File target = new File(dir, NAMES[Arrays.asList(KEYS).indexOf(key)]);
        download(item, target, done, total, a.getString(R.string.data_downloading));
        next.put(key, stateEntry(manifest, key, item.getString("sha256"), item.getLong("size")));
      }
      JSONObject state = new JSONObject().put("version", manifest.getLong("version")).put("files", next);
      writeState(state);
      version = manifest.getLong("version");
      files = next;
      ready = true;
      a.getPreferences(0).edit().putLong("lastDataCheck", System.currentTimeMillis()).apply();
      post(
          () -> {
            if (listener != null) listener.onReady();
          });
    } catch (Exception e) {
      android.util.Log.w("DataStore", "bootstrap", e);
      post(
          () -> {
            if (listener != null) listener.onError(a.getString(R.string.data_error), true);
          });
    }
  }

  void checkUpdate(boolean manual) {
    boolean announced = false;
    try {
      JSONObject manifest = fetchManifest();
      a.getPreferences(0).edit().putLong("lastDataCheck", System.currentTimeMillis()).apply();
      long remote = manifest.getLong("version");
      if (remote <= version) {
        if (manual)
          post(
              () -> {
                if (listener != null) listener.onUpToDate();
              });
        return;
      }
      announced = true;
      updating = true;
      boolean routingChanged = false;
      for (int i = 0; i < 4; i++) {
        String key = KEYS[i];
        if (!sameRemote(files.optJSONObject(key), info(manifest, key))) routingChanged = true;
      }
      boolean schemaChanged =
          !sameRemote(files.optJSONObject("categories"), info(manifest, "categories"));
      boolean patched = false;
      try {
        JSONObject patch = manifest.optJSONObject("patch");
        if (patch != null
            && !routingChanged
            && patch.optInt("from", -1) == version
            && unchanged(manifest)) {
          applyPatch(manifest, patch);
          patched = true;
        }
      } catch (Exception e) {
        android.util.Log.w("DataStore", "patch", e);
      }
      if (!patched) applyFull(manifest);
      version = remote;
      JSONObject state = new JSONObject().put("version", remote).put("files", files);
      writeState(state);
      boolean reload = routingChanged;
      boolean schema = schemaChanged;
      post(
          () -> {
            if (listener != null) listener.onUpdated(reload, schema);
          });
    } catch (Exception e) {
      android.util.Log.w("DataStore", "update", e);
      if (manual || announced) post(() -> { if (listener != null) listener.onError(a.getString(R.string.data_update_error), false); });
    } finally {
      updating = false;
    }
  }

  boolean unchanged(JSONObject manifest) throws Exception {
    for (int i = 0; i < KEYS.length; i++) {
      String key = KEYS[i];
      JSONObject local = files.optJSONObject(key);
      JSONObject remote = info(manifest, key);
      if (!sameRemote(local, remote)) return false;
      File file = new File(dir, NAMES[i]);
      if (!file.isFile() || file.length() != local.getLong("size")) return false;
    }
    return true;
  }

  void applyPatch(JSONObject manifest, JSONObject patch) throws Exception {
    long size = patch.getLong("size");
    String update = a.getString(R.string.data_updating);
    post(() -> progress(update, 0, size));
    File patchFile = new File(dir, "patch.tmp");
    long[] done = {0};
    downloadRaw(BASE + validAsset(patch.getString("asset")), patchFile, size, patch.getString("sha256"), done, size, update);
    String places = read("places.jsonl");
    String waypoints = read("waypoints.jsonl");
    String notes = read("place-notes.json");
    String photos = read("place-photos.json");
    verifyLocal("places", "places.jsonl", places);
    verifyLocal("waypoints", "waypoints.jsonl", waypoints);
    verifyLocal("notes", "place-notes.json", notes);
    verifyLocal("photos", "place-photos.json", photos);
    post(() -> progress(a.getString(R.string.data_applying), 0, 0));
    DataPatch.Result result;
    try {
      String text = new String(java.nio.file.Files.readAllBytes(patchFile.toPath()), "UTF-8");
      result = DataPatch.apply(text, places, waypoints, notes, photos);
    } finally {
      patchFile.delete();
    }
    String[] values = {result.places, result.waypoints, result.notes, result.photos};
    JSONObject next = new JSONObject();
    for (String key : KEYS) next.put(key, stateEntry(manifest, key, null, 0));
    File[] staged = new File[4];
    try {
      for (int i = 0; i < 4; i++) {
        String key = PATCHED[i];
        String name = NAMES[Arrays.asList(KEYS).indexOf(key)];
        File temp = new File(dir, name + ".tmp");
        byte[] bytes = values[i].getBytes("UTF-8");
        try (FileOutputStream out = new FileOutputStream(temp)) {
          out.write(bytes);
          out.getFD().sync();
        }
        staged[i] = temp;
        next.put(key, stateEntry(manifest, key, sha(bytes), bytes.length));
      }
    } catch (Exception e) {
      for (File f : staged) if (f != null) f.delete();
      throw e;
    }
    for (int i = 0; i < 4; i++) {
      File target = new File(dir, NAMES[Arrays.asList(KEYS).indexOf(PATCHED[i])]);
      move(staged[i], target);
    }
    files = next;
  }

  void verifyLocal(String key, String name, String content) throws Exception {
    JSONObject info = files.getJSONObject(key);
    byte[] bytes = content.getBytes("UTF-8");
    if (!info.getString("sha256").equals(sha(bytes))) throw new IOException("Local data changed");
  }

  void applyFull(JSONObject manifest) throws Exception {
    long total = 0;
    boolean[] needed = new boolean[KEYS.length];
    for (int i = 0; i < KEYS.length; i++) {
      JSONObject item = info(manifest, KEYS[i]);
      JSONObject local = files.optJSONObject(KEYS[i]);
      File file = new File(dir, NAMES[i]);
      needed[i] = !sameRemote(local, item) || !file.isFile() || file.length() != local.optLong("size", -1);
      if (needed[i]) total += item.getLong("size");
    }
    long finalTotal = total;
    post(() -> progress(a.getString(R.string.data_updating), 0, finalTotal));
    long[] done = {0};
    JSONObject next = new JSONObject();
    for (int i = 0; i < KEYS.length; i++) {
      JSONObject item = info(manifest, KEYS[i]);
      if (needed[i]) {
        download(item, new File(dir, NAMES[i]), done, finalTotal, a.getString(R.string.data_updating));
        next.put(KEYS[i], stateEntry(manifest, KEYS[i], item.getString("sha256"), item.getLong("size")));
      } else {
        JSONObject local = files.getJSONObject(KEYS[i]);
        next.put(
            KEYS[i],
            new JSONObject()
                .put("size", local.getLong("size"))
                .put("sha256", local.getString("sha256"))
                .put("remote", item.getString("sha256")));
      }
    }
    files = next;
  }

  void download(JSONObject item, File target, long[] done, long total, String message) throws Exception {
    File temp = new File(dir, target.getName() + ".part");
    downloadRaw(BASE + validAsset(item.getString("asset")), temp, item.getLong("size"), item.getString("sha256"), done, total, message);
    move(temp, target);
  }

  void downloadRaw(String url, File dest, long size, String expected, long[] done, long total, String message)
      throws Exception {
    URLConnection c = new URL(url).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(30000);
    c.setRequestProperty("User-Agent", "TaiwanRide-Data");
    if (c instanceof HttpURLConnection && ((HttpURLConnection) c).getResponseCode() != 200)
      throw new IOException("HTTP " + ((HttpURLConnection) c).getResponseCode());
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    long last = 0;
    long[] base = {done[0]};
    try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
      byte[] buf = new byte[65536];
      int n;
      while ((n = in.read(buf)) != -1) {
        out.write(buf, 0, n);
        md.update(buf, 0, n);
        done[0] += n;
        long now = System.currentTimeMillis();
        if (now - last > 80) {
          last = now;
          long progress = done[0];
          post(() -> progress(message, progress, total));
        }
      }
      out.getFD().sync();
    } catch (Exception e) {
      dest.delete();
      throw e;
    }
    StringBuilder hex = new StringBuilder();
    for (byte b : md.digest()) hex.append(String.format("%02x", b & 255));
    if (done[0] - base[0] != size || !hex.toString().equals(expected)) {
      dest.delete();
      throw new IOException("Checksum mismatch");
    }
    post(() -> progress(message, done[0], total));
  }

  static String validAsset(String name) throws IOException {
    if (name == null || !name.matches("[A-Za-z0-9._-]+")) throw new IOException("Bad asset");
    return name;
  }

  JSONObject fetchManifest() throws Exception {
    URLConnection c = new URL(BASE + "manifest.json").openConnection();
    c.setConnectTimeout(12000);
    c.setReadTimeout(12000);
    c.setRequestProperty("User-Agent", "TaiwanRide-Data");
    if (c instanceof HttpURLConnection && ((HttpURLConnection) c).getResponseCode() != 200)
      throw new IOException("HTTP " + ((HttpURLConnection) c).getResponseCode());
    JSONObject manifest;
    try (InputStream in = c.getInputStream()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int count = 0;
      for (int n; (n = in.read(buffer)) != -1; ) {
        count += n;
        if (count > 65536) throw new IOException("Manifest too large");
        out.write(buffer, 0, n);
      }
      manifest = new JSONObject(new String(out.toByteArray(), "UTF-8"));
    }
    if (manifest.getLong("version") < 1) throw new IOException("Bad version");
    for (String key : KEYS) info(manifest, key);
    JSONObject patch = manifest.optJSONObject("patch");
    if (patch != null) {
      if (patch.getLong("size") <= 0
          || !patch.getString("sha256").matches("[0-9a-f]{64}")
          || patch.getInt("from") < 1
          || patch.getInt("to") <= patch.getInt("from")) throw new IOException("Bad patch");
      validAsset(patch.getString("asset"));
    }
    return manifest;
  }

  static JSONObject info(JSONObject manifest, String key) throws Exception {
    JSONObject item = manifest.getJSONObject("files").getJSONObject(key);
    if (item.getLong("size") <= 0
        || !item.getString("sha256").matches("[0-9a-f]{64}")
        || item.getString("asset").length() == 0) throw new IOException("Bad manifest file");
    validAsset(item.getString("asset"));
    return item;
  }

  static JSONObject stateEntry(JSONObject manifest, String key, String localSha, long localSize)
      throws Exception {
    JSONObject item = info(manifest, key);
    return new JSONObject()
        .put("size", localSha == null ? item.getLong("size") : localSize)
        .put("sha256", localSha == null ? item.getString("sha256") : localSha)
        .put("remote", item.getString("sha256"));
  }

  static boolean sameRemote(JSONObject local, JSONObject remote) {
    return local != null
        && remote != null
        && local.optString("remote", local.optString("sha256", "")).equals(remote.optString("sha256", "!"));
  }

  boolean valid(JSONObject state) throws Exception {
    if (state.optLong("version", 0) < 1) return false;
    JSONObject map = state.optJSONObject("files");
    if (map == null) return false;
    for (int i = 0; i < KEYS.length; i++) {
      JSONObject item = map.optJSONObject(KEYS[i]);
      File file = new File(dir, NAMES[i]);
      if (item == null
          || !item.has("remote")
          || !file.isFile()
          || file.length() != item.optLong("size", -1)) return false;
    }
    return true;
  }

  JSONObject readState() throws Exception {
    File file = new File(dir, "state.json");
    if (!file.isFile()) return null;
    return new JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8"));
  }

  void writeState(JSONObject state) throws Exception {
    dir.mkdirs();
    File temp = new File(dir, "state.json.tmp");
    try (FileOutputStream out = new FileOutputStream(temp)) {
      out.write(state.toString().getBytes("UTF-8"));
      out.getFD().sync();
    }
    move(temp, new File(dir, "state.json"));
  }

  static void move(File from, File to) throws IOException {
    try {
      java.nio.file.Files.move(
          from.toPath(),
          to.toPath(),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING,
          java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
  }

  static String sha(byte[] bytes) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    StringBuilder hex = new StringBuilder();
    for (byte b : md.digest(bytes)) hex.append(String.format("%02x", b & 255));
    return hex.toString();
  }

  void progress(String message, long done, long total) {
    if (closed || listener == null) return;
    try {
      listener.onProgress(message, done, total);
    } catch (RuntimeException ignored) {
    }
  }

  void post(Runnable action) {
    if (closed) return;
    a.runOnUiThread(
        () -> {
          if (!closed && !a.isDestroyed()) action.run();
        });
  }
}
