package tw.ride;

import static org.junit.Assert.*;

import java.util.Locale;
import org.junit.Test;

public class TerrainTest {
  @Test
  public void distanceUnits() {
    assertEquals("999 m", Terrain.distance(Locale.ENGLISH, 999, "m", "km"));
    assertEquals("1000 m", Terrain.distance(Locale.ENGLISH, 1000, "m", "km"));
    assertEquals("1.25 km", Terrain.distance(Locale.ENGLISH, 1250, "m", "km"));
    assertEquals("12.3 公里", Terrain.distance(Locale.TAIWAN, 12300, "公尺", "公里"));
  }

  @Test
  public void climbingIsDirectional() {
    Terrain.Gain gain = new Terrain.Gain(30);
    for (int h : new int[] {20, 22, 10, 40, 20}) gain.add(h);
    assertEquals(40, gain.metres());
    Terrain.Gain descent = new Terrain.Gain(5);
    descent.add(100);
    assertEquals(0, descent.metres());
  }
}
