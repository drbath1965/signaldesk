package com.signaldesk.ui.views;

import com.signaldesk.calc.Fmt;
import com.signaldesk.model.BotRun;
import com.signaldesk.signals.*;
import com.signaldesk.store.PriceStore;
import com.signaldesk.store.UiPrefs;
import com.signaldesk.ui.*;
import com.signaldesk.ui.PriceService.Analysis;
import java.awt.*;
import java.awt.event.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * One-screen trading workspace: a ticker strip, an instrument list, a chart at any timeframe from 1 minute to
 * 1 week with EMA 20/50/200, a structural read and observations, and strategy bots that can trade the practice portfolio.
 */
public final class WorkspaceView extends View {
    static final int BOT_BARS = 1500;
    private static final String[] STRIP = {"^GSPC", "^IXIC", "^DJI", "BTC-USD", "ETH-USD"};
    private static String sym, tab = "instruments", botId = "trend", query = "";
    private static Timeframe tf;

    private final Slot feed = new Slot(), strip = new Slot(), list = new Slot(), head = new Slot(), readout = new Slot(), struct = new Slot(), obs = new Slot(),
        conveyor = new Slot(), botDetail = new Slot(), tfSeg = new Slot(), typeSeg = new Slot(), status = new Slot(), actions = new Slot(), stats = new Slot();
    private final JLabel updatedLbl = new JLabel(" ");
    private PriceChart chart;
    private PriceSeries bars;
    private Bots.Ctx ctx;
    private final Map<String, Bots.Status> botStatus = new HashMap<>();
    private javax.swing.Timer clock, poll;
    private boolean loading;
    private Instant loadedAt;
    private String error;

    /** Pick the symbol and timeframe the page opens on (used by tests and screenshots). */
    public static void preset(String symbol, String timeframe) { sym = symbol; tf = Timeframe.of(timeframe); }

    public WorkspaceView(MainFrame app, String arg) {
        super(app);
        if (arg != null) sym = PriceStore.clean(arg);
        if (sym == null) sym = app.studio().watchlist.isEmpty() ? "SPY" : app.studio().watchlist.get(0);
        if (tf == null) tf = Timeframe.of(UiPrefs.get("ws.tf", "1D"));
    }

    // ------------------------------------------------------------------ layout
    @Override public JComponent build() {
        Theme t = Theme.T;
        Ui.VBox root = new Ui.VBox(14);
        Ui.HBox top = new Ui.HBox(20);
        Ui.VBox title = new Ui.VBox(2);
        title.add(Ui.caps("Workspace · market observatory"), false);
        title.add(Ui.h1("Workspace"), false);
        title.add(Ui.text("Live market data, price action and structural context. Bots trade only your practice portfolio.", Theme.body(13.5f), t.muted), false);
        top.grow(title);
        top.add(feed);
        root.add(top);
        root.add(strip);

        chart = new PriceChart(i -> drawReadout(i));
        chart.mainHeight(360); chart.legendValues(true);
        chart.indicators(UiPrefs.getSet("ws.ind", Set.of(PriceChart.EMA20, PriceChart.EMA50, PriceChart.EMA200, PriceChart.VOLUME)));
        try { chart.type(PriceChart.Type.valueOf(UiPrefs.get("ws.type", "CANDLE"))); } catch (Exception ignored) {}
        chart.range(150);

        JPanel main = new JPanel(new BorderLayout(14, 0)); main.setOpaque(false);
        main.add(leftPanel(), BorderLayout.WEST);
        main.add(centerPanel(), BorderLayout.CENTER);
        Ui.VBox right = new Ui.VBox(14); right.add(struct); right.add(obs);
        JPanel rw = new JPanel(new BorderLayout()); rw.setOpaque(false); rw.setPreferredSize(new Dimension(290, 10)); rw.add(right, BorderLayout.NORTH);
        main.add(rw, BorderLayout.EAST);
        root.add(main);
        root.add(conveyor);
        root.add(botDetail);
        root.add(Ui.hint("Bots and observations are rules applied to price history, for learning and practice. They are not financial advice, and bots never touch a real account."));

        drawFeed(); drawStrip(); drawList(); drawToolbar(); drawBotsEmpty();
        load(false);
        clock = new javax.swing.Timer(1000, e -> { if (!root.isShowing()) { stop(); return; } tickFeed(); });
        clock.start();
        poll = new javax.swing.Timer(60_000, e -> {
            if (!root.isShowing()) { stop(); return; }
            if (tf.intraday() || loadedAt == null || Duration.between(loadedAt, Instant.now()).toMinutes() >= 5) load(true);
        });
        if (!Boolean.getBoolean("signaldesk.offline")) poll.start();
        return root;
    }
    private void stop() { if (clock != null) clock.stop(); if (poll != null) poll.stop(); }

    @Override public void refresh() { drawFeed(); drawStrip(); drawList(); drawConveyor(); drawBotDetail(); }

    // ------------------------------------------------------------------ data
    private void select(String s) {
        sym = PriceStore.clean(s); bars = null; error = null; drawList(); load(false);
    }
    private void load(boolean force) {
        loading = true; drawStatus();
        String want = sym; Timeframe wtf = tf;
        app.priceService().bars(want, wtf, force, s -> {
            if (!want.equals(sym) || wtf != tf) return;
            loading = false; error = null; loadedAt = Instant.now(); show(s);
        }, ex -> {
            if (!want.equals(sym) || wtf != tf) return;
            loading = false; error = PriceService.explain(ex); drawStatus(); drawFeed();
        });
    }
    private void show(PriceSeries s) {
        bars = s;
        chart.timeframe(tf.label);
        chart.set(s, null, 0, app.studio().sig);
        alertLines(s);
        ctx = new Bots.Ctx(s, tf, app.studio().sig); ctx.cp = app.studio().crypto;
        botStatus.clear();
        for (Bots.Bot b : Bots.ALL) botStatus.put(b.id, b.status(ctx));
        if (app.prices().type(sym) == AssetType.CRYPTO && !sym.equals("BTC-USD")) {
            Bots.Ctx mine = ctx; String want = sym; Timeframe wtf = tf;
            app.priceService().bars("BTC-USD", tf, false, btc -> {
                if (mine != ctx || !want.equals(sym) || wtf != tf) return;
                ctx.market = btc; botStatus.put("crypto", Bots.find("crypto").status(ctx)); drawConveyor(); drawBotDetail();
            }, ex -> {});
        }
        drawHead(); drawReadout(-1); drawStructure(); drawStatus(); drawFeed(); drawList(); drawConveyor(); drawBotDetail();
    }

    // ------------------------------------------------------------------ feed and strip
    private void drawFeed() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card(4); c.setBorder(new EmptyBorder(10, 14, 10, 14));
        boolean offline = Boolean.getBoolean("signaldesk.offline");
        String state; Color col;
        if (offline) { state = "OFFLINE"; col = t.muted; }
        else if (error != null || app.priceService().problem() != null) { state = "DELAYED"; col = t.warn; }
        else if (loadedAt != null) { state = "LIVE"; col = t.buy; }
        else { state = "CONNECTING"; col = t.muted; }
        Ui.HBox h = new Ui.HBox(8); h.add(Ui.dot(col)); h.add(Ui.text("FEED · YAHOO FINANCE", Theme.caps(11.5f), t.ink)); h.add(Ui.text(state, Theme.monoBold(11.5f), col));
        c.add(h, false);
        c.add(Ui.text(app.prices().symbols().size() + " instruments saved · " + tf.label + " bars", Theme.body(12f), t.muted), false);
        updatedLbl.setFont(Theme.body(12f)); updatedLbl.setForeground(t.muted);
        c.add(updatedLbl, false);
        tickFeed();
        feed.set(c);
    }
    private void tickFeed() {
        if (loadedAt == null) { updatedLbl.setText(loading ? "Loading…" : "Not updated yet"); return; }
        long s = Duration.between(loadedAt, Instant.now()).getSeconds();
        updatedLbl.setText("Updated " + (s < 60 ? s + " s ago" : s < 3600 ? (s / 60) + " min ago" : (s / 3600) + " h ago") + (tf.intraday() ? " · refreshes every minute" : ""));
    }
    private void drawStrip() {
        List<JComponent> tiles = new ArrayList<>();
        for (String s : STRIP) tiles.add(tile(s));
        strip.set(Ui.cols(10, tiles.toArray(new JComponent[0])));
    }
    private JComponent tile(String s) {
        Theme t = Theme.T; PriceSeries p = app.prices().get(s); boolean on = s.equals(sym);
        Ui.Card c = new Ui.Card(2) {
            { setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
              addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { select(s); } }); }
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (on) { Graphics2D g2 = Ui.aa(g); g2.setColor(t.accent); g2.setStroke(new BasicStroke(1.5f)); g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 14, 14); g2.dispose(); }
            }
        };
        c.setBorder(new EmptyBorder(10, 14, 10, 14));
        Ui.HBox h = new Ui.HBox(10);
        Ui.VBox l = new Ui.VBox(2);
        if (p == null || p.size() < 2) { l.add(Ui.text(label(s), Theme.semibold(13f), t.ink), false); l.add(Ui.mono("—", 14f, t.muted), false); h.grow(l); c.add(h); return c; }
        double[] x = p.close(); int L = x.length - 1;
        Ui.HBox v = new Ui.HBox(8); v.add(Ui.text(label(s), Theme.semibold(13f), t.ink)); v.add(Kit.pct(x[L] / x[L - 1] - 1, 2, 12f));
        l.add(v, false);
        l.add(Ui.mono(fmtPx(x[L]), 14f, t.ink), false);
        h.grow(l); h.add(Kit.spark(p, 30, 56, 30));
        c.add(h);
        return c;
    }
    static String label(String s) {
        return switch (s) { case "^GSPC" -> "S&P 500"; case "^IXIC" -> "Nasdaq"; case "^DJI" -> "Dow Jones"; case "^RUT" -> "Russell 2000"; default -> s; };
    }
    static String fmtPx(double v) { return v >= 1000 ? String.format(Locale.US, "%,.2f", v) : v >= 1 ? String.format(Locale.US, "%.2f", v) : String.format(Locale.US, "%.4f", v); }

    // ------------------------------------------------------------------ instrument list
    private JComponent leftPanel() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card(10); c.setBorder(new EmptyBorder(12, 12, 12, 12));
        Slot tabs = new Slot();
        Runnable drawTabs = new Runnable() { public void run() {
            String[] k = {"instruments", "watchlist", "ranking"};
            tabs.set(Ui.seg(new String[]{"Instruments", "Watchlist", "Ranking"}, Arrays.asList(k).indexOf(tab), i -> { tab = k[i]; run(); drawList(); }));
        } };
        drawTabs.run();
        c.add(tabs, false);
        JTextField f = Ui.field(query, 14); f.setFont(Theme.body(13f)); f.setToolTipText("Filter the list, or type any ticker and press Enter to open it");
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            void ch() { query = f.getText(); drawList(); }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { ch(); }
        });
        f.addActionListener(e -> { String q = PriceStore.clean(f.getText()); if (!q.isEmpty()) { f.setText(""); select(q); } });
        Ui.HBox sh = new Ui.HBox(6); sh.add(Ui.text("Search", Theme.body(12.5f), t.muted)); sh.grow(f);
        c.add(sh, false);
        JPanel track = new ScrollTrack(); track.add(list);
        JScrollPane sp = new JScrollPane(track, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder()); sp.setOpaque(false); sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.setPreferredSize(new Dimension(270, 600));
        c.add(sp);
        JPanel w = new JPanel(new BorderLayout()); w.setOpaque(false); w.setPreferredSize(new Dimension(290, 10)); w.add(c, BorderLayout.NORTH);
        return w;
    }
    private void drawList() {
        Theme t = Theme.T;
        List<String> syms;
        if (tab.equals("watchlist")) syms = new ArrayList<>(s().watchlist);
        else { syms = new ArrayList<>(app.prices().symbols()); for (String w : s().watchlist) if (!syms.contains(w)) syms.add(w); }
        String q = query.trim().toUpperCase(Locale.ROOT);
        List<Analysis> as = new ArrayList<>(); List<String> none = new ArrayList<>();
        for (String x : syms) {
            if (!q.isEmpty() && !x.contains(q) && !app.prices().name(x).toUpperCase(Locale.ROOT).contains(q)) continue;
            Analysis a = app.priceService().analysis(x);
            if (a == null) none.add(x); else as.add(a);
        }
        if (tab.equals("ranking")) { as.removeIf(a -> a.score() == null); as.sort(Comparator.comparingDouble(a -> -a.score().score())); none.clear(); }
        else as.sort(Comparator.comparing(Analysis::symbol));
        Kit.Grid g = new Kit.Grid(new String[]{"", "Instrument", "Price", tab.equals("ranking") ? "Score" : "Day"}, new int[]{14, -46, 78, tab.equals("ranking") ? 40 : 52}, "__rr");
        for (Analysis a : as) {
            String x = a.symbol(); boolean cur = x.equals(sym);
            JLabel name = Ui.text(x, cur ? Theme.monoBold(12.5f) : Theme.mono(12.5f), cur ? t.accent : t.ink);
            name.setToolTipText(a.name());
            g.row(() -> select(x), star(x), name, Ui.mono(fmtPx(a.stats().last), 12.5f, t.ink),
                tab.equals("ranking") ? Kit.score(a.score(), true) : Kit.pct(a.stats().dayChange, 2, 12.5f));
        }
        for (String x : none) g.row(() -> select(x), star(x), Ui.text(x, Theme.mono(12.5f), x.equals(sym) ? t.accent : t.muted), Ui.mono("—", 12.5f, t.muted), null);
        Ui.VBox v = new Ui.VBox(6); v.setOpaque(false);
        v.add(g);
        if (as.isEmpty() && none.isEmpty()) v.add(Kit.empty(q.isEmpty() ? "Nothing here yet." : "No match. Press Enter to open " + q + "."));
        v.add(Ui.hint(syms.size() + (tab.equals("watchlist") ? " on your watchlist" : " instruments") + ". Click to chart; ☆ adds to the watchlist."));
        list.set(v);
    }
    private JComponent star(String x) {
        boolean on = s().watchlist.contains(x);
        Ui.Btn b = new Ui.Btn(on ? "★" : "☆", Ui.Btn.Kind.LINK, true);
        b.setFont(Theme.body(14f)); b.setForeground(on ? Theme.T.slow : Theme.T.muted);
        b.setToolTipText(on ? "Remove from watchlist" : "Add to watchlist");
        b.addActionListener(e -> { if (on) s().watchlist.remove(x); else s().watchlist.add(x); app.changed(); });
        return b;
    }

    // ------------------------------------------------------------------ chart
    private JComponent centerPanel() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card(10); c.setBorder(new EmptyBorder(14, 16, 12, 16));
        c.add(head, false);
        Ui.HBox tb = new Ui.HBox(8);
        tb.add(tfSeg); tb.add(Help.q(app, "ws-timeframe"));
        c.add(tb, false);
        Ui.HBox tb2 = new Ui.HBox(8);
        tb2.add(typeSeg);
        Ui.Btn ind = Ui.small("Indicators", () -> {});
        ind.addActionListener(e -> indicatorMenu(ind));
        tb2.add(ind);
        tb2.add(Ui.small("Pop out", this::popOut));
        tb2.glue();
        c.add(tb2, false);
        c.add(stats, false);
        c.add(readout, false);
        c.add(chart);
        c.add(status, false);
        return c;
    }
    private void drawToolbar() {
        Timeframe[] all = Timeframe.values(); String[] ls = new String[all.length];
        for (int i = 0; i < all.length; i++) ls[i] = all[i].label;
        tfSeg.set(Ui.seg(ls, tf.ordinal(), i -> { tf = all[i]; UiPrefs.put("ws.tf", tf.label); bars = null; drawToolbar(); chart.range(150); load(false); }));
        PriceChart.Type[] ty = PriceChart.Type.values(); int cur = Arrays.asList(ty).indexOf(chart.type());
        typeSeg.set(Ui.seg(new String[]{"Line", "Candles", "OHLC"}, cur, i -> { chart.type(ty[i]); UiPrefs.put("ws.type", ty[i].name()); drawToolbar(); }));
    }
    private void indicatorMenu(Component at) {
        JPopupMenu m = new JPopupMenu();
        String[][] items = {{PriceChart.EMA20, "EMA 20"}, {PriceChart.EMA50, "EMA 50"}, {PriceChart.EMA200, "EMA 200"}, {PriceChart.BB, "Bollinger Bands"},
            {PriceChart.VOLUME, "Volume"}, {PriceChart.RSI, "RSI"}, {PriceChart.MACD, "MACD"}};
        for (String[] it : items) {
            JCheckBoxMenuItem mi = new JCheckBoxMenuItem(it[1], chart.has(it[0]));
            mi.addActionListener(e -> {
                Set<String> s = new LinkedHashSet<>(UiPrefs.getSet("ws.ind", Set.of(PriceChart.EMA20, PriceChart.EMA50, PriceChart.EMA200, PriceChart.VOLUME)));
                if (mi.isSelected()) s.add(it[0]); else s.remove(it[0]);
                UiPrefs.put("ws.ind", new ArrayList<Object>(s)); chart.indicators(s);
            });
            m.add(mi);
        }
        m.show(at, 0, at.getHeight());
    }
    private void popOut() {
        if (bars == null) return;
        JFrame f = new JFrame(label(sym) + " · " + tf.label + " · Signal Desk");
        PriceChart big = new PriceChart(i -> {});
        big.mainHeight(560); big.legendValues(true); big.indicators(UiPrefs.getSet("ws.ind", Set.of(PriceChart.EMA20, PriceChart.EMA50, PriceChart.EMA200, PriceChart.VOLUME)));
        big.type(chart.type()); big.set(bars, null, 0, s().sig); big.range(chart.view());
        JPanel p = new JPanel(new BorderLayout()); p.setBackground(Theme.T.panel); p.setBorder(new EmptyBorder(14, 14, 14, 14)); p.add(big);
        f.setContentPane(p); f.setSize(1300, 820); f.setLocationRelativeTo(app); f.setVisible(true);
    }
    private void drawHead() {
        Theme t = Theme.T;
        if (bars == null) { head.set(Ui.h2(label(sym))); return; }
        double[] c = bars.close(); int L = c.length - 1;
        double prev = prevClose(), ch = c[L] - prev, pc = ch / prev;
        Ui.HBox h = new Ui.HBox(18);
        Ui.VBox id = new Ui.VBox(1);
        id.add(Ui.text(label(sym), Theme.display(24f), t.ink), false);
        String nm = app.prices().name(sym);
        id.add(Ui.text((nm.isBlank() ? sym : nm) + " · " + app.prices().type(sym).label, Theme.body(12.5f), t.muted), false);
        h.add(id);
        Ui.VBox px = new Ui.VBox(1);
        px.add(Ui.mono(fmtPx(c[L]), 22f, pc >= 0 ? t.buy : t.sell), false);
        px.add(Ui.mono(Kit.signedPct(pc, 2) + "  (" + (ch >= 0 ? "+" : "−") + fmtPx(Math.abs(ch)) + ")", 12.5f, pc >= 0 ? t.buy : t.sell), false);
        h.add(px);
        // last 24 hours for intraday bars, the latest session for daily and weekly
        int a = L; String cut = cutoff();
        while (a > 0 && bars.dates().get(a - 1).compareTo(cut) >= 0) a--;
        double hi = -Double.MAX_VALUE, lo = Double.MAX_VALUE, vol = 0;
        for (int i = a; i <= L; i++) { hi = Math.max(hi, bars.adjHigh(i)); lo = Math.min(lo, bars.adjLow(i)); vol += bars.vol(i); }
        String span = tf.intraday() ? "24h" : tf == Timeframe.W1 ? "Week" : "Day";
        Ui.HBox st = new Ui.HBox(10);
        st.add(stat(span + " high", fmtPx(hi))); st.add(stat(span + " low", fmtPx(lo)));
        if (bars.hasVolume() && vol > 0) st.add(stat("Vol", PriceChart.Fmt2.compactCount(vol)));
        st.glue(); st.add(actions);
        stats.set(st);
        h.glue();
        head.set(h);
        boolean on = s().watchlist.contains(sym);
        Ui.HBox ac = new Ui.HBox(6);
        Ui.Btn w = Ui.small(on ? "★" : "☆", () -> { if (on) s().watchlist.remove(sym); else s().watchlist.add(sym); app.changed(); drawHead(); });
        w.setToolTipText(on ? "On your watchlist. Click to remove." : "Add to watchlist"); w.setForeground(on ? Theme.T.slow : Theme.T.muted); ac.add(w);
        ac.add(Ui.small("Research", () -> app.analyze(sym)));
        ac.add(Ui.small("Trade", () -> app.trade(sym)));
        Ui.Btn al = Ui.small("Alert", () -> app.alerts("new:" + sym + ":PRICE:" + tf.label)); al.setToolTipText("Get a notice when the price reaches a level or a bot sets up"); ac.add(al);
        actions.set(ac);
    }
    /** Price alerts on this symbol drawn as dashed levels across the chart. */
    private void alertLines(PriceSeries s) {
        List<PriceChart.Line> ls = new ArrayList<>();
        for (com.signaldesk.model.Alert a : app.studio().alerts)
            if (a.on && a.kind == com.signaldesk.model.Alert.Kind.PRICE && a.symbol.equals(s.symbol())) {
                double[] v = new double[s.size()]; Arrays.fill(v, a.level);
                ls.add(new PriceChart.Line(v, Theme.T.warn, "Alert", true));
            }
        chart.custom(ls, null, null);
    }
    private String cutoff() {
        String last = bars.lastDate();
        if (!tf.intraday()) return last;
        java.time.LocalDateTime d = java.time.LocalDateTime.parse(last.replace(' ', 'T')).minusHours(24);
        return d.toLocalDate() + " " + String.format("%02d:%02d", d.getHour(), d.getMinute());
    }
    /** Close before the latest session: the previous day's close for intraday bars, the previous bar otherwise. */
    private double prevClose() {
        int L = bars.size() - 1;
        if (!tf.intraday()) return bars.close()[Math.max(0, L - 1)];
        String day = bars.lastDate().substring(0, 10); int i = L;
        while (i > 0 && bars.dates().get(i).startsWith(day)) i--;
        return bars.close()[i];
    }
    private JComponent stat(String label, String v) {
        Ui.HBox b = new Ui.HBox(5); b.add(Ui.text(label, Theme.body(11.5f), Theme.T.muted)); b.add(Ui.mono(v, 12f, Theme.T.ink)); return b;
    }
    private void drawReadout(int i) {
        Theme t = Theme.T;
        if (bars == null) { readout.set(new JLabel(" ")); return; }
        int k = i < 0 ? bars.size() - 1 : i;
        double o = bars.adjOpen(k), h = bars.adjHigh(k), l = bars.adjLow(k), c = bars.close()[k], ch = c - o;
        Ui.HBox r = new Ui.HBox(12);
        r.add(Ui.text(bars.dates().get(k), Theme.mono(12f), t.muted));
        for (Object[] x : new Object[][]{{"O", o}, {"H", h}, {"L", l}, {"C", c}}) {
            Ui.HBox p = new Ui.HBox(3); p.add(Ui.text((String) x[0], Theme.mono(12f), t.muted)); p.add(Ui.text(fmtPx((double) x[1]), Theme.mono(12f), ch >= 0 ? t.buy : t.sell)); r.add(p);
        }
        r.add(Ui.text((ch >= 0 ? "+" : "−") + fmtPx(Math.abs(ch)) + " (" + Kit.signedPct(ch / o, 2) + ")", Theme.mono(12f), ch >= 0 ? t.buy : t.sell));
        if (bars.hasVolume() && bars.vol(k) > 0) r.add(Ui.text("Vol " + PriceChart.Fmt2.compactCount(bars.vol(k)), Theme.mono(12f), t.muted));
        readout.set(r);
    }
    private void drawStatus() {
        Theme t = Theme.T;
        String s = loading ? "Loading " + tf.describe().toLowerCase() + " for " + label(sym) + "…"
            : error != null ? error
            : bars == null ? "" : tf.describe() + " · " + String.format(Locale.US, "%,d", bars.size()) + " bars · scroll on the chart to zoom" + (tf.intraday() ? " · the newest bar may still be forming" : "");
        status.set(Ui.text(s, Theme.body(12f), error != null ? t.warn : t.muted));
    }

    // ------------------------------------------------------------------ structure
    private void drawStructure() {
        Theme t = Theme.T;
        if (bars == null || bars.size() < 30) { struct.set(new JLabel()); obs.set(new JLabel()); return; }
        Structure st = Structure.of(bars, tf.label);
        Ui.Card c = Kit.card("Structural view", Ui.text(tf.label, Theme.monoBold(12f), t.accent));
        Ui.VBox g = new Ui.VBox(0);
        Ui.Tone tone = st.trend == Structure.Bias.BULLISH ? Ui.Tone.POS : st.trend == Structure.Bias.BEARISH ? Ui.Tone.NEG : Ui.Tone.NEU;
        JComponent pill = Ui.pill(st.trend.label.toUpperCase(), tone); pill.setToolTipText(st.trendWhy);
        g.add(srow(Help.label(app, Ui.text("Trend (" + tf.label + ")", Theme.body(12.5f), t.muted), "ws-trend"), pill));
        g.add(srow(Help.label(app, Ui.text("Structure", Theme.body(12.5f), t.muted), "ws-structure"), small(st.structure)));
        g.add(srow(Help.label(app, Ui.text("Momentum", Theme.body(12.5f), t.muted), "ws-momentum"), small(st.momentum)));
        g.add(srow(Help.label(app, Ui.text("Volatility (ATR)", Theme.body(12.5f), t.muted), "ws-atr"), small(st.volatility)));
        g.add(srow(Help.label(app, Ui.text("Market state", Theme.body(12.5f), t.muted), "ws-state"), small(st.state + (Double.isNaN(st.adx) ? "" : " · ADX " + Math.round(st.adx)))));
        c.add(g);
        struct.set(c);
        Ui.Card o = Kit.card("Observations", Help.q(app, "ws-obs"));
        if (st.observations.isEmpty()) o.add(Kit.empty("Nothing stands out on this timeframe."));
        for (Structure.Obs x : st.observations) {
            Ui.HBox h = new Ui.HBox(8);
            h.add(Ui.dot(x.tone() > 0 ? t.buy : x.tone() < 0 ? t.sell : t.muted));
            JTextArea p = Ui.para(x.text(), Theme.body(13f), t.ink); p.putClientProperty("maxw", 215); h.grow(p);
            o.add(h);
        }
        obs.set(o);
    }
    private JComponent srow(JComponent label, JComponent value) {
        JPanel p = new JPanel(new BorderLayout(8, 0)) {
            @Override protected void paintComponent(Graphics g) { g.setColor(Theme.T.soft); g.fillRect(0, 0, getWidth(), 1); }
        };
        p.setOpaque(false); p.setBorder(new EmptyBorder(9, 0, 9, 0));
        p.add(label, BorderLayout.CENTER); p.add(value, BorderLayout.EAST);
        return p;
    }
    private JComponent small(String s) {
        JLabel l = Ui.text(s, Theme.body(12.5f), Theme.T.ink); l.setToolTipText(s); return l;
    }

    // ------------------------------------------------------------------ bots
    private void drawBotsEmpty() { conveyor.set(new JLabel()); botDetail.set(new JLabel()); }
    private void drawConveyor() {
        Theme t = Theme.T;
        if (ctx == null) return;
        Ui.Card c = Kit.card("Bots", Ui.text("Status on " + label(sym) + " · " + tf.label + "   ", Theme.body(12.5f), t.muted));
        List<JComponent> tiles = new ArrayList<>();
        for (Bots.Bot b : Bots.ALL) tiles.add(botTile(b));
        c.add(Ui.cols(8, tiles.toArray(new JComponent[0])));
        conveyor.set(c);
    }
    private JComponent botTile(Bots.Bot b) {
        Theme t = Theme.T; Bots.Status st = botStatus.get(b.id); boolean sel = b.id.equals(botId);
        boolean running = s().botRuns.stream().anyMatch(r -> r.on && r.bot.equals(b.id));
        Color col = st == null ? t.muted : switch (st.state()) { case READY -> t.buy; case IN_TRADE -> t.accent; case EXIT -> t.sell; case WATCHING -> t.warn; default -> t.muted; };
        JPanel p = new JPanel() {
            boolean hov;
            { setOpaque(false); setLayout(new BorderLayout()); setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); setBorder(new EmptyBorder(9, 10, 9, 10));
              addMouseListener(new MouseAdapter() {
                  @Override public void mouseClicked(MouseEvent e) { botId = b.id; drawConveyor(); drawBotDetail(); }
                  @Override public void mouseEntered(MouseEvent e) { hov = true; repaint(); }
                  @Override public void mouseExited(MouseEvent e) { hov = false; repaint(); } });
              setToolTipText(st == null ? b.about : st.detail()); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Ui.aa(g);
                g2.setColor(sel ? Theme.alpha(t.accent, .12) : hov ? t.soft : t.paper); g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                g2.setColor(sel ? t.accent : Theme.alpha(col, st != null && st.state() != Bots.State.IDLE && st.state() != Bots.State.OFFLINE ? .7 : .25));
                g2.setStroke(new BasicStroke(sel ? 1.6f : 1f)); g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10); g2.dispose();
            }
        };
        Ui.VBox v = new Ui.VBox(2); v.setOpaque(false);
        v.add(Ui.text(b.name.toUpperCase(), Theme.caps(10.5f), t.ink), false);
        Ui.HBox s = new Ui.HBox(5); s.add(Ui.dot(col)); s.add(Ui.text(st == null ? "—" : st.state().label, Theme.body(12f), col));
        if (running) s.add(Ui.text("· auto", Theme.body(11.5f), t.accent));
        v.add(s, false);
        p.add(v);
        return p;
    }
    private void drawBotDetail() {
        Theme t = Theme.T;
        if (ctx == null) return;
        Bots.Bot b = Bots.find(botId); if (b == null) return;
        Bots.Status st = botStatus.get(b.id);
        // about
        Ui.Card about = Kit.card(b.name, Ui.pill(b.style, Ui.Tone.NEU));
        if (st != null) {
            Ui.HBox h = new Ui.HBox(8);
            h.add(Ui.pill(st.state().label, switch (st.state()) { case READY -> Ui.Tone.POS; case EXIT -> Ui.Tone.NEG; case IN_TRADE -> Ui.Tone.ACC; case WATCHING -> Ui.Tone.WARN; default -> Ui.Tone.NEU; }));
            JTextArea d = Ui.para(st.detail(), Theme.body(13f), t.ink); d.putClientProperty("maxw", 300); h.grow(d);
            about.add(h);
        }
        JTextArea ab = Ui.para(b.about, Theme.body(13f), t.muted); ab.putClientProperty("maxw", 380); about.add(ab);
        about.add(rule("Buys", b.entryRule)); about.add(rule("Sells", b.exitRule));
        about.add(rule("Charts", b.best.equals("any") ? "Any timeframe" : b.best));
        // backtest
        Ui.Card bt = Kit.card("Backtest on this chart", Help.q(app, "ws-bot-backtest"));
        if (!b.works(tf)) bt.add(Kit.empty(b.name + " works on " + b.best + " charts. Switch the timeframe above to test it."));
        else {
            Bots.Backtest r = b.backtest(ctx, BOT_BARS);
            JPanel k = new JPanel(new GridLayout(2, 2, 10, 10)); k.setOpaque(false);
            k.add(kpi("Bot return", Kit.signedPct(r.total(), 1), Kit.signColor(r.total()), r.trades().size() + " trades"));
            k.add(kpi("Buy & hold", Kit.signedPct(r.buyHold(), 1), Kit.signColor(r.buyHold()), "same bars"));
            k.add(kpi("Win rate", Double.isNaN(r.winRate()) ? "—" : Fmt.pctu(r.winRate()), t.ink, r.openAtEnd() ? "last trade still open" : "of closed and open trades"));
            k.add(kpi("Worst drop", Kit.signedPct(r.maxDd(), 1), Kit.signColor(r.maxDd()), "while in trades"));
            bt.add(k);
            bt.add(Ui.hint(r.from() + " to " + r.to() + " · fills at each signal bar's close, no costs. Past results don't predict future ones."));
            List<Bots.Trade> ts = r.trades();
            if (!ts.isEmpty()) {
                Kit.Grid g = new Kit.Grid(new String[]{"Bought", "Sold", "Return"}, new int[]{-100, 100, 56}, "__r");
                for (int i = ts.size() - 1; i >= Math.max(0, ts.size() - 4); i--) {
                    Bots.Trade x = ts.get(i); boolean open = r.openAtEnd() && i == ts.size() - 1;
                    JLabel in = Ui.text(shortDate(ctx.s.dates().get(x.in())), Theme.mono(11.5f), t.ink); in.setToolTipText("at " + fmtPx(x.entry()));
                    JLabel out = Ui.text(open ? "still open" : shortDate(ctx.s.dates().get(x.out())), Theme.mono(11.5f), open ? t.accent : t.ink); out.setToolTipText("at " + fmtPx(x.exit()));
                    g.row(null, in, out, Kit.pct(x.ret(), 1, 12f));
                }
                bt.add(g);
            }
        }
        // auto-trade
        Ui.Card au = Kit.card("Auto-trade in practice", Help.q(app, "ws-bot-auto"));
        JTextField amt = Ui.field("5000", 7); amt.setFont(Theme.mono(13.5f)); amt.setHorizontalAlignment(JTextField.RIGHT); amt.setPreferredSize(new Dimension(90, 32));
        Ui.HBox row = new Ui.HBox(8);
        row.add(Ui.text("$", Theme.mono(13.5f), t.muted)); row.add(amt); row.add(Ui.text("per trade", Theme.body(12.5f), t.muted));
        au.add(Ui.para("Let " + b.name + " buy and sell " + label(sym) + " on " + tf.label + " bars with practice money. It acts once per finished bar while Signal Desk is open, and checks about every minute.", Theme.body(13f), t.muted));
        au.add(row);
        Ui.Btn go = Ui.primary("Switch on", () -> {
            Double d = Ui.parse(amt.getText());
            if (d == null || d < 10) { app.toast("Enter a dollar amount of at least $10.", null); return; }
            if (!b.works(tf)) { app.toast(b.name + " needs " + b.best + " charts.", null); return; }
            if (sym.startsWith("^")) { app.toast("Indexes can't be bought. Try an index fund such as SPY or VOO.", null); return; }
            for (BotRun x : s().botRuns) if (x.bot.equals(b.id) && x.symbol.equals(sym) && x.tf.equals(tf.label)) { x.on = true; x.dollars = d; app.changed(); app.toast(b.name + " is on for " + sym, null); return; }
            BotRun r = new BotRun(); r.bot = b.id; r.symbol = sym; r.tf = tf.label; r.dollars = d; r.started = java.time.LocalDate.now().toString();
            s().botRuns.add(r); app.bots().evaluate(r, bars, tf); app.changed();
            app.toast(b.name + " is now trading " + sym + " (" + tf.label + ") in your practice portfolio. It waits for the next fresh signal.", null);
        });
        au.add(go, false);
        List<BotRun> runs = s().botRuns;
        if (!runs.isEmpty()) {
            au.add(Ui.caps("Your bots"), false);
            for (BotRun r : new ArrayList<>(runs)) {
                Bots.Bot rb = Bots.find(r.bot);
                Ui.VBox v = new Ui.VBox(2);
                Ui.HBox top = new Ui.HBox(6);
                top.add(Ui.dot(r.on ? t.buy : t.muted));
                top.add(Ui.text((rb == null ? r.bot : rb.name) + " · " + r.symbol + " · " + r.tf, Theme.semibold(12.5f), t.ink));
                top.glue();
                top.add(Ui.link(r.on ? "Pause" : "Resume", () -> { r.on = !r.on; app.changed(); }));
                top.add(Ui.link("Remove", () -> { runs.remove(r); app.changed(); app.toast("Removed. Any shares it bought stay in your practice portfolio.", null); }));
                v.add(top, false);
                JTextArea st2 = Ui.para(Fmt.money(r.dollars) + " per trade" + (r.shares > 0 ? " · holds " + PracticeView.fmtSh(r.shares) + " shares" : "") + (r.status.isBlank() ? "" : " · " + r.status), Theme.body(12f), t.muted);
                st2.putClientProperty("maxw", 300); v.add(st2);
                au.add(v);
            }
        }
        JPanel row3 = new JPanel(new GridLayout(1, 3, 14, 0)); row3.setOpaque(false);
        row3.add(Ui.top(about)); row3.add(Ui.top(bt)); row3.add(Ui.top(au));
        botDetail.set(row3);
    }
    private static String shortDate(String d) { return d.length() > 10 ? d.substring(5) : d; }
    private JComponent kpi(String label, String value, Color c, String sub) {
        Theme t = Theme.T; Ui.Card b = new Ui.Card(2).fill(t.paper); b.setBorder(new EmptyBorder(8, 10, 8, 10));
        b.add(Ui.text(label.toUpperCase(), Theme.caps(10.5f), t.muted), false); b.add(Ui.mono(value, 17f, c == null ? t.ink : c), false); b.add(Ui.text(sub, Theme.body(11.5f), t.muted), false);
        return b;
    }
    /** Holds the instrument list so it always fits the scroll pane's width. */
    private static final class ScrollTrack extends JPanel implements Scrollable {
        ScrollTrack() { super(new BorderLayout()); setOpaque(false); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }
    private JComponent rule(String k, String v) {
        Ui.HBox h = new Ui.HBox(8);
        JLabel l = Ui.text(k, Theme.semibold(12.5f), Theme.T.ink); l.setPreferredSize(new Dimension(52, 18)); h.add(l);
        JTextArea p = Ui.para(v, Theme.body(12.5f), Theme.T.ink); p.putClientProperty("maxw", 320); h.grow(p);
        return h;
    }
}
