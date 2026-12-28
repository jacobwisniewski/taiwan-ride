package tw.ride;

import static org.junit.Assert.*;
import static tw.ride.Network.*;

import org.junit.Test;

public class TurnTest {
  @Test
  public void bendsAndDecisions() {
    assertEquals(0, movement(1, 1, 2, 2, 90, false, false));
    assertEquals(0, movement(1 | JUNCTION, 1, 2, 2, 45, false, false));
    assertTrue((movement(1 | JUNCTION, 2, 2, 2, 90, false, false) & TURN) != 0);
    assertTrue(
        movement(1 | JUNCTION, 2, 2, 2, 90, false, true)
            > movement(1 | JUNCTION, 2, 2, 2, 90, false, false));
  }

  @Test
  public void busyMoves() {
    int right = movement(1 | JUNCTION, 2 | WIDE, 2, 4, -90, false, false);
    int left = movement(1 | JUNCTION, 2 | WIDE, 2, 4, 90, false, false);
    assertTrue(left > right);
    assertTrue(right > movement(1 | JUNCTION, 2, 2, 2, -90, false, false));
    int cross = movement(1 | BUSY | JUNCTION, 1, 2, 2, 0, false, false);
    assertTrue((cross & CROSS) != 0);
    assertTrue(cross > movement(1 | BUSY | JUNCTION | SIGNAL, 1, 2, 2, 0, false, false));
  }

  // 0 -> 1 -> 3 is shorter, but only the approach from 2 can exit to 3.
  @Test
  public void alternativeApproach() throws Exception {
    java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
    try (java.io.DataOutputStream out =
        new java.io.DataOutputStream(new java.util.zip.GZIPOutputStream(buf))) {
      int[] graph = {
        4,
        1,
        0,
        0,
        4,
        0,
        0,
        0,
        1000,
        1000,
        500,
        0,
        2000,
        0,
        2,
        3,
        4,
        4,
        1,
        2,
        3,
        1,
        1 | RESTRICTED,
        2,
        1,
        2,
        0,
        2
      };
      for (int x : graph) out.writeInt(x);
    }
    java.io.File file = new java.io.File("build/restricted-test.bin");
    file.delete();
    Network n = new Network(new java.io.ByteArrayInputStream(buf.toByteArray()), file);
    for (int mode = 0; mode < 3; mode++) {
      assertEquals(
          n.length(0, 2) + n.length(2, 1) + n.length(1, 3), n.solve(0, 3, mode).distance, .01);
      assertNull(n.solve(3, 0, mode));
    }
  }
}
