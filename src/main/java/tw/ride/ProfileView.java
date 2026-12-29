package tw.ride;

import android.graphics.*;
import android.view.View;

final class ProfileView extends View {
  final Main owner;
  final Network.Ride ride;
  final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

  final boolean compact;

  ProfileView(Main owner, Network.Ride ride) {
    this(owner, ride, false);
  }

  ProfileView(Main owner, Network.Ride ride, boolean compact) {
    super(owner);
    this.compact = compact;
    this.owner = owner;
    this.ride = ride;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (ride.profile.isEmpty()) return;
    float lo = Float.MAX_VALUE, hi = 0;
    for (double[] p : ride.profile) {
      lo = Math.min(lo, (float) p[1]);
      hi = Math.max(hi, (float) p[1]);
    }
    float range = Math.max(20, hi - lo),
        bottom = getHeight() - owner.dp(compact ? 4 : 23),
        left = owner.dp(compact ? 4 : 48),
        width = getWidth() - left - owner.dp(4);
    pen.setTextSize(owner.dp(11));
    pen.setStrokeWidth(owner.dp(1));
    pen.setStyle(Paint.Style.FILL);
    if (!compact)
      for (int i = 0; i < 3; i++) {
        float y = bottom - (bottom - owner.dp(9)) * i / 2;
        pen.setColor(0xffdce6e2);
        canvas.drawLine(left, y, left + width, y, pen);
        pen.setColor(0xff52616c);
        canvas.drawText(
            Math.round(lo + range * i / 2) + " " + owner.getString(R.string.metres),
            0,
            y + owner.dp(4),
            pen);
        String label = owner.distance(ride.distance * i / 2);
        canvas.drawText(
            label, left + (width - pen.measureText(label)) * i / 2, getHeight() - owner.dp(4), pen);
      }
    Path line = new Path();
    boolean first = true;
    for (double[] p : ride.profile) {
      float x = left + width * (float) (p[0] / ride.distance),
          y = bottom - (bottom - owner.dp(9)) * ((float) p[1] - lo) / range;
      if (first) line.moveTo(x, y);
      else line.lineTo(x, y);
      first = false;
    }
    pen.setColor(owner.accent);
    pen.setStyle(Paint.Style.STROKE);
    pen.setStrokeWidth(owner.dp(2));
    canvas.drawPath(line, pen);
    line.lineTo(left + width, bottom);
    line.lineTo(left, bottom);
    line.close();
    pen.setStyle(Paint.Style.FILL);
    pen.setColor(0x30006953);
    canvas.drawPath(line, pen);
    pen.setStyle(Paint.Style.STROKE);
    if (compact) return;
    pen.setColor(0xffd2571e);
    pen.setStrokeWidth(owner.dp(3));
    for (double[] span : ride.climbs) {
      float start = left + width * (float) (span[0] / ride.distance);
      float end = left + width * (float) (span[1] / ride.distance);
      canvas.drawLine(start, bottom, Math.max(start + 1, end), bottom, pen);
    }
  }
}
