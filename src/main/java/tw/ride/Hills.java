package tw.ride;

import java.util.List;

final class Hills {
  static final int FLAT = 0, BALANCED = 1, IGNORE = 2;
  static final double[] GRADES = {0, 2, 4, 6, 8, 10, 15};
  static final double[] EXTRA = {0, 0, .2, .6, 1.5, 3, 6};
  static final double[][] penalty = new double[3][101];

  static {
    for (int i = 0; i <= 100; i++) {
      double g = (i - 50) * .5, extra = curve(g);
      penalty[FLAT][i] = extra;
      penalty[BALANCED][i] = extra * .4;
    }
  }

  static Network.Ride choose(Network.Ride base, Network.Ride option) {
    if (base == null || option == null) return base;
    if (option.totals[4] > base.totals[4] + Math.max(100, base.totals[4] * .02)) return base;
    if (option.ascent >= base.ascent
        && option.steep >= base.steep
        && option.distance >= base.distance) return base;
    return option;
  }

  static double curve(double grade) {
    if (grade < 0) return Math.min(.8, Math.max(0, -grade - 6) * .075);
    for (int i = 1; i < GRADES.length; i++)
      if (grade <= GRADES[i])
        return EXTRA[i - 1]
            + (grade - GRADES[i - 1]) / (GRADES[i] - GRADES[i - 1]) * (EXTRA[i] - EXTRA[i - 1]);
    return EXTRA[EXTRA.length - 1];
  }

  // Still air, 105 kg including equipment, 110 W at the wheel, rolling resistance and aerodynamic
  // drag.
  static double speed(double grade) {
    double slope = grade / 100;
    double force = 105 * 9.81 * (slope + .008) / Math.sqrt(1 + slope * slope);
    double lo = 0, hi = 32 / 3.6;
    for (int i = 0; i < 18; i++) {
      double v = (lo + hi) / 2;
      if (v * (force + .5 * 1.225 * .55 * v * v) > 110) hi = v;
      else lo = v;
    }
    return Math.max(3 / 3.6, (lo + hi) / 2);
  }

  static double height(List<double[]> profile, double d) {
    int a = 0, b = profile.size() - 1;
    while (b - a > 1) {
      int i = (a + b) / 2;
      if (profile.get(i)[0] < d) a = i;
      else b = i;
    }
    double[] x = profile.get(a), y = profile.get(b);
    return x[1] + (y[1] - x[1]) * (d - x[0]) / Math.max(.00001, y[0] - x[0]);
  }

  static void measure(Network.Ride r) {
    if (r.profile.size() < 2 || r.distance <= 0) return;
    List<double[]> p = r.profile;
    r.descent = Math.max(0, r.ascent + p.get(0)[1] - p.get(p.size() - 1)[1]);
    r.minutes = 0;
    // Evaluate every 25 metres using a moving 100 m window, independent of vertex spacing.
    for (double d = 0; d < r.distance; d += 25) {
      double end = Math.min(d + 25, r.distance), mid = (d + end) * .5;
      double left = Math.max(0, Math.min(mid - 50, r.distance - 100)),
          right = Math.min(r.distance, left + 100);
      double grade = 100 * (height(p, right) - height(p, left)) / (right - left);
      if (r.distance >= 100) r.maxGrade = Math.max(r.maxGrade, grade);
      if (grade > 8.000001 && r.distance >= 100) {
        r.steep += end - d;
        if (!r.climbs.isEmpty() && r.climbs.get(r.climbs.size() - 1)[1] == d)
          r.climbs.get(r.climbs.size() - 1)[1] = end;
        else r.climbs.add(new double[] {d, end});
      }
      r.minutes += (end - d) / speed(grade) / 60;
    }
  }
}
