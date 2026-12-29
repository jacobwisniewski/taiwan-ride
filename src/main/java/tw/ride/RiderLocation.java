package tw.ride;

import static android.Manifest.permission.*;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import android.location.*;
import android.os.*;
import android.widget.ImageButton;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.location.*;

final class RiderLocation implements LocationListener {
  static final int REQUEST = 73;
  final Main a;
  final ImageButton button;
  final LocationManager manager;
  boolean active, waiting, initialized, listening;
  Location latest;
  final Runnable timeout = this::unavailable;

  RiderLocation(Main a, ImageButton button) {
    this.a = a;
    this.button = button;
    manager = a.getSystemService(LocationManager.class);
    button.setOnClickListener(v -> locate());
  }

  boolean granted() {
    return a.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED
        || a.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED;
  }

  void locate() {
    if (!granted()) {
      a.requestPermissions(new String[] {ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION}, REQUEST);
      return;
    }
    active = true;
    waiting = true;
    button.removeCallbacks(timeout);
    button.setAlpha(.55f);
    button.postDelayed(timeout, 15000);
    if (!listening) start();
    if (waiting && fresh(latest)) onLocationChanged(latest);
  }

  boolean fresh(Location l) {
    return l != null
        && SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 30000000000L;
  }

  void unavailable() {
    waiting = false;
    button.setAlpha(1f);
    button.removeCallbacks(timeout);
    a.toast(R.string.location_missing);
  }

  @android.annotation.SuppressLint("MissingPermission")
  void start() {
    if (!active || listening || !granted()) return;
    LocationComponent dot = a.map.getLocationComponent();
    if (!initialized) {
      dot.activateLocationComponent(
          LocationComponentActivationOptions.builder(a, a.style)
              .useDefaultLocationEngine(false)
              .locationComponentOptions(
                  LocationComponentOptions.builder(a)
                      .foregroundTintColor(0xff2479ee)
                      .accuracyColor(0xff2479ee)
                      .accuracyAlpha(.16f)
                      .build())
              .build());
      initialized = true;
    }
    Location cached = null;
    for (String provider :
        new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
      try {
        if (!manager.isProviderEnabled(provider)) continue;
        manager.requestLocationUpdates(provider, 3000, 3, this, Looper.getMainLooper());
        listening = true;
        Location l = manager.getLastKnownLocation(provider);
        if (fresh(l) && (cached == null || l.getAccuracy() < cached.getAccuracy())) cached = l;
      } catch (IllegalArgumentException | SecurityException ignored) {
      }
    }
    if (!listening) {
      if (waiting) unavailable();
      return;
    }
    dot.setLocationComponentEnabled(true);
    if (cached != null) onLocationChanged(cached);
  }

  public void onLocationChanged(Location l) {
    if (!listening || !fresh(l)) return;
    if (fresh(latest) && l.getAccuracy() > latest.getAccuracy() + 100) return;
    latest = l;
    a.map.getLocationComponent().forceLocationUpdate(l);
    if (!waiting) return;
    waiting = false;
    button.removeCallbacks(timeout);
    button.setAlpha(1f);
    double zoom = l.getAccuracy() > 500 ? 11 : Math.max(15, a.map.getCameraPosition().zoom);
    a.map.animateCamera(
        CameraUpdateFactory.newLatLngZoom(new LatLng(l.getLatitude(), l.getLongitude()), zoom));
  }

  public void onProviderDisabled(String provider) {
    stop();
    latest = null;
    start();
  }

  public void onProviderEnabled(String provider) {}

  public void onStatusChanged(String provider, int status, Bundle extras) {}

  void stop() {
    button.removeCallbacks(timeout);
    button.setAlpha(1f);
    waiting = false;
    if (!listening) return;
    listening = false;
    manager.removeUpdates(this);
    a.map.getLocationComponent().setLocationComponentEnabled(false);
  }
}
