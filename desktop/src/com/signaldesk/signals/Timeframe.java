package com.signaldesk.signals;

import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.*;

/**
 * Bar sizes for charts and bots. Minute and hourly bars come from Yahoo's intraday service, which keeps
 * 1-minute bars for about a week, 5- to 30-minute bars for 60 days and hourly bars for about two years.
 * 4-hour bars are built from hourly ones; weekly bars from the daily history.
 * Intraday bar times are "yyyy-MM-dd HH:mm" in the exchange's local time.
 */
public enum Timeframe {
    M1("1m", "1m", "7d", 1), M5("5m", "5m", "60d", 5), M15("15m", "15m", "60d", 15), M30("30m", "30m", "60d", 30),
    H1("1H", "60m", "730d", 60), H4("4H", null, null, 240), D1("1D", null, null, 1440), W1("1W", null, null, 10080);

    public final String label, interval, range; public final int minutes;
    Timeframe(String label, String interval, String range, int minutes) { this.label = label; this.interval = interval; this.range = range; this.minutes = minutes; }
    public boolean intraday() { return minutes < 1440; }
    /** The timeframe whose bars are downloaded to build this one. */
    public Timeframe source() { return this == H4 ? H1 : this == W1 ? D1 : this; }
    public String describe() {
        return switch (this) {
            case M1 -> "1-minute bars, last 7 days"; case M5 -> "5-minute bars, last 60 days"; case M15 -> "15-minute bars, last 60 days";
            case M30 -> "30-minute bars, last 60 days"; case H1 -> "Hourly bars, last 2 years"; case H4 -> "4-hour bars, last 2 years";
            case D1 -> "Daily bars, full history"; case W1 -> "Weekly bars, full history";
        };
    }
    public static Timeframe of(String label) { for (Timeframe t : values()) if (t.label.equalsIgnoreCase(label) || t.name().equalsIgnoreCase(label)) return t; return D1; }

    /** 4-hour bars: groups of four hourly bars within each trading day. */
    public static PriceSeries fourHour(PriceSeries h) {
        List<int[]> groups = new ArrayList<>(); String day = null; int k = 0;
        for (int i = 0; i < h.size(); i++) {
            String d = h.dates().get(i).substring(0, 10);
            if (!d.equals(day)) { day = d; k = 0; }
            if (k % 4 == 0) groups.add(new int[]{i, i}); else groups.get(groups.size() - 1)[1] = i;
            k++;
        }
        return group(h, groups);
    }
    /** Weekly bars from daily ones, Monday to Friday (or Sunday for crypto), labeled by the week's first trading day. */
    public static PriceSeries weekly(PriceSeries d) {
        List<int[]> groups = new ArrayList<>(); String wk = null; WeekFields wf = WeekFields.ISO;
        for (int i = 0; i < d.size(); i++) {
            LocalDate x = LocalDate.parse(d.dates().get(i).substring(0, 10));
            String w = x.get(wf.weekBasedYear()) + "-" + x.get(wf.weekOfWeekBasedYear());
            if (!w.equals(wk)) { wk = w; groups.add(new int[]{i, i}); } else groups.get(groups.size() - 1)[1] = i;
        }
        return group(d, groups);
    }
    private static PriceSeries group(PriceSeries s, List<int[]> groups) {
        int n = groups.size(); List<String> dates = new ArrayList<>(n);
        double[] c = new double[n], o = new double[n], hi = new double[n], lo = new double[n], rc = new double[n], v = new double[n];
        for (int g = 0; g < n; g++) {
            int a = groups.get(g)[0], b = groups.get(g)[1];
            dates.add(s.dates().get(a));
            o[g] = s.hasOhlc() ? s.open()[a] : s.close()[a]; rc[g] = s.hasOhlc() ? s.rawClose()[b] : s.close()[b]; c[g] = s.close()[b];
            double H = -Double.MAX_VALUE, L = Double.MAX_VALUE, V = 0;
            for (int i = a; i <= b; i++) { H = Math.max(H, s.hasOhlc() ? s.high()[i] : s.close()[i]); L = Math.min(L, s.hasOhlc() ? s.low()[i] : s.close()[i]); V += s.vol(i); }
            hi[g] = H; lo[g] = L; v[g] = V;
        }
        return new PriceSeries(s.symbol(), dates, c, o, hi, lo, rc, s.hasVolume() ? v : null);
    }
}
