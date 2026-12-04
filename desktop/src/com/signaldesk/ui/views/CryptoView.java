package com.signaldesk.ui.views;

import com.signaldesk.calc.Fmt;
import com.signaldesk.model.BotRun;
import com.signaldesk.model.CryptoParams;
import com.signaldesk.signals.*;
import com.signaldesk.store.PriceStore;
import com.signaldesk.store.Universe;
import com.signaldesk.ui.*;
import java.awt.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Crypto: the Crypto Trend strategy run on every major coin, with buy and sell signals, a market filter from
 * Bitcoin, a chart with markers and the trailing stop, the signal history and backtest, and settings.
 */
public final class CryptoView extends View {
    private static String sel = "BTC-USD";
    private static final Timeframe[] TFS = {Timeframe.H1, Timeframe.H4, Timeframe.D1};
    private final Map<String, PriceSeries> data = new HashMap<>();
    private final Map<String, String> failed = new HashMap<>();
    private final Slot regime = new Slot(), board = new Slot(), detail = new Slot(), history = new Slot(), settings = new Slot(), tfSlot = new Slot(), status = new Slot();
    private PriceChart chart;
    private int pending;
    private Instant loaded;

    public CryptoView(MainFrame app, String arg) { super(app); if (arg != null) sel = PriceStore.clean(arg); }
    private CryptoParams P() { return s().crypto; }
    private Timeframe tf() { return Timeframe.of(P().tf); }

    private void addAlert(String sym) {
        com.signaldesk.model.Alert a = null;
        for (com.signaldesk.model.Alert x : s().alerts) if (x.kind == com.signaldesk.model.Alert.Kind.CRYPTO && x.symbol.equals(sym) && x.tf.equals(tf().label)) a = x;
        if (a == null) { a = com.signaldesk.model.Alert.crypto(sym, tf().label); a.created = java.time.LocalDate.now().toString(); s().alerts.add(0, a); }
        a.on = true; a.seen.clear();
        app.alertRunner().check(a, app::saveSoon);
        app.changed(); drawDetail();
        app.toast(sym.equals(com.signaldesk.model.Alert.ALL_COINS) ? "You'll be told about new Crypto Trend signals on every coin (" + tf().label + ")." : "You'll be told about new " + sym + " signals (" + tf().label + ").", null);
    }
    private List<String> coins() {
        LinkedHashSet<String> l = new LinkedHashSet<>(Universe.find("crypto").symbols());
        for (String w : s().watchlist) if (app.prices().type(w) == AssetType.CRYPTO || w.endsWith("-USD")) l.add(w);
        return new ArrayList<>(l);
    }

    @Override public JComponent build() {
        Ui.VBox root = new Ui.VBox(18);
        Ui.HBox right = new Ui.HBox(10); right.add(status); right.add(tfSlot); right.add(Help.q(app, "crypto-strategy"));
        right.add(Ui.btn("Update", () -> load(true)));
        root.add(Kit.head("Crypto · 24/7 markets", "Crypto", "Buy and sell signals for the major coins from the Crypto Trend strategy: trend plus momentum, a Bitcoin market filter, and a trailing stop sized to each coin's volatility.", right));
        root.add(regime);
        root.add(board);
        chart = new PriceChart(i -> {});
        chart.mainHeight(340); chart.legendValues(true); chart.type(PriceChart.Type.CANDLE);
        chart.indicators(new LinkedHashSet<>(List.of(PriceChart.SIGNALS, PriceChart.VOLUME, PriceChart.RSI)));
        chart.range(180);
        root.add(detail);
        root.add(history);
        root.add(settings);
        root.add(Ui.hint("Crypto is extremely volatile and trades around the clock; coins can fall 50% or more and some go to zero. These signals are rules applied to price history for learning and practice, not financial advice."));
        drawTf(); drawSettings();
        load(false);
        return root;
    }

    // ------------------------------------------------------------------ data
    private void drawTf() {
        int cur = Arrays.asList(TFS).indexOf(tf());
        tfSlot.set(Ui.seg(new String[]{"1H", "4H", "1D"}, Math.max(0, cur), i -> { P().tf = TFS[i].label; app.changed(); drawTf(); data.clear(); load(false); }));
    }
    private void load(boolean force) {
        List<String> cs = coins(); Timeframe tf = tf();
        pending = cs.size(); failed.clear(); drawStatus();
        for (String c : cs) {
            app.priceService().bars(c, tf, force, s -> { if (tf != tf()) return; data.put(c, s); done(); },
                ex -> { if (tf != tf()) return; failed.put(c, PriceService.explain(ex)); done(); });
        }
    }
    private void done() {
        pending = Math.max(0, pending - 1);
        if (pending == 0) { loaded = Instant.now(); }
        if (pending == 0 || pending % 4 == 0) redraw();
        drawStatus();
    }
    private void drawStatus() {
        Theme t = Theme.T;
        status.set(Ui.text(pending > 0 ? "Loading " + pending + " coins…" : loaded == null ? "" : "Updated " + ResearchView.ago(loaded), Theme.body(12.5f), pending > 0 ? t.accent : t.muted));
    }
    @Override public void refresh() { redraw(); }

    private final Map<String, CryptoStrategy> runs = new HashMap<>();
    private CryptoStrategy run(String c) {
        PriceSeries s = data.get(c); if (s == null || s.size() < P().slow + 30) return null;
        return CryptoStrategy.run(s, data.get("BTC-USD"), P());
    }
    private void redraw() {
        runs.clear();
        for (String c : coins()) { CryptoStrategy r = run(c); if (r != null) runs.put(c, r); }
        drawRegime(); drawBoard(); drawDetail(); drawHistory();
    }

    // ------------------------------------------------------------------ market filter banner
    private void drawRegime() {
        Theme t = Theme.T; PriceSeries b = data.get("BTC-USD");
        if (b == null || b.size() <= P().slow) { regime.set(new JLabel()); return; }
        double[] e = Indicators.ema(b.close(), P().slow); int L = b.size() - 1; boolean up = b.close()[L] > e[L];
        Ui.Card c = new Ui.Card(4).fill(up ? t.buyBg : t.sellBg); c.setBorder(new EmptyBorder(12, 16, 12, 16));
        Ui.HBox h = new Ui.HBox(10);
        h.add(Ui.pill(up ? "RISK ON" : "RISK OFF", up ? Ui.Tone.POS : Ui.Tone.NEG));
        String txt = up ? "Bitcoin is above its " + P().slow + "-bar EMA on " + tf().label + " bars (" + WorkspaceView.fmtPx(b.close()[L]) + " vs " + WorkspaceView.fmtPx(e[L]) + "). The market filter allows new buys."
                        : "Bitcoin is below its " + P().slow + "-bar EMA on " + tf().label + " bars (" + WorkspaceView.fmtPx(b.close()[L]) + " vs " + WorkspaceView.fmtPx(e[L]) + "). The market filter blocks new buys in other coins; open trades still follow their stops.";
        if (!P().btcFilter) txt = "Market filter is off in the settings below, so coins are judged on their own charts. " + (up ? "Bitcoin is above" : "Bitcoin is below") + " its " + P().slow + "-bar EMA.";
        JTextArea p = Ui.para(txt, Theme.body(13.5f), t.ink); p.putClientProperty("maxw", 1000); h.grow(p);
        h.add(Help.q(app, "crypto-filter"));
        c.add(h);
        regime.set(c);
    }

    // ------------------------------------------------------------------ signal board
    private void drawBoard() {
        Theme t = Theme.T;
        Ui.Card c = Kit.card("Signals on " + tf().label + " bars", Ui.text("Click a coin for its chart, signals and backtest", Theme.body(12.5f), t.muted));
        Kit.Grid g = new Kit.Grid(new String[]{"Coin", "Price", tf() == Timeframe.D1 ? "Day" : "24h", "7 days", "30 days", "Signal", "Since", "Setup", "Stop", "Backtest vs hold"},
            new int[]{-120, 92, 58, 60, 62, 52, 96, 52, 138, 120}, "_rrrr___rr");
        int buys = 0, sells = 0;
        for (String coin : coins()) {
            CryptoStrategy r = runs.get(coin); PriceSeries s = data.get(coin);
            boolean on = coin.equals(sel);
            JComponent name = coinCell(coin, on);
            if (r == null || s == null) {
                g.row(() -> select(coin), name, Ui.mono("—", 13f, t.muted), null, null, null, null,
                    Ui.text(failed.containsKey(coin) ? "No prices" : pending > 0 ? "Loading…" : "Too few bars", Theme.body(12f), t.muted), null, null, null);
                continue;
            }
            int L = r.n - 1; double px = r.c[L];
            if (r.call == CryptoStrategy.Call.BUY) buys++; if (r.call == CryptoStrategy.Call.SELL) sells++;
            CryptoStrategy.Signal last = r.signals.isEmpty() ? null : r.signals.get(r.signals.size() - 1);
            String since = last == null ? "—" : shortDate(r.s.dates().get(last.i()));
            JLabel sinceL = Ui.text(since, Theme.mono(12f), t.muted); if (last != null) sinceL.setToolTipText((last.buy() ? "Bought: " : "Sold: ") + last.why());
            String stopTxt = r.held[L] && !Double.isNaN(r.stop[L]) ? WorkspaceView.fmtPx(r.stop[L]) + String.format(Locale.US, " (−%.1f%%)", (1 - r.stop[L] / px) * 100) : "—";
            JComponent pill = callPill(r.call); pill.setToolTipText(r.why);
            g.row(() -> select(coin), name, Ui.mono(WorkspaceView.fmtPx(px), 13f, t.ink), Kit.pct(change(r, 1), 1, 12.5f), Kit.pct(change(r, 7), 1, 12.5f), Kit.pct(change(r, 30), 1, 12.5f),
                pill, sinceL, setupDots(r), Ui.mono(stopTxt, 12f, r.held[L] ? t.ink : t.muted),
                bt(r));
        }
        c.add(g);
        c.add(Ui.hint("Signal: Buy or Sell fired on the latest bar; Hold means a trade is open; Wait means no trade. Setup counts the four buy conditions met right now. Stop is the trailing stop for open trades. Backtest is the strategy against holding, after fees."
            + (buys + sells > 0 ? "  New on the latest bar: " + buys + " buy, " + sells + " sell." : "")));
        board.set(c);
    }
    private static String shortDate(String d) { return d.length() > 10 ? com.signaldesk.calc.Dates.dayShort(d.substring(0, 10)) + " " + d.substring(11) : com.signaldesk.calc.Dates.dayShort(d); }
    private JComponent coinCell(String coin, boolean on) {
        Theme t = Theme.T; Ui.VBox v = new Ui.VBox(1);
        v.add(Ui.text(coin.replace("-USD", ""), on ? Theme.monoBold(13.5f) : Theme.monoBold(13f), on ? t.accent : t.ink), false);
        String nm = app.prices().name(coin);
        JLabel n = Ui.text(nm.isBlank() ? coin : nm.replace(" USD", ""), Theme.body(11.5f), t.muted); n.setPreferredSize(new Dimension(10, n.getPreferredSize().height)); v.add(n, true);
        return v;
    }
    /** Change over a number of days, using the bar on or before that time. */
    private double change(CryptoStrategy r, int days) {
        String last = r.s.lastDate(); java.time.LocalDateTime d = last.length() > 10 ? java.time.LocalDateTime.parse(last.replace(' ', 'T')) : java.time.LocalDate.parse(last).atStartOfDay();
        d = d.minusDays(days);
        String key = last.length() > 10 ? d.toLocalDate() + " " + String.format("%02d:%02d", d.getHour(), d.getMinute()) : d.toLocalDate().toString();
        int i = r.n - 1; while (i > 0 && r.s.dates().get(i).compareTo(key) > 0) i--;
        if (r.s.dates().get(i).compareTo(key) > 0) return Double.NaN;
        return r.c[r.n - 1] / r.c[i] - 1;
    }
    static JComponent callPill(CryptoStrategy.Call c) {
        return switch (c) { case BUY -> Ui.pill("BUY", Ui.Tone.POS); case SELL -> Ui.pill("SELL", Ui.Tone.NEG); case HOLD -> Ui.pill("Hold", Ui.Tone.ACC); case WAIT -> Ui.pill("Wait", Ui.Tone.NEU); };
    }
    private JComponent setupDots(CryptoStrategy r) {
        Theme t = Theme.T; int k = r.setupCount();
        JComponent d = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Ui.aa(g);
                for (int i = 0; i < 4; i++) { g2.setColor(i < k ? (k == 4 ? t.buy : t.accent) : Theme.alpha(t.muted, .3)); g2.fillOval(i * 11, 4, 8, 8); }
                g2.dispose();
            }
        };
        d.setPreferredSize(new Dimension(44, 16));
        StringBuilder tip = new StringBuilder("<html>"); for (CryptoStrategy.Check x : r.checks) tip.append(x.ok() ? "✓ " : "✗ ").append(x.name()).append(": ").append(x.detail()).append("<br>");
        d.setToolTipText(tip.toString());
        return d;
    }
    private JComponent bt(CryptoStrategy r) {
        Theme t = Theme.T; Ui.HBox h = new Ui.HBox(4);
        JLabel a = Ui.mono(Kit.signedPct(r.total, 0), 12.5f, Kit.signColor(r.total));
        a.setToolTipText(String.format(Locale.US, "Strategy %+.0f%% vs holding %+.0f%% since %s, %d trades", r.total * 100, r.buyHold * 100, r.s.dates().get(r.from), r.recent.size()));
        h.add(a); h.add(Ui.text("vs " + Kit.signedPct(r.buyHold, 0), Theme.mono(11.5f), t.muted));
        return h;
    }
    private void select(String coin) { sel = coin; drawBoard(); drawDetail(); drawHistory(); }

    // ------------------------------------------------------------------ selected coin
    private void drawDetail() {
        Theme t = Theme.T; CryptoStrategy r = runs.get(sel);
        if (r == null) { detail.set(pending > 0 ? Kit.empty("Loading " + sel + "…") : new JLabel()); return; }
        int L = r.n - 1;
        // chart
        Ui.Card cc = new Ui.Card(10); cc.setBorder(new EmptyBorder(14, 16, 12, 16));
        Ui.HBox top = new Ui.HBox(14);
        top.add(Ui.text(sel.replace("-USD", ""), Theme.display(24f), t.ink));
        double ch = change(r, 1);
        top.add(Ui.mono(WorkspaceView.fmtPx(r.c[L]), 20f, ch >= 0 ? t.buy : t.sell)); top.add(Kit.pct(ch, 2, 13f));
        top.glue();
        PriceChart.Type[] ty = PriceChart.Type.values();
        top.add(Ui.seg(new String[]{"Line", "Candles", "OHLC"}, Arrays.asList(ty).indexOf(chart.type()), i -> { chart.type(ty[i]); drawDetail(); }));
        cc.add(top, false);
        chart.set(r.s, null, 0, s().sig);
        chart.custom(List.of(new PriceChart.Line(r.fast, PriceChart.emaColor(20), "EMA " + P().fast, false), new PriceChart.Line(r.slow, PriceChart.emaColor(50), "EMA " + P().slow, false),
            new PriceChart.Line(r.stop, t.warn, "Trailing stop", true)), r.held, marks(r));
        cc.add(chart);
        cc.add(Ui.hint(tf().describe() + " · " + r.signals.size() + " signals on the last " + String.format(Locale.US, "%,d", r.n) + " bars · shaded areas are open trades · scroll to zoom"));

        // signal card
        Ui.Card sc = Kit.card("Signal now", Help.q(app, "crypto-strategy"));
        Ui.HBox big = new Ui.HBox(10); JComponent pill = callPill(r.call); big.add(pill);
        big.add(Ui.text(switch (r.call) { case BUY -> "Buy signal"; case SELL -> "Sell signal"; case HOLD -> "Holding"; case WAIT -> "Waiting"; }, Theme.display(20f), t.ink));
        sc.add(big, false);
        JTextArea why = Ui.para(r.why, Theme.body(13.5f), t.ink); why.putClientProperty("maxw", 300); sc.add(why);
        sc.add(Ui.caps("Buy conditions (" + r.setupCount() + " of 4)"), false);
        for (CryptoStrategy.Check x : r.checks) {
            Ui.HBox h = new Ui.HBox(8);
            h.add(Ui.text(x.ok() ? "✓" : "✗", Theme.monoBold(13f), x.ok() ? t.buy : t.sell));
            Ui.VBox v = new Ui.VBox(0); v.add(Ui.text(x.name(), Theme.semibold(12.5f), t.ink), false);
            JTextArea d = Ui.para(x.detail(), Theme.body(12f), t.muted); d.putClientProperty("maxw", 270); v.add(d);
            h.grow(v); sc.add(h);
        }
        if (r.held[L] && !Double.isNaN(r.stop[L])) {
            sc.add(Ui.text(String.format(Locale.US, "Trailing stop %s · %.1f%% below price", WorkspaceView.fmtPx(r.stop[L]), (1 - r.stop[L] / r.c[L]) * 100), Theme.semibold(13f), t.warn), false);
        }
        Ui.HBox acts = new Ui.HBox(8);
        acts.add(Ui.small("Practice trade", () -> app.trade(sel)));
        acts.add(Ui.small("Workspace", () -> app.workspace(sel)));
        sc.add(acts, false);
        // auto-trade
        JTextField amt = Ui.field("2500", 6); amt.setFont(Theme.mono(13f)); amt.setHorizontalAlignment(JTextField.RIGHT); amt.setPreferredSize(new Dimension(80, 30));
        BotRun existing = null; for (BotRun x : s().botRuns) if (x.bot.equals("crypto") && x.symbol.equals(sel) && x.tf.equals(tf().label)) existing = x;
        Ui.VBox au = new Ui.VBox(6);
        au.add(Help.label(app, Ui.caps("Auto-trade in practice"), "ws-bot-auto"), false);
        if (existing != null && existing.on) {
            BotRun ex = existing;
            au.add(Ui.para("Crypto Trend is trading " + sel + " on " + tf().label + " bars with " + Fmt.money(ex.dollars) + " per trade" + (ex.shares > 0 ? "; it holds " + PracticeView.fmtSh(ex.shares) + " coins." : ".") + (ex.status.isBlank() ? "" : " " + ex.status), Theme.body(12.5f), t.ink));
            au.add(Ui.small("Stop auto-trading", () -> { ex.on = false; app.changed(); drawDetail(); }), false);
        } else {
            Ui.HBox row = new Ui.HBox(6); row.add(Ui.text("$", Theme.mono(13f), t.muted)); row.add(amt); row.add(Ui.text("per trade", Theme.body(12f), t.muted));
            BotRun ex = existing;
            row.add(Ui.primary("Switch on", () -> {
                Double d = Ui.parse(amt.getText()); if (d == null || d < 10) { app.toast("Enter at least $10.", null); return; }
                BotRun br = ex != null ? ex : new BotRun();
                br.bot = "crypto"; br.symbol = sel; br.tf = tf().label; br.dollars = d; br.on = true; if (br.started.isBlank()) br.started = java.time.LocalDate.now().toString();
                if (ex == null) s().botRuns.add(br);
                app.bots().evaluate(br, data.get(sel), tf(), data.get("BTC-USD")); app.changed(); drawDetail();
                app.toast("Crypto Trend will trade " + sel + " in your practice portfolio on the next fresh signal.", null);
            }));
            au.add(row, false);
            au.add(Ui.hint("Buys on the next fresh buy signal and sells on the sell signal, once per finished bar, while Signal Desk is open. Practice money only."));
        }
        sc.add(au);
        // notifications
        com.signaldesk.model.Alert mine = null, every = null;
        for (com.signaldesk.model.Alert a : s().alerts) if (a.on && a.kind == com.signaldesk.model.Alert.Kind.CRYPTO && a.tf.equals(tf().label)) {
            if (a.symbol.equals(sel)) mine = a; else if (a.symbol.equals(com.signaldesk.model.Alert.ALL_COINS)) every = a; }
        Ui.VBox nt = new Ui.VBox(6);
        nt.add(Help.label(app, Ui.caps("Notify me"), "alerts"), false);
        if (mine != null || every != null) {
            com.signaldesk.model.Alert m = mine != null ? mine : every;
            nt.add(Ui.para("You'll get a notice when Crypto Trend gives a new buy or sell on " + (mine != null ? sel : "any coin") + " on " + tf().label + " bars.", Theme.body(12.5f), t.ink));
            nt.add(Ui.small("Stop notifying", () -> { m.on = false; app.changed(); drawDetail(); }), false);
        } else {
            Ui.HBox nr = new Ui.HBox(8);
            nr.add(Ui.small("Notify me on " + sel + " signals", () -> addAlert(sel)));
            nr.add(Ui.small("On every coin", () -> addAlert(com.signaldesk.model.Alert.ALL_COINS)));
            nt.add(nr, false);
            nt.add(Ui.hint("A desktop notification when a finished " + tf().label + " bar brings a new signal, on any page, while Signal Desk is open."));
        }
        sc.add(nt);

        JPanel row = new JPanel(new BorderLayout(14, 0)); row.setOpaque(false);
        row.add(cc, BorderLayout.CENTER);
        JPanel side = new JPanel(new BorderLayout()); side.setOpaque(false); side.setPreferredSize(new Dimension(340, 10)); side.add(sc, BorderLayout.NORTH);
        row.add(side, BorderLayout.EAST);
        detail.set(row);
    }
    private static List<int[]> marks(CryptoStrategy r) { List<int[]> m = new ArrayList<>(); for (CryptoStrategy.Signal x : r.signals) m.add(new int[]{x.i(), x.buy() ? 1 : 0}); return m; }

    private void drawHistory() {
        Theme t = Theme.T; CryptoStrategy r = runs.get(sel);
        if (r == null) { history.set(new JLabel()); return; }
        Ui.Card k = Kit.card("Backtest: " + sel + " on " + tf().label + " bars", Help.q(app, "crypto-backtest"));
        k.add(Ui.kpis(new Ui.Kpi("Strategy", Kit.signedPct(r.total, 1), Kit.signColor(r.total), r.recent.size() + " trades, after " + Fmt.pctu(P().fee, 1) + " fees each way"),
            new Ui.Kpi("Buy & hold", Kit.signedPct(r.buyHold, 1), Kit.signColor(r.buyHold), "same period"),
            new Ui.Kpi("Win rate", Double.isNaN(r.winRate) ? "—" : Fmt.pctu(r.winRate), "of trades"),
            new Ui.Kpi("Worst drop", Kit.signedPct(r.maxDd, 1), Kit.signColor(r.maxDd), "while in trades"),
            new Ui.Kpi("Time in market", Fmt.pctu(exposure(r)), "of bars")));
        k.add(Ui.hint(r.s.dates().get(r.from) + " to " + r.s.lastDate() + ". Fills at each signal bar's close. Past results don't predict future ones, and crypto regimes change fast."));
        Ui.Card h = Kit.card("Signal history", Ui.muted(r.signals.size() + " signals, newest first"));
        if (r.signals.isEmpty()) h.add(Kit.empty("No signals on these bars yet."));
        else {
            Kit.Grid g = new Kit.Grid(new String[]{"When", "Signal", "Price", "Why", "Trade result"}, new int[]{120, 50, 96, -300, 110}, "__r_r");
            for (int i = r.signals.size() - 1; i >= Math.max(0, r.signals.size() - 12); i--) {
                CryptoStrategy.Signal x = r.signals.get(i);
                String res = "";
                Color rc = t.muted;
                if (!x.buy()) { CryptoStrategy.Trade tr = tradeFor(r, x.i()); if (tr != null) { double rr = tr.ret(P().fee); res = Kit.signedPct(rr, 1); rc = Kit.signColor(rr); } }
                else if (r.held[r.n - 1] && i == r.signals.size() - 1) { double rr = r.c[r.n - 1] / x.price() - 1; res = Kit.signedPct(rr, 1) + " open"; rc = t.accent; }
                JLabel why = Ui.text(x.why(), Theme.body(12.5f), t.ink); why.setToolTipText(x.why());
                g.row(null, Ui.text(r.s.dates().get(x.i()), Theme.mono(12f), t.ink), Ui.pill(x.buy() ? "Buy" : "Sell", x.buy() ? Ui.Tone.POS : Ui.Tone.NEG),
                    Ui.mono(WorkspaceView.fmtPx(x.price()), 12.5f, t.ink), why, Ui.mono(res, 12.5f, rc));
            }
            h.add(g);
        }
        Ui.VBox v = new Ui.VBox(18); v.add(k); v.add(h);
        history.set(v);
    }
    private static CryptoStrategy.Trade tradeFor(CryptoStrategy r, int exitBar) { for (CryptoStrategy.Trade t : r.trades) if (t.out() == exitBar && !t.open()) return t; return null; }
    private static double exposure(CryptoStrategy r) { int k = 0; for (int i = r.from; i < r.n; i++) if (r.held[i]) k++; return (double) k / Math.max(1, r.n - r.from); }

    // ------------------------------------------------------------------ settings
    private void drawSettings() {
        Theme t = Theme.T; CryptoParams p = P();
        Ui.Card c = Kit.card("Strategy settings", Ui.link("Reset to defaults", () -> { s().crypto = new CryptoParams(); s().crypto.tf = p.tf; app.changed(); drawSettings(); redraw(); }));
        JPanel g = new JPanel(new GridLayout(1, 0, 18, 0)); g.setOpaque(false);
        g.add(num("Fast EMA", p.fast, v -> p.fast = (int) Math.round(v)));
        g.add(num("Slow EMA", p.slow, v -> p.slow = (int) Math.round(v)));
        g.add(num("Stop (× ATR)", p.atrMult, v -> p.atrMult = v));
        g.add(num("RSI ceiling", p.rsiMax, v -> p.rsiMax = v));
        g.add(num("Fee per side %", p.fee * 100, v -> p.fee = v / 100));
        c.add(g);
        JCheckBox f = new JCheckBox("Market filter: only buy other coins while Bitcoin is above its slow EMA", p.btcFilter);
        f.setOpaque(false); f.setFont(Theme.body(13f)); f.setForeground(t.ink);
        f.addActionListener(e -> { p.btcFilter = f.isSelected(); app.changed(); redraw(); });
        c.add(f, false);
        JTextArea how = Ui.para("Buy when all four conditions hold (fast EMA above slow EMA with price above the slow EMA; RSI between 50 and the ceiling; Bitcoin in an uptrend; price above the fast EMA) and a trigger fires: the fast EMA crosses above the slow one, price closes above its prior 20-bar high, or price closes back above the fast EMA after a dip. Sell when price closes below the trailing stop (the highest close since buying minus the ATR multiple, never lowered) or the fast EMA crosses below the slow one. Settings apply to every coin, the chart and the Crypto Trend bot.", Theme.body(13f), t.muted);
        how.putClientProperty("maxw", 1100); c.add(how);
        settings.set(c);
    }
    private JComponent num(String label, double v, java.util.function.DoubleConsumer set) {
        Theme t = Theme.T;
        JTextField f = Ui.field(Ui.fmtNum(v, v == Math.rint(v) ? 0 : 2), 5); f.setFont(Theme.mono(13.5f)); f.setHorizontalAlignment(JTextField.RIGHT);
        javax.swing.Timer debounce = new javax.swing.Timer(600, e -> { redraw(); });
        debounce.setRepeats(false);
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            void ch() { Double x = Ui.parse(f.getText()); f.setForeground(x == null ? t.sell : t.ink); if (x != null) { set.accept(x); P().fix(); app.changed(); debounce.restart(); } }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { ch(); }
        });
        return Ui.labeled(label, f);
    }
}
