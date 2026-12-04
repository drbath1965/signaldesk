package com.signaldesk.signals;

import com.signaldesk.model.CryptoParams;
import java.util.*;

/**
 * Crypto Trend: a trend-following strategy shaped for coins, which trade around the clock and swing hard.
 *
 * Buy (all must hold): fast EMA above slow EMA with price above the slow EMA; RSI between 50 and the ceiling
 * (momentum without being stretched); Bitcoin above its own slow EMA when the market filter is on; and a trigger:
 * the fast EMA crossing above the slow EMA, a close above the prior 20-bar high, or a close back above the fast EMA.
 * Sell: a close below the trailing stop (highest close since entry minus a multiple of the ATR, only ever raised),
 * or the fast EMA crossing below the slow EMA.
 * Long-only. Trades fill at the signal bar's close, less the fee on each side.
 */
public final class CryptoStrategy {
    public enum Call { BUY, SELL, HOLD, WAIT }
    public record Signal(int i, boolean buy, double price, String why) {}
    public record Check(String name, boolean ok, String detail) {}
    public record Trade(int in, int out, double entry, double exit, boolean open) { public double ret(double fee) { return exit * (1 - fee) / (entry * (1 + fee)) - 1; } }

    public final PriceSeries s; public final CryptoParams p; public final int n;
    public final double[] c, fast, slow, rsi, atr, stop, hi20;
    public final boolean[] held, regime;
    public final List<Signal> signals = new ArrayList<>();
    public final List<Trade> trades = new ArrayList<>();
    public final Call call; public final String why;
    public final List<Check> checks = new ArrayList<>();
    public final boolean hasMarket;
    public final double total, buyHold, winRate, maxDd; public final int start;
    /** Backtest figures cover the bars from here on: the most recent 1,500 at most. */
    public static final int REPORT_BARS = 1500;
    public final int from;
    /** Trades that opened inside the reported window. */
    public final List<Trade> recent = new ArrayList<>();

    private CryptoStrategy(PriceSeries s, PriceSeries btc, CryptoParams p) {
        this.s = s; this.p = p; n = s.size(); c = s.close();
        fast = Indicators.ema(c, p.fast); slow = Indicators.ema(c, p.slow); rsi = Indicators.rsi(c, 14); atr = Indicators.atr(s, 14);
        double[] hi = new double[n]; for (int i = 0; i < n; i++) hi[i] = s.adjHigh(i);
        hi20 = Indicators.priorHigh(hi, 20);
        // market filter: Bitcoin above its slow EMA on the same bar (or the latest Bitcoin bar before it)
        regime = new boolean[n]; Arrays.fill(regime, true);
        hasMarket = p.btcFilter && btc != null && !s.symbol().equals("BTC-USD") && btc.size() > p.slow;
        if (hasMarket) {
            double[] be = Indicators.ema(btc.close(), p.slow); int j = 0;
            for (int i = 0; i < n; i++) {
                String d = s.dates().get(i);
                while (j + 1 < btc.size() && btc.dates().get(j + 1).compareTo(d) <= 0) j++;
                regime[i] = btc.dates().get(j).compareTo(d) <= 0 && !Double.isNaN(be[j]) && btc.close()[j] > be[j];
            }
        }
        held = new boolean[n]; stop = new double[n]; Arrays.fill(stop, Double.NaN);
        start = Math.min(n - 1, p.slow + 20);
        boolean in = false; int ei = -1; double hh = 0, st = Double.NaN;
        for (int i = Math.max(1, start); i < n; i++) {
            if (in) {
                String out = null;
                if (!Double.isNaN(st) && c[i] < st) out = "Closed below the trailing stop at " + Structure.fmt(st) + ".";
                else if (fast[i - 1] >= slow[i - 1] && fast[i] < slow[i]) out = "EMA " + p.fast + " crossed below EMA " + p.slow + ": trend turned down.";
                if (out != null) { in = false; signals.add(new Signal(i, false, c[i], out)); trades.add(new Trade(ei, i, c[ei], c[i], false)); }
                else { hh = Math.max(hh, c[i]); if (!Double.isNaN(atr[i])) st = Double.isNaN(st) ? hh - p.atrMult * atr[i] : Math.max(st, hh - p.atrMult * atr[i]); stop[i] = st; }
            } else {
                String trig = trigger(i);
                if (trig != null && setupOk(i)) {
                    in = true; ei = i; hh = c[i]; st = Double.isNaN(atr[i]) ? Double.NaN : c[i] - p.atrMult * atr[i]; stop[i] = st;
                    signals.add(new Signal(i, true, c[i], trig));
                }
            }
            held[i] = in;
        }
        if (in) trades.add(new Trade(ei, n - 1, c[ei], c[n - 1], true));

        // results over the reported window; holdings above come from the whole history
        from = Math.max(start, n - REPORT_BARS);
        for (Trade t : trades) if (t.in() >= from) recent.add(t);
        double eq = 1, peak = 1, dd = 0; int wins = 0;
        for (Trade t : recent) {
            for (int i = t.in(); i <= t.out(); i++) { double v = eq * c[i] / c[t.in()]; peak = Math.max(peak, v); dd = Math.min(dd, v / peak - 1); }
            double r = t.ret(p.fee); eq *= 1 + r; peak = Math.max(peak, eq); if (r > 0) wins++;
        }
        total = eq - 1; buyHold = c[n - 1] / c[from] - 1; winRate = recent.isEmpty() ? Double.NaN : (double) wins / recent.size(); maxDd = dd;

        // today's call and the checklist behind it
        int L = n - 1;
        boolean trend = fast[L] > slow[L] && c[L] > slow[L];
        boolean mom = rsi[L] >= 50 && rsi[L] <= p.rsiMax;
        checks.add(new Check("Trend", trend, "EMA " + p.fast + (fast[L] > slow[L] ? " above " : " below ") + "EMA " + p.slow + ", price " + (c[L] > slow[L] ? "above" : "below") + " EMA " + p.slow));
        checks.add(new Check("Momentum", mom, "RSI " + Math.round(rsi[L]) + (rsi[L] > p.rsiMax ? ", above the " + Math.round(p.rsiMax) + " ceiling" : rsi[L] < 50 ? ", below 50" : ", between 50 and " + Math.round(p.rsiMax))));
        checks.add(new Check("Market filter", regime[L], !p.btcFilter ? "Off in settings" : s.symbol().equals("BTC-USD") ? "Bitcoin itself; no filter needed" : !hasMarket ? "No Bitcoin prices yet" : regime[L] ? "Bitcoin is above its " + p.slow + " EMA" : "Bitcoin is below its " + p.slow + " EMA: stand aside"));
        checks.add(new Check("Above fast EMA", c[L] > fast[L], "Price " + (c[L] > fast[L] ? "above" : "below") + " EMA " + p.fast));
        Signal last = signals.isEmpty() ? null : signals.get(signals.size() - 1);
        if (last != null && last.i() == L) { call = last.buy() ? Call.BUY : Call.SELL; why = last.why(); }
        else if (held[L]) { call = Call.HOLD; int k = L; while (k > 0 && held[k - 1]) k--; why = "In a trade since " + s.dates().get(k) + String.format(Locale.US, " (%+.1f%%). Trailing stop %s, %.1f%% below price.", (c[L] / c[k] - 1) * 100, Structure.fmt(stop[L]), (1 - stop[L] / c[L]) * 100); }
        else {
            call = Call.WAIT;
            if (!trend) why = "No uptrend: wait for EMA " + p.fast + " to cross above EMA " + p.slow + ".";
            else if (!regime[L]) why = "Uptrend, but Bitcoin is below its " + p.slow + " EMA, so the market filter says wait.";
            else if (rsi[L] > p.rsiMax) why = "Uptrend, but RSI " + Math.round(rsi[L]) + " is stretched. Wait for a pullback and a close back above EMA " + p.fast + ".";
            else if (rsi[L] < 50) why = "Uptrend, but momentum is soft (RSI " + Math.round(rsi[L]) + "). Wait for RSI back above 50.";
            else why = "Setup is in place; waiting for a trigger: a close above the 20-bar high (" + Structure.fmt(hi20[L]) + ") or back above EMA " + p.fast + " after a dip.";
        }
    }
    private boolean setupOk(int i) {
        return regime[i] && fast[i] > slow[i] && c[i] > slow[i] && !Double.isNaN(rsi[i]) && rsi[i] >= 50 && rsi[i] <= p.rsiMax;
    }
    private String trigger(int i) {
        if (Double.isNaN(fast[i - 1]) || Double.isNaN(slow[i - 1])) return null;
        if (fast[i - 1] <= slow[i - 1] && fast[i] > slow[i]) return "EMA " + p.fast + " crossed above EMA " + p.slow + " with momentum (RSI " + Math.round(rsi[i]) + ").";
        if (!Double.isNaN(hi20[i]) && c[i] > hi20[i] && c[i - 1] <= hi20[i - 1]) return "Broke out above the 20-bar high of " + Structure.fmt(hi20[i]) + " in an uptrend.";
        if (c[i - 1] < fast[i - 1] && c[i] > fast[i]) return "Reclaimed EMA " + p.fast + " after a pullback in an uptrend.";
        return null;
    }
    /** How many of the four buy conditions hold on the latest bar. */
    public int setupCount() { int k = 0; for (Check x : checks) if (x.ok()) k++; return k; }
    public static CryptoStrategy run(PriceSeries s, PriceSeries btc, CryptoParams p) { return new CryptoStrategy(s, btc, p); }
}
