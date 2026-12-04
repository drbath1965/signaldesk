package com.signaldesk.ui;

import com.signaldesk.model.Alert;
import com.signaldesk.model.Notice;
import com.signaldesk.signals.*;
import com.signaldesk.store.UiPrefs;
import com.signaldesk.store.Universe;
import java.awt.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Checks every alert that's switched on about once a minute while Signal Desk is open, on whatever page you're on,
 * and announces the ones that go off: a desktop notification, a message at the bottom of the window, an optional
 * sound, and an entry in the Alerts inbox. The rules for each kind of alert are static so they can be tested alone.
 */
public final class AlertRunner {
    private final MainFrame app;
    private final javax.swing.Timer timer;
    private TrayIcon tray;
    private boolean trayTried;
    private Instant lastCheck;

    AlertRunner(MainFrame app) {
        this.app = app;
        timer = new javax.swing.Timer(60_000, e -> checkAll());
        timer.setInitialDelay(12_000);
    }
    void start() { if (!Boolean.getBoolean("signaldesk.offline")) timer.start(); }
    public Instant lastCheck() { return lastCheck; }

    /** The coins a "every coin" crypto alert covers: the Crypto page's list plus crypto on the watchlist. */
    public static List<String> coins(MainFrame app) {
        LinkedHashSet<String> l = new LinkedHashSet<>(Universe.find("crypto").symbols());
        for (String w : app.studio().watchlist) if (app.prices().type(w) == AssetType.CRYPTO || w.endsWith("-USD")) l.add(w);
        return new ArrayList<>(l);
    }

    public void checkAll() {
        lastCheck = Instant.now();
        for (Alert a : new ArrayList<>(app.studio().alerts)) if (a.on) check(a, null);
    }

    /** Checks one alert now; {@code after} runs once its prices are in (or failed). */
    public void check(Alert a, Runnable after) {
        Runnable done = () -> { if (after != null) after.run(); };
        Consumer<Exception> fail = ex -> done.run();
        switch (a.kind) {
            case PRICE -> latest(a.symbol, s -> { fire(evalPrice(a, s.last(), app.prices().name(a.symbol))); done.run(); }, fail);
            case CALL -> latest(a.symbol, s -> {
                SignalEngine.Verdict v = SignalEngine.run(s, app.studio().sig).verdict();
                fire(evalCall(a, v.call().name(), v.why())); done.run(); }, fail);
            case CRYPTO -> {
                Timeframe tf = Timeframe.of(a.tf);
                List<String> cs = a.symbol.equals(Alert.ALL_COINS) ? coins(app) : List.of(a.symbol);
                app.priceService().bars("BTC-USD", tf, false, btc -> {
                    int[] left = {cs.size()};
                    for (String c : cs) app.priceService().bars(c, tf, false, s -> {
                        CryptoStrategy r = s.size() > 60 ? CryptoStrategy.run(s, c.equals("BTC-USD") ? null : btc, app.studio().crypto) : null;
                        if (r != null) fire(evalCrypto(a, c, r));
                        if (--left[0] == 0) done.run();
                    }, ex -> { if (--left[0] == 0) done.run(); });
                }, fail);
            }
            case BOT -> {
                Timeframe tf = Timeframe.of(a.tf); Bots.Bot b = Bots.find(a.bot);
                if (b == null) { done.run(); return; }
                Consumer<PriceSeries> go = btc -> app.priceService().bars(a.symbol, tf, false, s -> {
                    if (s.size() >= 30) { Bots.Ctx x = new Bots.Ctx(s, tf, app.studio().sig); x.market = btc; x.cp = app.studio().crypto;
                        fire(evalBot(a, b.name, b.status(x))); }
                    done.run();
                }, fail);
                if (a.bot.equals("crypto") && !a.symbol.equals("BTC-USD")) app.priceService().bars("BTC-USD", tf, false, go, ex -> go.accept(null));
                else go.accept(null);
            }
        }
    }

    /** Daily prices no more than two minutes old, so price alerts see today's moves. */
    private void latest(String sym, Consumer<PriceSeries> ok, Consumer<Exception> fail) {
        Instant f = app.prices().fetchedAt(sym);
        boolean stale = f == null || Duration.between(f, Instant.now()).toSeconds() > 120;
        app.priceService().fetch(sym, stale ? PriceService.Mode.LATEST : PriceService.Mode.CACHED, ok, fail);
    }

    // ------------------------------------------------------------------ rules
    static String now() { return LocalDateTime.now().withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' '); }
    static String px(double v) { return v >= 1 ? String.format(Locale.US, "$%,.2f", v) : String.format(Locale.US, "$%.4f", v); }
    private static Notice notice(Alert a, String sym, String title, String text, String tone) {
        Notice n = new Notice(); n.time = now(); n.symbol = sym; n.title = title; n.text = text; n.alertId = a.id; n.tf = a.kind == Alert.Kind.PRICE || a.kind == Alert.Kind.CALL ? "" : a.tf; n.tone = tone;
        a.fired++; a.lastFired = n.time;
        return n;
    }

    /** Fires once when the price reaches the level, then switches itself off. */
    public static Notice evalPrice(Alert a, double last, String name) {
        if (!a.on || Double.isNaN(last)) return null;
        a.seen.put("last", String.valueOf(last));
        if (a.above ? last < a.level : last > a.level) return null;
        a.on = false;
        return notice(a, a.symbol, a.symbol + (a.above ? " reached " : " fell to ") + px(a.level),
            (name == null || name.isBlank() ? a.symbol : name) + " is at " + px(last) + (a.above ? ", at or above " : ", at or below ") + "your alert level of " + px(a.level) + ". This alert is now off.", a.above ? "up" : "down");
    }

    /** Fires each time today's call changes (Buy, Sell, Hold, Wait). The first look only records it. */
    public static Notice evalCall(Alert a, String call, String why) {
        String prev = a.seen.put("call", call);
        if (prev == null || prev.equals(call)) return null;
        return notice(a, a.symbol, a.symbol + ": call changed to " + label(call), "Was " + label(prev) + ". " + (why == null ? "" : why), call.equals("BUY") ? "up" : call.equals("SELL") ? "down" : "");
    }
    static String label(String call) { return call.isEmpty() ? call : call.charAt(0) + call.substring(1).toLowerCase(Locale.ROOT); }

    /**
     * Fires when Crypto Trend gives a new buy or sell on a finished bar. The newest bar is still forming
     * (crypto trades around the clock), so only bars before it count. The first look only records the latest signal.
     */
    public static Notice evalCrypto(Alert a, String coin, CryptoStrategy r) {
        CryptoStrategy.Signal last = null;
        for (CryptoStrategy.Signal s : r.signals) if (s.i() <= r.n - 2) last = s;
        String key = last == null ? "none" : r.s.dates().get(last.i()) + (last.buy() ? " buy" : " sell");
        String prev = a.seen.put(coin, key);
        if (prev == null || prev.equals(key) || last == null) return null;
        return notice(a, coin, coin + ": Crypto Trend " + (last.buy() ? "buy" : "sell") + " signal (" + a.tf + ")",
            (last.buy() ? "Buy" : "Sell") + " at " + px(last.price()) + " on the " + r.s.dates().get(last.i()) + " bar. " + last.why(), last.buy() ? "up" : "down");
    }

    /** Fires when the bot turns Ready (a buy signal) or Exit (a sell signal). The first look only records its state. */
    public static Notice evalBot(Alert a, String botName, Bots.Status st) {
        String state = st.state().name();
        String prev = a.seen.put("state", state);
        if (prev == null || prev.equals(state)) return null;
        if (st.state() != Bots.State.READY && st.state() != Bots.State.EXIT) return null;
        return notice(a, a.symbol, botName + " is " + st.state().label + " on " + a.symbol + " (" + a.tf + ")", st.detail(), st.state() == Bots.State.READY ? "up" : "down");
    }

    // ------------------------------------------------------------------ announcing
    private void fire(Notice n) {
        if (n == null) { app.saveSoon(); return; }
        app.studio().notices.add(0, n);
        while (app.studio().notices.size() > Notice.KEEP) app.studio().notices.remove(app.studio().notices.size() - 1);
        app.toast(n.title, null);
        if (UiPrefs.getBool("alerts.sound", true)) Toolkit.getDefaultToolkit().beep();
        if (UiPrefs.getBool("alerts.desktop", true)) desktop(n);
        app.noticesChanged();
    }

    /** True when this computer can show desktop notifications (a system tray, or Notification Center on a Mac). */
    public static boolean desktopSupported() { try { return !GraphicsEnvironment.isHeadless() && SystemTray.isSupported(); } catch (Throwable t) { return false; } }

    private void desktop(Notice n) {
        try {
            if (!trayTried) {
                trayTried = true;
                if (desktopSupported()) {
                    tray = new TrayIcon(app.getIconImages().isEmpty() ? new java.awt.image.BufferedImage(16, 16, 2) : app.getIconImages().get(0), "Signal Desk");
                    tray.setImageAutoSize(true);
                    tray.addActionListener(e -> { app.setState(Frame.NORMAL); app.toFront(); app.alerts(null); });
                    SystemTray.getSystemTray().add(tray);
                }
            }
            if (tray != null) tray.displayMessage(n.title, n.text, n.tone.equals("down") ? TrayIcon.MessageType.WARNING : TrayIcon.MessageType.INFO);
        } catch (Throwable ignored) { tray = null; }
    }
    void stop() { timer.stop(); try { if (tray != null) SystemTray.getSystemTray().remove(tray); } catch (Throwable ignored) {} }
}
