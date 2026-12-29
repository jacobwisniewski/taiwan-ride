package tw.ride;

import static org.junit.Assert.*;

import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

public class ZoomPhotoTest {
  @Test
  public void pinchEnlargesPhotoAndReturnsToFit() {
    android.app.Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    inst.runOnMainSync(
        () -> {
          FrameLayout parent = new FrameLayout(inst.getTargetContext());
          ZoomPhoto photo = new ZoomPhoto(parent.getContext());
          parent.addView(photo);
          Bitmap source = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
          source.eraseColor(Color.BLUE);
          Paint p = new Paint();
          p.setColor(Color.RED);
          new Canvas(source).drawRect(150, 150, 250, 250, p);
          photo.setImageBitmap(source);
          int exact = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
          parent.measure(exact, exact);
          parent.layout(0, 0, 400, 400);
          Bitmap output = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
          Canvas c = new Canvas(output);
          photo.draw(c);
          assertEquals(Color.BLUE, output.getPixel(124, 200));
          touch(parent, MotionEvent.ACTION_DOWN, 1, 50);
          touch(parent, MotionEvent.ACTION_POINTER_DOWN | 256, 2, 50);
          touch(parent, MotionEvent.ACTION_MOVE, 2, 110);
          photo.draw(c);
          assertEquals(Color.RED, output.getPixel(124, 200));
          touch(parent, MotionEvent.ACTION_MOVE, 2, 40);
          photo.draw(c);
          assertEquals(Color.BLUE, output.getPixel(124, 200));
          touch(parent, MotionEvent.ACTION_CANCEL, 2, 40);
        });
  }

  static void touch(View v, int action, int count, int radius) {
    MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
    MotionEvent.PointerCoords[] points = new MotionEvent.PointerCoords[count];
    for (int i = 0; i < count; i++) {
      props[i] = new MotionEvent.PointerProperties();
      props[i].id = i;
      props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
      points[i] = new MotionEvent.PointerCoords();
      points[i].x = 200 + (i == 0 ? -radius : radius);
      points[i].y = 200;
      points[i].pressure = 1;
    }
    MotionEvent e =
        MotionEvent.obtain(
            1,
            10,
            action,
            count,
            props,
            points,
            0,
            0,
            1,
            1,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0);
    v.dispatchTouchEvent(e);
    e.recycle();
  }
}
