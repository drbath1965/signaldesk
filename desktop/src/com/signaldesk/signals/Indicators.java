package com.signaldesk.signals;

/** Technical indicators over a daily close series. NaN marks days without enough history. */
public final class Indicators {
    private Indicators() {}
    public static double[] sma(double[] a, int n) { return SignalEngine.sma(a, n); }
    public static double[] ema(double[] a, int n) { return SignalEngine.ema(a, n); }
    public static double[] rsi(double[] a, int n) { return SignalEngine.rsi(a, n); }

    /** Bollinger Bands: n-day average with bands k standard deviations above and below. Returns {mid, upper, lower}. */
    public static double[][] bollinger(double[] a, int n, double k) {
        double[] mid = sma(a, n), up = nan(a.length), lo = nan(a.length);
        for (int i = n - 1; i < a.length; i++) {
            double m = mid[i], s = 0;
            for (int j = i - n + 1; j <= i; j++) s += (a[j] - m) * (a[j] - m);
            double sd = Math.sqrt(s / n);
            up[i] = m + k * sd; lo[i] = m - k * sd;
        }
        return new double[][]{mid, up, lo};
    }
    /** MACD 12/26/9. Returns {macd, signal, histogram}. */
    public static double[][] macd(double[] a) {
        double[] e12 = ema(a, 12), e26 = ema(a, 26), m = nan(a.length);
        for (int i = 0; i < a.length; i++) if (!Double.isNaN(e12[i]) && !Double.isNaN(e26[i])) m[i] = e12[i] - e26[i];
        double[] sig = ema(m, 9), h = nan(a.length);
        for (int i = 0; i < a.length; i++) if (!Double.isNaN(m[i]) && !Double.isNaN(sig[i])) h[i] = m[i] - sig[i];
        return new double[][]{m, sig, h};
    }
    static double[] nan(int n) { double[] x = new double[n]; java.util.Arrays.fill(x, Double.NaN); return x; }

    /** Average true range (Wilder's smoothing) from adjusted highs, lows and closes. */
    public static double[] atr(PriceSeries s, int n) {
        int N = s.size(); double[] tr = new double[N], out = new double[N]; java.util.Arrays.fill(out, Double.NaN);
        for (int i = 0; i < N; i++) {
            double h = s.adjHigh(i), l = s.adjLow(i);
            tr[i] = i == 0 ? h - l : Math.max(h - l, Math.max(Math.abs(h - s.close()[i - 1]), Math.abs(l - s.close()[i - 1])));
        }
        if (N <= n) return out;
        double a = 0; for (int i = 1; i <= n; i++) a += tr[i]; a /= n; out[n] = a;
        for (int i = n + 1; i < N; i++) { a = (a * (n - 1) + tr[i]) / n; out[i] = a; }
        return out;
    }
    /** Average directional index: trend strength from 0 to 100, regardless of direction. Above about 25 is trending. */
    public static double[] adx(PriceSeries s, int n) {
        int N = s.size(); double[] out = new double[N]; java.util.Arrays.fill(out, Double.NaN);
        if (N < 2 * n + 2) return out;
        double[] tr = new double[N], pdm = new double[N], ndm = new double[N];
        for (int i = 1; i < N; i++) {
            double up = s.adjHigh(i) - s.adjHigh(i - 1), dn = s.adjLow(i - 1) - s.adjLow(i);
            pdm[i] = up > dn && up > 0 ? up : 0; ndm[i] = dn > up && dn > 0 ? dn : 0;
            double h = s.adjHigh(i), l = s.adjLow(i);
            tr[i] = Math.max(h - l, Math.max(Math.abs(h - s.close()[i - 1]), Math.abs(l - s.close()[i - 1])));
        }
        double str = 0, sp = 0, sn = 0; for (int i = 1; i <= n; i++) { str += tr[i]; sp += pdm[i]; sn += ndm[i]; }
        double[] dx = new double[N];
        for (int i = n; i < N; i++) {
            if (i > n) { str = str - str / n + tr[i]; sp = sp - sp / n + pdm[i]; sn = sn - sn / n + ndm[i]; }
            double pdi = str > 0 ? 100 * sp / str : 0, ndi = str > 0 ? 100 * sn / str : 0;
            dx[i] = pdi + ndi > 0 ? 100 * Math.abs(pdi - ndi) / (pdi + ndi) : 0;
        }
        double a = 0; for (int i = n; i < 2 * n; i++) a += dx[i]; a /= n; out[2 * n - 1] = a;
        for (int i = 2 * n; i < N; i++) { a = (a * (n - 1) + dx[i]) / n; out[i] = a; }
        return out;
    }
    /** Highest value of the previous n bars, not counting bar i itself. */
    public static double[] priorHigh(double[] a, int n) {
        double[] o = new double[a.length]; java.util.Arrays.fill(o, Double.NaN);
        for (int i = n; i < a.length; i++) { double m = -Double.MAX_VALUE; for (int k = i - n; k < i; k++) m = Math.max(m, a[k]); o[i] = m; }
        return o;
    }
    public static double[] priorLow(double[] a, int n) {
        double[] o = new double[a.length]; java.util.Arrays.fill(o, Double.NaN);
        for (int i = n; i < a.length; i++) { double m = Double.MAX_VALUE; for (int k = i - n; k < i; k++) m = Math.min(m, a[k]); o[i] = m; }
        return o;
    }
}
