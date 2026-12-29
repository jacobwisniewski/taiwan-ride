package tw.ride;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.*;
import android.widget.ImageView;

/** Keep the pager in control of horizontal swipes until a photo is magnified. */
final class ZoomPhoto extends ImageView {
  private float zoom = 1, x, y;
  private final RectF bounds = new RectF();
  private float span;
  private final GestureDetector gestures;

  ZoomPhoto(Context context) {
    super(context);
    gestures =
        new GestureDetector(
            context,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDown(MotionEvent e) {
                return true;
              }

              @Override
              public boolean onSingleTapConfirmed(MotionEvent e) {
                return isAttachedToWindow() && performClick();
              }

              @Override
              public boolean onDoubleTap(MotionEvent e) {
                magnify(zoom > 1 ? 1 : 2.5f, e.getX(), e.getY());
                return true;
              }

              @Override
              public boolean onScroll(MotionEvent first, MotionEvent e, float dx, float dy) {
                if (zoom <= 1 || e.getPointerCount() != 1) return false;
                x -= dx;
                y -= dy;
                constrain();
                invalidate();
                return true;
              }
            });
    gestures.setIsLongpressEnabled(false);
  }

  private void magnify(float target, float focusX, float focusY) {
    if (getDrawable() == null) return;
    float next = Math.max(1, Math.min(5, target));
    x = focusX + (x - focusX) * next / zoom;
    y = focusY + (y - focusY) * next / zoom;
    zoom = next;
    constrain();
    invalidate();
  }

  private void constrain() {
    if (getDrawable() == null) return;
    bounds.set(getDrawable().getBounds());
    getImageMatrix().mapRect(bounds);
    x = clamp(x, getWidth(), bounds.left, bounds.right);
    y = clamp(y, getHeight(), bounds.top, bounds.bottom);
  }

  private float clamp(float offset, int size, float start, float end) {
    if ((end - start) * zoom <= size) return size * (1 - zoom) / 2;
    return Math.max(size - end * zoom, Math.min(-start * zoom, offset));
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (e.getPointerCount() > 1 || zoom > 1) getParent().requestDisallowInterceptTouchEvent(true);
    if (e.getPointerCount() == 2 && e.getActionMasked() != MotionEvent.ACTION_POINTER_UP) {
      float distance = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
      if (span > 0 && distance > 0 && e.getActionMasked() == MotionEvent.ACTION_MOVE)
        magnify(zoom * distance / span, (e.getX(0) + e.getX(1)) / 2, (e.getY(0) + e.getY(1)) / 2);
      span = distance;
    } else span = 0;
    gestures.onTouchEvent(e);
    return true;
  }

  @Override
  protected void onDraw(Canvas c) {
    if (zoom == 1) {
      super.onDraw(c);
      return;
    }
    constrain();
    c.save();
    c.translate(x, y);
    c.scale(zoom, zoom);
    super.onDraw(c);
    c.restore();
  }
}
