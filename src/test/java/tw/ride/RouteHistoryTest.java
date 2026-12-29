package tw.ride;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;
import org.maplibre.geojson.Point;

public class RouteHistoryTest {
  static final Point A = Point.fromLngLat(121.5, 25.0),
      B = Point.fromLngLat(121.6, 25.0),
      C = Point.fromLngLat(121.7, 25.0);

  @Test
  public void undoAndRedoRestoreStops() {
    RouteHistory history = new RouteHistory();
    List<Point> pins = new ArrayList<>();
    history.save(pins);
    pins.add(A);
    history.save(pins);
    pins.add(B);
    assertTrue(history.canUndo());
    assertFalse(history.canRedo());

    history.undo(pins);
    assertEquals(Collections.singletonList(A), pins);
    history.undo(pins);
    assertTrue(pins.isEmpty());
    assertFalse(history.canUndo());
    assertTrue(history.canRedo());

    history.redo(pins);
    assertEquals(Collections.singletonList(A), pins);
    history.redo(pins);
    assertEquals(Arrays.asList(A, B), pins);
    assertFalse(history.canRedo());
  }

  @Test
  public void newEditClearsRedo() {
    RouteHistory history = new RouteHistory();
    List<Point> pins = new ArrayList<>();
    history.save(pins);
    pins.add(A);
    history.undo(pins);
    assertTrue(history.canRedo());

    history.save(pins);
    pins.add(B);
    assertFalse(history.canRedo());
    history.undo(pins);
    assertTrue(pins.isEmpty());
  }

  @Test
  public void failedRouteRollbackKeepsEarlierUndo() {
    RouteHistory history = new RouteHistory();
    List<Point> pins = new ArrayList<>();
    history.save(pins);
    pins.add(A);
    history.save(pins);
    pins.add(B);

    history.rollback(pins);
    assertEquals(Collections.singletonList(A), pins);
    assertTrue(history.canUndo());
    history.rollback(pins);
    assertTrue(pins.isEmpty());
  }

  @Test
  public void historyIsBounded() {
    RouteHistory history = new RouteHistory();
    List<Point> pins = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      history.save(pins);
      pins.add(Point.fromLngLat(121 + i * .001, 25));
    }
    int undos = 0;
    while (history.canUndo()) {
      history.undo(pins);
      undos++;
    }
    assertEquals(50, undos);
    assertEquals(10, pins.size());
  }
}
