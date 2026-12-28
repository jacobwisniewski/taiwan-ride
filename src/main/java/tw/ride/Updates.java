package tw.ride;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import org.json.JSONObject;

final class Updates {
  final Main a;
  final ExecutorService io = Executors.newSingleThreadExecutor();
  int serial;
  boolean busy, waiting, visible;
  File ready;
  Release offered;
  AlertDialog progress;

  Updates(Main a) {
    this.a = a;
  }

  void close() {
    io.shutdownNow();
    if (progress != null) progress.dismiss();
  }

  boolean alive() {
    return !a.isDestroyed() && !a.isFinishing();
  }

  InputStream open(String url) throws IOException {
    URLConnection c = new URL(url).openConnection();
    c.setConnectTimeout(12000);
    c.setReadTimeout(30000);
    c.setRequestProperty("User-Agent", "TaiwanRide-Android");
    return c.getInputStream();
  }

  void resume() {
    if (waiting) {
      waiting = false;
      if (a.getPackageManager().canRequestPackageInstalls()) install();
      else a.toast(R.string.install_error);
      return;
    }
    if (offered != null && !visible && !busy) {
      prompt();
      return;
    }
    check(false);
  }

  void check(boolean manual) {
    if (busy) {
      if (manual) a.toast(R.string.checking);
      return;
    }
    SharedPreferences prefs = a.getPreferences(0);
    long now = System.currentTimeMillis();
    long age = now - prefs.getLong("lastUpdateCheck", 0);
    if (!manual
        && (age >= 0 && age < 21600000L
            || (a.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)) return;
    busy = true;
    if (manual) a.toast(R.string.checking);
    io.execute(
        () -> {
          try {
            Release r =
                new Release(
                    new JSONObject(
                        a.read(
                            open(
                                "https://api.github.com/repos/"
                                    + Release.REPO
                                    + "/releases/latest"))));
            String current =
                a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
            boolean newer = r.newer(current);
            a.runOnUiThread(
                () -> {
                  busy = false;
                  if (!alive()) return;
                  prefs.edit().putLong("lastUpdateCheck", now).apply();
                  if (newer) {
                    offered = r;
                    if (!a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus()) prompt();
                  } else if (manual)
                    Toast.makeText(a, a.getString(R.string.current, current), Toast.LENGTH_SHORT)
                        .show();
                });
          } catch (Exception e) {
            a.runOnUiThread(
                () -> {
                  busy = false;
                  if (alive() && manual) a.toast(R.string.update_error);
                });
          }
        });
  }

  void prompt() {
    Release r = offered;
    offered = null;
    visible = true;
    new AlertDialog.Builder(a)
        .setTitle(a.getString(R.string.available, r.version))
        .setNegativeButton(R.string.later, null)
        .setPositiveButton(
            a.getString(R.string.download, Math.round(r.size / 1e6)), (d, i) -> download(r))
        .setOnDismissListener(d -> visible = false)
        .show();
  }

  void download(Release r) {
    int token = ++serial;
    busy = true;
    ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
    progress =
        new AlertDialog.Builder(a)
            .setTitle(R.string.downloading)
            .setView(bar)
            .setCancelable(false)
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    Future<?> task =
        io.submit(
            () -> {
              File dir = new File(a.getCacheDir(), "updates");
              dir.mkdirs();
              File f = new File(dir, "TaiwanRide.apk");
              try {
                try (InputStream in = open(r.url);
                    FileOutputStream out = new FileOutputStream(f)) {
                  r.copy(in, out, p -> bar.post(() -> bar.setProgress(p)));
                }
                PackageManager pm = a.getPackageManager();
                PackageInfo
                    apk =
                        pm.getPackageArchiveInfo(
                            f.getAbsolutePath(), PackageManager.GET_SIGNATURES),
                    installed =
                        pm.getPackageInfo(a.getPackageName(), PackageManager.GET_SIGNATURES);
                if (apk == null
                    || !installed.packageName.equals(apk.packageName)
                    || !r.version.equals(apk.versionName)
                    || apk.versionCode <= installed.versionCode
                    || apk.signatures == null
                    || apk.signatures.length == 0
                    || !java.util.Arrays.equals(apk.signatures, installed.signatures))
                  throw new IOException();
                a.runOnUiThread(
                    () -> {
                      if (!alive() || !busy || token != serial) return;
                      busy = false;
                      progress.dismiss();
                      ready = f;
                      install();
                    });
              } catch (Exception e) {
                f.delete();
                a.runOnUiThread(
                    () -> {
                      if (!alive() || !busy || token != serial) return;
                      busy = false;
                      progress.dismiss();
                      a.toast(R.string.download_error);
                    });
              }
            });
    progress
        .getButton(AlertDialog.BUTTON_NEGATIVE)
        .setOnClickListener(
            v -> {
              serial++;
              busy = false;
              task.cancel(true);
              progress.dismiss();
            });
  }

  void install() {
    if (!a.getPackageManager().canRequestPackageInstalls()) {
      new AlertDialog.Builder(a)
          .setMessage(R.string.permission)
          .setNegativeButton(R.string.later, null)
          .setPositiveButton(
              R.string.settings,
              (d, i) -> {
                try {
                  waiting = true;
                  a.startActivity(
                      new Intent(
                          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                          Uri.parse("package:" + a.getPackageName())));
                } catch (RuntimeException e) {
                  waiting = false;
                  a.toast(R.string.install_error);
                }
              })
          .show();
      return;
    }
    try {
      Uri uri = FileProvider.getUriForFile(a, "tw.ride.updates", ready);
      a.startActivity(
          new Intent(Intent.ACTION_VIEW)
              .setDataAndType(uri, "application/vnd.android.package-archive")
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    } catch (RuntimeException e) {
      a.toast(R.string.install_error);
    }
  }
}
