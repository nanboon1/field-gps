package kr.fieldgps.bridge;

/** WGS84/GRS80 위경도 -> EPSG:5186 (중부원점) {N, E}. 웹 앱과 같은 Krüger 4차 식. */
final class Tm {
    private static final double A, E, X0, L0 = Math.toRadians(127);
    private static final double[] AL;
    static {
        double a = 6378137, f = 1 / 298.257222101, n = f / (2 - f), n2 = n * n, n3 = n2 * n, n4 = n3 * n;
        A = a / (1 + n) * (1 + n2 / 4 + n4 / 64);
        E = Math.sqrt(f * (2 - f));
        AL = new double[]{n / 2 - 2.0 / 3 * n2 + 5.0 / 16 * n3 + 41.0 / 180 * n4, 13.0 / 48 * n2 - 3.0 / 5 * n3 + 557.0 / 1440 * n4,
                61.0 / 240 * n3 - 103.0 / 140 * n4, 49561.0 / 161280 * n4};
        X0 = xy(Math.toRadians(38), L0)[0];
    }
    private static double atanh(double x) { return 0.5 * Math.log((1 + x) / (1 - x)); }
    private static double[] xy(double p, double l) {
        double s = Math.sin(p), t = Math.sinh(atanh(s) - E * atanh(E * s)), L = l - L0;
        double xp = Math.atan2(t, Math.cos(L)), ep = atanh(Math.sin(L) / Math.sqrt(1 + t * t)), x = xp, y = ep;
        for (int j = 1; j <= 4; j++) { x += AL[j - 1] * Math.sin(2 * j * xp) * Math.cosh(2 * j * ep); y += AL[j - 1] * Math.cos(2 * j * xp) * Math.sinh(2 * j * ep); }
        return new double[]{A * x, A * y};
    }
    static double[] toTM(double latDeg, double lonDeg) {
        double[] r = xy(Math.toRadians(latDeg), Math.toRadians(lonDeg));
        return new double[]{600000 + r[0] - X0, 200000 + r[1]};
    }
}
