package tw.ride;

import static org.junit.Assert.*;

import org.junit.Test;

public class HillsTest {
  private Network.Ride slope(int rise) {
    Network.Ride r = new Network.Ride();
    r.distance = 1000;
    r.ascent = Math.max(0, rise);
    r.profile.add(new double[] {0, 100});
    r.profile.add(new double[] {1000, 100 + rise});
    Hills.measure(r);
    return r;
  }

  @Test
  public void sustainedSlope() {
    Network.Ride up = slope(100), down = slope(-100);
    assertEquals(10, up.maxGrade, .001);
    assertEquals(1000, up.steep, 0);
    assertEquals(1, up.climbs.size());
    assertEquals(0, slope(80).steep, 0);
    assertEquals(100, down.descent, 0);
    assertEquals(0, down.steep, 0);
    assertTrue(up.minutes > slope(0).minutes);
    assertTrue(down.minutes < slope(0).minutes);
  }

  @Test
  public void preferences() {
    assertTrue(Hills.penalty[Hills.FLAT][70] > Hills.penalty[Hills.BALANCED][70]);
    assertTrue(Hills.curve(10) > Hills.curve(-10));
    assertEquals(0, Hills.penalty[Hills.IGNORE][70], 0);
  }

  @Test
  public void highStressLimit() {
    Network.Ride up = slope(100), flat = slope(0);
    assertSame(flat, Hills.choose(up, flat));
    flat.totals[4] = 101;
    assertSame(up, Hills.choose(up, flat));
  }
}
