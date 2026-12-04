package com.signaldesk.ui;

import com.signaldesk.model.BotRun;
import com.signaldesk.model.Practice;
import com.signaldesk.signals.*;
import java.util.ArrayList;
import java.util.Locale;

/** Runs bots that are switched on against the practice portfolio, checking each one about once a minute. */
public final class BotRunner {
    private final MainFrame app;
    private final javax.swing.Timer timer;
    BotRunner(MainFrame app) {
        this.app = app;
        timer = new javax.swing.Timer(60_000, e -> checkAll());
        timer.setInitialDelay(8_000);
    }
    void start() { if (!Boolean.getBoolean("signaldesk.offline")) timer.start(); }

    public void checkAll() { for (BotRun r : new ArrayList<>(app.studio().botRuns)) if (r.on) check(r, null); }

    public void check(BotRun r, Runnable after) {
        Timeframe tf = Timeframe.of(r.tf);
        java.util.function.Consumer<PriceSeries> go = btc -> app.priceService().bars(r.symbol, tf, false, s -> { evaluate(r, s, tf, btc); if (after != null) after.run(); },
            ex -> { r.status = "Couldn't get prices: " + PriceService.explain(ex); if (after != null) after.run(); });
        // the Crypto Trend bot's market filter needs Bitcoin on the same timeframe
        if (r.bot.equals("crypto") && !r.symbol.equals("BTC-USD")) app.priceService().bars("BTC-USD", tf, false, go, ex -> go.accept(null));
        else go.accept(null);
    }

    /** Looks at the newest finished bar once and places a practice trade if the bot's position changed. */
    public void evaluate(BotRun r, PriceSeries all, Timeframe tf) { evaluate(r, all, tf, null); }
    public void evaluate(BotRun r, PriceSeries all, Timeframe tf, PriceSeries market) {
        Bots.Bot bot = Bots.find(r.bot);
        if (bot == null || all == null || all.size() < 30) return;
        if (!bot.works(tf)) { r.status = bot.name + " works on " + bot.best + " charts."; return; }
        // the whole history, so each bar's decision never changes as new bars arrive
        PriceSeries s = all;
        Bots.Ctx x = new Bots.Ctx(s, tf, app.studio().sig);
        x.market = market; x.cp = app.studio().crypto;
        int idx = tf.intraday() ? x.n - 2 : x.n - 1;   // intraday's newest bar is still forming
        if (idx < 1) return;
        String bar = s.dates().get(idx);
        boolean[] p = bot.positions(x);
        Practice pr = app.studio().practice;
        double px = s.last();
        boolean changed = false;
        if (!bar.equals(r.lastBar)) {
            boolean first = r.lastBar.isEmpty();
            r.lastBar = bar;
            if (!first) {
                String day = s.lastDate().substring(0, 10), note = bot.name + " (" + tf.label + ")";
                if (p[idx] && !p[idx - 1] && r.shares <= 0) {
                    double sh = Math.floor(Math.min(r.dollars, pr.cash()) / px * 1e6) / 1e6;
                    if (sh * px >= 1) {
                        if (pr.started.isBlank() || day.compareTo(pr.started) < 0) pr.started = day;
                        pr.trades.add(new Practice.Trade(day, r.symbol, true, sh, px, note)); r.shares = sh; changed = true;
                        app.toast(bot.name + " bought " + fmt(sh) + " " + r.symbol + " at " + price(px) + " (practice)", null);
                    } else r.status = "Buy signal, but there isn't enough practice cash.";
                } else if (!p[idx] && r.shares > 0) {
                    Practice.Position pos = pr.positions().get(r.symbol);
                    double sh = pos == null ? 0 : Math.min(pos.shares, r.shares);
                    if (sh > 0) { pr.trades.add(new Practice.Trade(day, r.symbol, false, sh, px, note)); changed = true;
                        app.toast(bot.name + " sold " + fmt(sh) + " " + r.symbol + " at " + price(px) + " (practice)", null); }
                    r.shares = 0;
                }
            }
        }
        if (r.status == null || !r.status.startsWith("Buy signal, but")) r.status = bot.status(x).detail();
        app.changed();
    }
    static String fmt(double s) { return Math.abs(s - Math.rint(s)) < 1e-9 ? String.format(Locale.US, "%,.0f", s) : String.format(Locale.US, "%,.4f", s).replaceAll("0+$", ""); }
    static String price(double v) { return v >= 1 ? String.format(Locale.US, "$%,.2f", v) : String.format(Locale.US, "$%.4f", v); }
}
