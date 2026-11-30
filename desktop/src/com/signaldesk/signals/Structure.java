package com.signaldesk.signals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Structural read of a chart on any timeframe: trend from the 20/50/200 EMAs, swing structure (higher highs and
 * higher lows or the reverse), momentum, volatility from the average true range, and whether the market is trending
 * or ranging from the ADX. Plus a short list of plain-language observations, each marked good, bad or neutral.
 */
public final class Structure {
    public enum Bias { BULLISH("Bullish"), BEARISH("Bearish"), NEUTRAL("Neutral");
        public final String label; Bias(String l) { label = l; } }
    public record Obs(int tone, String text) {}   // tone: 1 good, -1 bad, 0 neutral

    public final Bias trend; public final String trendWhy, structure, momentum, volatility, state;
    public final double ema20, ema50, ema200, atr, atrPct, adx, rsi;
    public final List<Obs> observations = new ArrayList<>();

    private Structure(PriceSeries s, String tfLabel) {
        double[] c = s.close(); int L = c.length - 1;
        double[] e20 = Indicators.ema(c, 20), e50 = Indicators.ema(c, 50), e200 = Indicators.ema(c, 200);
        ema20 = e20[L]; ema50 = e50[L]; ema200 = e200[L];
        double px = c[L];
        double[] at = Indicators.atr(s, 14); atr = at[L]; atrPct = atr / px;
        double[] ad = Indicators.adx(s, 14); adx = ad[L];
        double[] r = Indicators.rsi(c, 14); rsi = r[L];

        // trend from EMA alignment
        boolean have200 = !Double.isNaN(ema200), have50 = !Double.isNaN(ema50);
        if (have200 && px > ema20 && ema20 > ema50 && ema50 > ema200) { trend = Bias.BULLISH; trendWhy = "Price above EMA 20, 50 and 200, stacked in order"; }
        else if (have200 && px < ema20 && ema20 < ema50 && ema50 < ema200) { trend = Bias.BEARISH; trendWhy = "Price below EMA 20, 50 and 200, stacked in order"; }
        else if (have50 && px > ema50 && (!have200 || ema50 > ema200)) { trend = Bias.BULLISH; trendWhy = "Price above EMA 50, which is above EMA 200"; }
        else if (have50 && px < ema50 && (!have200 || ema50 < ema200)) { trend = Bias.BEARISH; trendWhy = "Price below EMA 50, which is below EMA 200"; }
        else { trend = Bias.NEUTRAL; trendWhy = have50 ? "Moving averages are mixed" : "Not enough bars for the averages yet"; }

        // swing structure from the last two confirmed swing highs and lows (3 bars either side)
        int[] hs = swings(s, true), ls = swings(s, false);
        if (hs[1] < 0 || ls[1] < 0) structure = "Not enough swings yet";
        else {
            boolean hh = s.adjHigh(hs[0]) > s.adjHigh(hs[1]), hl = s.adjLow(ls[0]) > s.adjLow(ls[1]);
            structure = hh && hl ? "Higher highs / lows" : !hh && !hl ? "Lower highs / lows" : hh ? "Widening swings" : "Tightening swings";
        }

        // momentum
        double[][] m = Indicators.macd(c); double hist = m[2][L];
        boolean emaUp = !Double.isNaN(ema50) && ema20 > ema50, emaDn = !Double.isNaN(ema50) && ema20 < ema50;
        if (emaUp && hist > 0) momentum = "Positive · EMAs aligned";
        else if (emaDn && hist < 0) momentum = "Negative · EMAs aligned";
        else if (hist > 0) momentum = "Improving · MACD up";
        else if (hist < 0) momentum = "Fading · MACD down";
        else momentum = "Flat";

        volatility = Double.isNaN(atr) ? "—" : fmt(atr) + " · " + String.format(Locale.US, "%.2f%%", atrPct * 100) + "/bar";
        state = Double.isNaN(adx) ? "Not enough bars" : adx >= 40 ? "Strong trend" : adx >= 25 ? "Trending" : adx >= 20 ? "Weak trend" : "Ranging";

        // observations
        if (have200) {
            int above = (px > ema20 ? 1 : 0) + (px > ema50 ? 1 : 0) + (px > ema200 ? 1 : 0);
            if (above == 3) observations.add(new Obs(1, "Price above EMA 20 / 50 / 200."));
            else if (above == 0) observations.add(new Obs(-1, "Price below EMA 20 / 50 / 200."));
            else observations.add(new Obs(0, "Price is above " + above + " of the 3 EMAs (20 / 50 / 200)."));
        }
        if (structure.startsWith("Higher highs")) observations.add(new Obs(1, "Trend structure remains bullish on " + tfLabel + "."));
        else if (structure.startsWith("Lower highs")) observations.add(new Obs(-1, "Trend structure remains bearish on " + tfLabel + "."));
        else if (structure.startsWith("Tightening")) observations.add(new Obs(0, "Swings are tightening; a breakout either way may follow."));
        if (s.hasVolume() && L >= 21) {
            double avg = 0; int k = 0; for (int i = L - 20; i < L; i++) { avg += s.vol(i); k++; } avg /= k;
            if (avg > 0 && s.vol(L - 1) > 0) {
                double ch = s.vol(L - 1) / avg - 1;   // the last finished bar
                if (ch >= 0.15) observations.add(new Obs(c[L - 1] >= c[Math.max(0, L - 2)] ? 1 : -1, "Volume above its " + tfLabel + " average (" + String.format(Locale.US, "+%.0f%%", ch * 100) + ") on the last finished bar."));
                else if (ch <= -0.35) observations.add(new Obs(0, "Light volume on the last finished bar (" + String.format(Locale.US, "%.0f%%", ch * 100) + " vs average)."));
            }
        }
        if (!Double.isNaN(rsi)) {
            if (rsi >= 70) observations.add(new Obs(-1, "RSI " + Math.round(rsi) + ": overbought, stretched to the upside."));
            else if (rsi <= 30) observations.add(new Obs(1, "RSI " + Math.round(rsi) + ": oversold, stretched to the downside."));
        }
        if (L >= 60) {
            double hi = -Double.MAX_VALUE, lo = Double.MAX_VALUE; for (int i = L - 60; i < L; i++) { hi = Math.max(hi, s.adjHigh(i)); lo = Math.min(lo, s.adjLow(i)); }
            if (s.adjHigh(L) >= hi) observations.add(new Obs(1, "Trading at a 60-bar high."));
            else if (s.adjLow(L) <= lo) observations.add(new Obs(-1, "Trading at a 60-bar low."));
        }
        if (L >= 140) {
            double[][] bb = Indicators.bollinger(c, 20, 2); double w = (bb[1][L] - bb[2][L]) / bb[0][L], min = Double.MAX_VALUE;
            for (int i = L - 120; i < L; i++) if (!Double.isNaN(bb[1][i])) min = Math.min(min, (bb[1][i] - bb[2][i]) / bb[0][i]);
            if (w <= min * 1.05) observations.add(new Obs(0, "Bollinger Bands are the tightest in 120 bars: volatility is compressed."));
        }
        if (!Double.isNaN(adx) && adx < 20) observations.add(new Obs(0, "ADX " + Math.round(adx) + ": no strong trend; signals that follow trends may whipsaw."));
    }
    public static Structure of(PriceSeries s, String tfLabel) { return new Structure(s, tfLabel); }

    /** Indexes of the two most recent confirmed swing highs (or lows), newest first; -1 when missing. */
    static int[] swings(PriceSeries s, boolean highs) {
        int[] out = {-1, -1}; int k = 0, n = s.size(), w = 3;
        for (int i = n - 1 - w; i >= w && k < 2; i--) {
            double v = highs ? s.adjHigh(i) : s.adjLow(i); boolean ok = true;
            for (int j = i - w; j <= i + w && ok; j++) if (j != i) { double u = highs ? s.adjHigh(j) : s.adjLow(j); if (highs ? u > v : u < v) ok = false; }
            if (ok) { out[k++] = i; i -= w; }
        }
        return out;
    }
    static String fmt(double v) { return Math.abs(v) >= 100 ? String.format(Locale.US, "%,.1f", v) : Math.abs(v) >= 1 ? String.format(Locale.US, "%.2f", v) : String.format(Locale.US, "%.4f", v); }
}
