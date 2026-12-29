package tw.ride;

import java.util.*;
import org.maplibre.geojson.Point;

final class RouteHistory {
  private final Deque<List<Point>> before = new ArrayDeque<>(), after = new ArrayDeque<>();

  void reset() {
    before.clear();
    after.clear();
  }

  boolean canUndo() {
    return !before.isEmpty();
  }

  boolean canRedo() {
    return !after.isEmpty();
  }

  void save(List<Point> pins) {
    remember(before, pins);
    after.clear();
  }

  private void remember(Deque<List<Point>> stack, List<Point> pins) {
    stack.push(new ArrayList<>(pins));
    if (stack.size() > 50) stack.removeLast();
  }

  void undo(List<Point> pins) {
    if (!canUndo()) return;
    remember(after, pins);
    rollback(pins);
  }

  void rollback(List<Point> pins) {
    if (!canUndo()) return;
    pins.clear();
    pins.addAll(before.pop());
  }

  void redo(List<Point> pins) {
    if (!canRedo()) return;
    remember(before, pins);
    pins.clear();
    pins.addAll(after.pop());
  }
}
