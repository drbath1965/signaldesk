package com.signaldesk.signals;

import com.signaldesk.model.SignalParams;
import java.util.*;

/**
 * Rule-based strategy bots. Each one is long-only (it buys, then sells; it never sells short) and decides at the
 * close of each bar whether it would be holding. From that come its status on the latest bar, a backtest over
 * the bars on screen, and the trades it would place in the practice portfolio when switched on.
 */
public final class Bots {
    private Bots() {}

    public enum State {
        READY("Ready", "Buy signal on the latest bar"), IN_TRADE("In trade", "Holding"), EXIT("Exit", "Sell signal on the latest bar"),
        WATCHING("Watching", "A setup is forming"), IDLE("Idle", "No setup"), OFFLINE("Offline", "Needs different bars");
        public final String label, meaning; State(String l, String m) { label = l; meaning = m; }
    }
    public record Status(State state, String detail) {}
    public record Trade(int in, int out, double entry, double exit) { public double ret() { return exit / entry - 1; } }
    public record Backtest(List<Trade> trades, boolean openAtEnd, double total, double buyHold, double winRate, double maxDd, String from, String to) {}

    /** Everything the rules look at, worked out once per chart. */
    public static final class Ctx {
        public final PriceSeries s; public final Timeframe tf; public final int n;
        final double[] c, e9, e20, e21, e50, e200, rsi, macd, sig, hist, bbM, bbL, hi20, lo10, avgVol;
        final double[] swingHi, prevSwingHi, swingLo, orHi, orLo; final boolean[] lastOfDay;
        final SignalParams p;
        /** Bitcoin bars on the same timeframe, for the Crypto Trend bot's market filter (optional). */
        public PriceSeries market;
        public com.signaldesk.model.CryptoParams cp = new com.signaldesk.model.CryptoParams();
        public Ctx(PriceSeries s, Timeframe tf, SignalParams p) {
            this.s = s; this.tf = tf; this.p = p; n = s.size(); c = s.close();
            e9 = Indicators.ema(c, 9); e20 = Indicators.ema(c, 20); e21 = Indicators.ema(c, 21); e50 = Indicators.ema(c, 50); e200 = Indicators.ema(c, 200);
            rsi = Indicators.rsi(c, 14); double[][] m = Indicators.macd(c); macd = m[0]; sig = m[1]; hist = m[2];
            double[][] bb = Indicators.bollinger(c, 20, 2); bbM = bb[0]; bbL = bb[2];
            double[] hi = new double[n], lo = new double[n]; for (int i = 0; i < n; i++) { hi[i] = s.adjHigh(i); lo[i] = s.adjLow(i); }
            hi20 = Indicators.priorHigh(hi, 20); lo10 = Indicators.priorLow(lo, 10);
            avgVol = new double[n]; double run = 0;
            for (int i = 0; i < n; i++) { run += s.vol(i); if (i >= 20) run -= s.vol(i - 20); avgVol[i] = i >= 20 ? (run - s.vol(i)) / 19.0 : Double.NaN; }
            // most recent swing high/low confirmed by bar i (a pivot 3 bars either side), and the swing high before it
            swingHi = nan(n); prevSwingHi = nan(n); swingLo = nan(n); double sh = Double.NaN, psh = Double.NaN, sl = Double.NaN; int w = 3;
            for (int i = 0; i < n; i++) {
                int j = i - w;
                if (j >= w) {
                    boolean isH = true, isL = true;
                    for (int k = j - w; k <= j + w; k++) if (k != j) { if (hi[k] > hi[j]) isH = false; if (lo[k] < lo[j]) isL = false; }
                    if (isH) { psh = sh; sh = hi[j]; }
                    if (isL) sl = lo[j];
                }
                swingHi[i] = sh; prevSwingHi[i] = psh; swingLo[i] = sl;
            }
            // opening range: the first 30 minutes of each session (intraday only)
            orHi = nan(n); orLo = nan(n); lastOfDay = new boolean[n];
            if (tf.intraday()) {
                String day = null; int start = 0; double H = 0, Lw = 0; boolean formed = false;
                for (int i = 0; i < n; i++) {
                    String d = s.dates().get(i).substring(0, 10);
                    if (!d.equals(day)) { if (i > 0) lastOfDay[i - 1] = true; day = d; start = i; H = -Double.MAX_VALUE; Lw = Double.MAX_VALUE; formed = false; }
                    int mins = minutes(s.dates().get(i)) - minutes(s.dates().get(start));
                    if (mins < 30) { H = Math.max(H, hi[i]); Lw = Math.min(Lw, lo[i]); }
                    else { formed = true; }
                    if (formed) { orHi[i] = H; orLo[i] = Lw; }
                }
            }
        }
        private static int minutes(String t) { return t.length() >= 16 ? Integer.parseInt(t.substring(11, 13)) * 60 + Integer.parseInt(t.substring(14, 16)) : 0; }
        boolean ok(double... v) { for (double x : v) if (Double.isNaN(x)) return false; return true; }
        boolean crossUp(double[] a, double[] b, int i) { return i > 0 && ok(a[i], b[i], a[i - 1], b[i - 1]) && a[i - 1] <= b[i - 1] && a[i] > b[i]; }
        boolean crossDn(double[] a, double[] b, int i) { return i > 0 && ok(a[i], b[i], a[i - 1], b[i - 1]) && a[i - 1] >= b[i - 1] && a[i] < b[i]; }
    }
    private static double[] nan(int n) { double[] x = new double[n]; Arrays.fill(x, Double.NaN); return x; }

    interface Entry { boolean at(Ctx x, int i); }
    interface Exit { boolean at(Ctx x, int i, int entryBar, double entryPrice); }

    public static final class Bot {
        public final String id, name, style, about, entryRule, exitRule, watchRule, best;
        public final Set<Timeframe> only; final Entry entry; final Exit exit; final Entry watch;
        Bot(String id, String name, String style, String about, String entryRule, String exitRule, String watchRule, String best, Set<Timeframe> only, Entry entry, Exit exit, Entry watch) {
            this.id = id; this.name = name; this.style = style; this.about = about; this.entryRule = entryRule; this.exitRule = exitRule; this.watchRule = watchRule;
            this.best = best; this.only = only; this.entry = entry; this.exit = exit; this.watch = watch;
        }
        public boolean works(Timeframe tf) { return only == null || only.contains(tf); }

        /** Whether the bot holds at the close of each bar. */
        public boolean[] positions(Ctx x) {
            boolean[] p = new boolean[x.n];
            if (id.equals("mine")) {
                SignalEngine e = SignalEngine.run(x.s, x.p);
                if (e.error == null) for (int i = 0; i < x.n && i < e.held.length; i++) p[i] = e.held[i];
                return p;
            }
            if (id.equals("crypto")) {
                boolean[] h = CryptoStrategy.run(x.s, x.market, x.cp).held;
                System.arraycopy(h, 0, p, 0, Math.min(h.length, p.length)); return p;
            }
            boolean in = false; int eb = -1; double ep = 0;
            for (int i = 1; i < x.n; i++) {
                if (!in && entry.at(x, i)) { in = true; eb = i; ep = x.c[i]; }
                else if (in && exit.at(x, i, eb, ep)) in = false;
                p[i] = in;
            }
            return p;
        }

        public Status status(Ctx x) {
            if (!works(x.tf)) return new Status(State.OFFLINE, "Works on " + best + " charts.");
            if (x.n < 30) return new Status(State.OFFLINE, "Not enough bars yet.");
            boolean[] p = positions(x); int L = x.n - 1;
            if (p[L] && !p[L - 1]) return new Status(State.READY, "Buy signal at " + Structure.fmt(x.c[L]) + " on the latest bar.");
            if (!p[L] && p[L - 1]) return new Status(State.EXIT, "Sell signal at " + Structure.fmt(x.c[L]) + " on the latest bar.");
            if (p[L]) {
                int k = L; while (k > 0 && p[k - 1]) k--;
                double r = x.c[L] / x.c[k] - 1;
                return new Status(State.IN_TRADE, "Holding since " + x.s.dates().get(k) + " at " + Structure.fmt(x.c[k]) + String.format(Locale.US, " (%+.1f%%).", r * 100));
            }
            if (watch != null && watch.at(x, L)) return new Status(State.WATCHING, watchRule);
            return new Status(State.IDLE, "No setup right now.");
        }

        /** Replays the rules over the bars, buying and selling at the close of each signal bar, with no costs. */
        public Backtest backtest(Ctx x) { return backtest(x, Integer.MAX_VALUE); }
        /** Backtest over at most the last {@code bars} bars, with positions worked out from the whole history. */
        public Backtest backtest(Ctx x, int bars) {
            boolean[] p = positions(x); List<Trade> ts = new ArrayList<>();
            int start = Math.min(x.n - 1, Math.max(Math.max(1, warmup(x)), bars >= x.n ? 0 : x.n - bars)); int in = -1;
            if (start > 0 && p[start - 1]) { while (start < x.n && p[start]) start++; start = Math.min(start, x.n - 1); }
            double eq = 1, peak = 1, dd = 0;
            for (int i = start; i < x.n; i++) {
                if (in >= 0) { double v = eq * x.c[i] / x.c[in]; peak = Math.max(peak, v); dd = Math.min(dd, v / peak - 1); }
                if (p[i] && !p[i - 1] && in < 0) in = i;
                else if (!p[i] && in >= 0) { ts.add(new Trade(in, i, x.c[in], x.c[i])); eq *= x.c[i] / x.c[in]; in = -1; peak = Math.max(peak, eq); }
            }
            boolean open = in >= 0;
            if (open) { ts.add(new Trade(in, x.n - 1, x.c[in], x.c[x.n - 1])); eq *= x.c[x.n - 1] / x.c[in]; }
            int wins = 0; for (Trade t : ts) if (t.ret() > 0) wins++;
            return new Backtest(ts, open, eq - 1, x.c[x.n - 1] / x.c[start] - 1, ts.isEmpty() ? Double.NaN : (double) wins / ts.size(), dd,
                x.s.dates().get(start), x.s.lastDate());
        }
        private int warmup(Ctx x) { return id.equals("trend") || id.equals("swing") || id.equals("turn") ? 200 : 50; }
    }

    private static final Set<Timeframe> INTRA = EnumSet.of(Timeframe.M1, Timeframe.M5, Timeframe.M15, Timeframe.M30);
    private static final Set<Timeframe> FAST = EnumSet.of(Timeframe.M1, Timeframe.M5, Timeframe.M15);

    public static final List<Bot> ALL = List.of(
        new Bot("trend", "Trend Rider", "Trend following",
            "Rides established uptrends. It waits until price and the 20, 50 and 200 EMAs are stacked in order, then buys and holds until price closes below the 50 EMA.",
            "Close above EMA 20 > EMA 50 > EMA 200, entered when that alignment first appears or price reclaims the 20 EMA.",
            "Close below the 50 EMA.", "EMA 50 is above EMA 200 but price has pulled back below the 20 EMA.", "any", null,
            (x, i) -> x.ok(x.e20[i], x.e50[i], x.e200[i], x.e20[i - 1]) && x.c[i] > x.e20[i] && x.e20[i] > x.e50[i] && x.e50[i] > x.e200[i]
                && !(x.c[i - 1] > x.e20[i - 1] && x.e20[i - 1] > x.e50[i - 1] && x.e50[i - 1] > x.e200[i - 1]),
            (x, i, eb, ep) -> x.ok(x.e50[i]) && x.c[i] < x.e50[i],
            (x, i) -> x.ok(x.e50[i], x.e200[i], x.e20[i]) && x.e50[i] > x.e200[i] && x.c[i] < x.e20[i] && x.c[i] > x.e200[i]),
        new Bot("breakout", "Breakout", "Breakout",
            "Buys when price closes above its highest high of the last 20 bars on above-average volume, and exits if it falls below the lowest low of the last 10 bars.",
            "Close above the prior 20-bar high, with volume at least 1.5 times its 20-bar average (when volume is available).",
            "Close below the prior 10-bar low.", "Price is within 2% of its 20-bar high.", "any", null,
            (x, i) -> x.ok(x.hi20[i]) && x.c[i] > x.hi20[i] && (!x.s.hasVolume() || Double.isNaN(x.avgVol[i]) || x.avgVol[i] == 0 || x.s.vol(i) >= 1.5 * x.avgVol[i]),
            (x, i, eb, ep) -> x.ok(x.lo10[i]) && x.c[i] < x.lo10[i],
            (x, i) -> x.ok(x.hi20[i]) && x.c[i] <= x.hi20[i] && x.c[i] >= x.hi20[i] * 0.98),
        new Bot("orb", "Opening Range", "Intraday breakout",
            "Marks the high and low of each session's first 30 minutes, buys when price closes above that range, and is always out by the end of the session.",
            "Close above the first-30-minute high, once per session.", "Close below the first-30-minute low, or the session's last bar.",
            "The opening range is set and price is inside it.", "1m–30m", INTRA,
            (x, i) -> x.ok(x.orHi[i]) && x.c[i] > x.orHi[i] && !x.lastOfDay[i] && !(x.ok(x.orHi[i - 1]) && x.c[i - 1] > x.orHi[i - 1] && x.s.dates().get(i - 1).startsWith(x.s.dates().get(i).substring(0, 10))),
            (x, i, eb, ep) -> x.lastOfDay[i] || (x.ok(x.orLo[i]) && x.c[i] < x.orLo[i]) || !x.s.dates().get(i).startsWith(x.s.dates().get(eb).substring(0, 10)),
            (x, i) -> x.ok(x.orHi[i], x.orLo[i]) && x.c[i] <= x.orHi[i] && x.c[i] >= x.orLo[i]),
        new Bot("swing", "Swing Dip", "Swing trading",
            "Buys short dips inside a long-term uptrend: price above the 200 EMA and RSI recovering from below 35. Sells when RSI gets above 65, price drops under the 200 EMA, or the trade loses 8%.",
            "Price above the 200 EMA and RSI crosses back above 35.", "RSI above 65, close below the 200 EMA, or 8% below the entry.",
            "In an uptrend with RSI below 40.", "1H, 4H, 1D", null,
            (x, i) -> x.ok(x.e200[i], x.rsi[i], x.rsi[i - 1]) && x.c[i] > x.e200[i] && x.rsi[i - 1] < 35 && x.rsi[i] >= 35,
            (x, i, eb, ep) -> (x.ok(x.rsi[i]) && x.rsi[i] > 65) || (x.ok(x.e200[i]) && x.c[i] < x.e200[i]) || x.c[i] < ep * 0.92,
            (x, i) -> x.ok(x.e200[i], x.rsi[i]) && x.c[i] > x.e200[i] && x.rsi[i] < 40),
        new Bot("momentum", "Momentum", "Momentum",
            "Buys when MACD turns up through its signal line while already above zero, and sells when it turns back down.",
            "MACD crosses above its signal line while MACD is above zero.", "MACD crosses below its signal line.",
            "MACD is below its signal line but the gap is closing.", "any", null,
            (x, i) -> x.crossUp(x.macd, x.sig, i) && x.macd[i] > 0,
            (x, i, eb, ep) -> x.crossDn(x.macd, x.sig, i),
            (x, i) -> i > 0 && x.ok(x.hist[i], x.hist[i - 1]) && x.hist[i] < 0 && x.hist[i] > x.hist[i - 1]),
        new Bot("meanrev", "Snapback", "Mean reversion",
            "Buys when price falls below the lower Bollinger Band and then closes back inside it, betting on a return to the 20-bar average. Exits at the average or after a 5% loss.",
            "Previous close below the lower band, this close back above it.", "Close at or above the 20-bar average, or 5% below the entry.",
            "Price is below the lower Bollinger Band.", "any", null,
            (x, i) -> x.ok(x.bbL[i], x.bbL[i - 1]) && x.c[i - 1] < x.bbL[i - 1] && x.c[i] > x.bbL[i],
            (x, i, eb, ep) -> (x.ok(x.bbM[i]) && x.c[i] >= x.bbM[i]) || x.c[i] < ep * 0.95,
            (x, i) -> x.ok(x.bbL[i]) && x.c[i] < x.bbL[i]),
        new Bot("scalp", "Scalper", "Short-term",
            "Trades quick moves on minute charts: buys when the 9 EMA crosses above the 21 EMA with price above the 50 EMA, and sells on the cross back down.",
            "EMA 9 crosses above EMA 21 with price above EMA 50.", "EMA 9 crosses below EMA 21.",
            "EMA 9 is below EMA 21 but closing in.", "1m–15m", FAST,
            (x, i) -> x.crossUp(x.e9, x.e21, i) && x.ok(x.e50[i]) && x.c[i] > x.e50[i],
            (x, i, eb, ep) -> x.crossDn(x.e9, x.e21, i),
            (x, i) -> i > 0 && x.ok(x.e9[i], x.e21[i], x.e9[i - 1], x.e21[i - 1]) && x.e9[i] < x.e21[i] && (x.e21[i] - x.e9[i]) < (x.e21[i - 1] - x.e9[i - 1])),
        new Bot("turn", "Trend Turn", "Reversal",
            "Looks for a downtrend that breaks: after a lower swing high, a close above that swing high (a break of structure). Exits on a close below the latest swing low.",
            "After lower highs, close above the most recent swing high.", "Close below the most recent swing low.",
            "Making lower highs, with price within 2% of the last swing high.", "any", null,
            (x, i) -> x.ok(x.swingHi[i], x.prevSwingHi[i]) && x.swingHi[i] < x.prevSwingHi[i] && x.c[i] > x.swingHi[i] && x.c[i - 1] <= x.swingHi[i],
            (x, i, eb, ep) -> x.ok(x.swingLo[i]) && x.c[i] < x.swingLo[i] && i > eb,
            (x, i) -> x.ok(x.swingHi[i], x.prevSwingHi[i]) && x.swingHi[i] < x.prevSwingHi[i] && x.c[i] < x.swingHi[i] && x.c[i] >= x.swingHi[i] * 0.98),
        new Bot("crypto", "Crypto Trend", "Crypto trend",
            "The Crypto page's strategy: buys an uptrend with healthy momentum while Bitcoin is in an uptrend too, then rides it with a trailing stop based on the average true range.",
            "EMA 21 above EMA 50, RSI between 50 and 75, Bitcoin above its 50 EMA, then an EMA cross, a 20-bar breakout or a reclaim of EMA 21.",
            "Close below the ATR trailing stop, or EMA 21 crosses below EMA 50.", "", "any", null,
            (x, i) -> false, (x, i, eb, ep) -> false, null),
        new Bot("mine", "My Strategy", "Your settings",
            "The buy/sell rules from the Research page, using your own settings: a fast/slow average crossover confirmed by MACD, RSI dip buys, a trailing stop and trend-break exits.",
            "Your Research strategy's buy rules.", "Your Research strategy's sell rules and trailing stop.", "", "any", null,
            (x, i) -> false, (x, i, eb, ep) -> false, null));

    public static Bot find(String id) { for (Bot b : ALL) if (b.id.equals(id)) return b; return null; }
}
