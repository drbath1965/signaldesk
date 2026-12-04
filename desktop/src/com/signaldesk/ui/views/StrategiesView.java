package com.signaldesk.ui.views;

import com.signaldesk.calc.Fmt;
import com.signaldesk.store.UiPrefs;
import com.signaldesk.store.Universe;
import com.signaldesk.ui.*;
import com.signaldesk.ui.views.StrategyBook.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Strategies: nine published stock-picking methods, each with its idea, rules, source, published record and weak spots,
 * today's picks from a chosen universe, and (for the price-based ones) a 10-year rebalanced backtest.
 */
public final class StrategiesView extends View {
    private final Slot side = new Slot(), detail = new Slot(), controls = new Slot(), results = new Slot(), test = new Slot();
    private Def def;
    private String status;        // non-null while a run is going
    private double frac = -1;
    private Result result; private Backtest backtest; private String ranUniverse;

    public StrategiesView(MainFrame app, String arg) {
        super(app);
        boolean go = arg != null && arg.endsWith(":run"); if (go) arg = arg.substring(0, arg.length() - 4);
        def = StrategyBook.find(arg != null ? arg : UiPrefs.get("strategies.pick", "momentum"));
        autoRun = go;
    }
    private final boolean autoRun;

    @Override public JComponent build() {
        Ui.VBox root = new Ui.VBox(16);
        root.add(Kit.head("Strategies", "Proven ways to pick stocks",
            "Nine stock-picking methods from published research and well-known investors. Each shows the idea, the exact rules, where it comes from, how it has done and when it struggled. Run one to see which stocks it picks today.",
            Help.q(app, "strategies")));
        Ui.VBox main = new Ui.VBox(16);
        main.add(detail); main.add(controls, false); main.add(results); main.add(test);
        JPanel body = new JPanel(new BorderLayout(18, 0)); body.setOpaque(false);
        JPanel s = new JPanel(new BorderLayout()) { @Override public Dimension getPreferredSize() { return new Dimension(232, super.getPreferredSize().height); } };
        s.setOpaque(false); s.add(side, BorderLayout.NORTH);
        body.add(s, BorderLayout.WEST); body.add(main, BorderLayout.CENTER);
        root.add(body);
        root.add(Ui.hint("These are published research strategies shown for learning. Past results, published or backtested, don't guarantee future ones, and none of this is financial advice."));
        draw();
        if (autoRun) SwingUtilities.invokeLater(() -> run(false));
        return root;
    }

    private String universeKey() {
        if (def.fixedUniverse() != null) return def.fixedUniverse();
        String k = UiPrefs.get("strategies.universe", "top100");
        for (String[] u : StrategyBook.UNIVERSES) if (u[0].equals(k)) return k;
        return "top100";
    }
    private static String universeLabel(String k) { for (String[] u : StrategyBook.UNIVERSES) if (u[0].equals(k)) return u[1]; return k; }

    private void pickStrategy(Def d) {
        if (status != null) { app.toast("Wait for the current run to finish.", null); return; }
        def = d; UiPrefs.put("strategies.pick", d.id()); result = null; backtest = null; draw();
    }

    private void draw() { drawSide(); drawDetail(); drawControls(); drawResults(); }

    private void drawSide() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card(4);
        String fam = null;
        for (Def d : StrategyBook.ALL) {
            if (!d.family().equals(fam)) {
                fam = d.family();
                JLabel h = Ui.caps(fam.equals("Price") ? "From prices" : fam.equals("Fundamental") ? "From company financials" : "Prices and financials");
                h.setBorder(new EmptyBorder(fam.equals("Price") ? 0 : 10, 2, 2, 0)); c.add(h, false);
            }
            boolean on = d == def;
            JPanel row = new JPanel(new BorderLayout()) {
                boolean hov;
                { addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hov = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hov = false; repaint(); }
                    @Override public void mouseClicked(MouseEvent e) { pickStrategy(d); }
                }); }
                @Override protected void paintComponent(Graphics g) {
                    if (on || hov) { Graphics2D g2 = Ui.aa(g); g2.setColor(on ? Theme.alpha(t.accent, .14) : t.soft); g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                        if (on) { g2.setColor(t.accent); g2.fillRoundRect(0, 4, 3, getHeight() - 8, 3, 3); } g2.dispose(); }
                }
            };
            row.setOpaque(false); row.setBorder(new EmptyBorder(6, 10, 6, 8)); row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            row.add(Ui.text(d.name(), on ? Theme.semibold(13.5f) : Theme.medium(13.5f), on ? t.accent : t.ink), BorderLayout.CENTER);
            c.add(row);
        }
        side.set(c);
    }

    private void drawDetail() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card();
        Ui.HBox top = new Ui.HBox(10);
        top.add(Ui.h2(def.name()));
        top.add(Ui.pill(def.needs() == Needs.PRICES ? "Uses prices" : def.needs() == Needs.FUNDAMENTALS ? "Uses company financials" : "Uses prices and financials", Ui.Tone.NEU));
        if (def.backtest()) top.add(Ui.pill("Backtest", Ui.Tone.ACC));
        top.glue();
        c.add(top);
        JTextArea idea = Ui.para(def.idea(), Theme.body(14.5f), t.ink); idea.putClientProperty("maxw", 760); c.add(idea);

        Ui.VBox rules = new Ui.VBox(6);
        rules.add(Ui.caps("The rules"), false);
        int n = 1;
        for (String r : def.rules()) {
            Ui.HBox h = new Ui.HBox(10);
            JLabel num = Ui.mono(String.valueOf(n++), 12.5f, t.accent); num.setPreferredSize(new Dimension(14, 18));
            h.add(num); JTextArea p = Ui.para(r, Theme.body(13.5f), t.ink); h.grow(p);
            rules.add(h);
        }
        Ui.VBox ev = new Ui.VBox(6);
        ev.add(Ui.caps("How it has done"), false); ev.add(Ui.para(def.evidence(), Theme.body(13.5f), t.ink));
        ev.add(Ui.caps("When it struggles"), false); ev.add(Ui.para(def.caveats(), Theme.body(13.5f), t.ink));
        c.add(Ui.cols(24, rules, ev));
        JTextArea src = Ui.hint("Source: " + def.source()); c.add(src);
        detail.set(c);
    }

    private void drawControls() {
        Theme t = Theme.T;
        Ui.HBox h = new Ui.HBox(10);
        if (def.fixedUniverse() != null) {
            h.add(Ui.text("Looks at", Theme.body(13f), t.muted)); h.add(Ui.text(universeLabel(def.fixedUniverse()), Theme.semibold(13f), t.ink));
        } else {
            Opt[] opts = Arrays.stream(StrategyBook.UNIVERSES).map(u -> new Opt(u[0], u[1])).toArray(Opt[]::new);
            JComboBox<Opt> u = Ui.combo(opts, Opt.find(opts, universeKey()));
            u.addActionListener(e -> { UiPrefs.put("strategies.universe", ((Opt) u.getSelectedItem()).key()); result = null; backtest = null; drawResults(); });
            u.setEnabled(status == null);
            h.add(Ui.text("Pick from", Theme.body(13f), t.muted)); h.add(u);
        }
        if (status == null) h.add(Ui.primary(result == null ? "Run strategy" : "Run again", () -> run(false)));
        h.glue();
        if (status != null) {
            h.add(Ui.text(status, Theme.body(12.5f), t.accent));
            if (frac >= 0) { JComponent m = Ui.meter(frac, false, null); m.setPreferredSize(new Dimension(140, 12)); h.add(m); }
        } else if (result != null) h.add(Ui.small("Update data", () -> run(true)));
        controls.set(h);
    }

    // ------------------------------------------------------------------ run
    private void setStatus(String s, double f) { SwingUtilities.invokeLater(() -> { status = s; frac = f; drawControls(); }); }

    private void run(boolean force) {
        if (status != null) return;
        if (app.priceService().busy()) { app.toast("Wait for the current download to finish.", null); return; }
        final Def d = def; final String uk = universeKey();
        boolean offline = Boolean.getBoolean("signaldesk.offline");
        status = "Starting…"; frac = -1; drawControls();
        new SwingWorker<List<String>, Void>() {
            String warn;
            @Override protected List<String> doInBackground() {
                if (!offline && (force || app.market().stale())) {
                    setStatus("Downloading today's market data…", -1);
                    try { app.market().refresh(); } catch (Exception ex) { warn = app.market().isEmpty() ? "Couldn't download today's market data." : null; }
                }
                if (d.needs() != Needs.PRICES && !offline && (force || app.fundamentals().stale())) {
                    setStatus("Downloading company financials from the SEC…", 0);
                    try { app.fundamentals().refresh((a, b) -> setStatus("Downloading company financials from the SEC (" + a + " of " + b + ")…", (double) a / b)); }
                    catch (Exception ex) { warn = app.fundamentals().isEmpty() ? "Couldn't download company financials from the SEC: " + ex.getMessage() : "Couldn't refresh company financials; using the saved copy."; }
                }
                return StrategyBook.universe(app, uk);
            }
            @Override protected void done() {
                List<String> syms;
                try { syms = get(); } catch (Exception ex) { syms = List.of(); }
                if (warn != null) app.toast(warn, null);
                if (syms.isEmpty()) { status = null; drawControls(); app.toast(uk.equals("watchlist") ? "Your watchlist has no stocks in it." : "No stocks to look at yet.", null); return; }
                // fundamental-only strategies price from today's market data; the others need price history
                boolean needPrices = d.needs() != Needs.FUNDAMENTALS || app.market().isEmpty();
                List<String> want = new ArrayList<>(syms); if (d.backtest() || d.needs() == Needs.BOTH) want.add(Universe.BENCHMARK);
                final List<String> fs = syms;
                if (!needPrices || offline) { compute(d, uk, fs); return; }
                status = "Downloading prices…"; frac = 0; drawControls();
                app.priceService().refresh(want, force, (a, b) -> { status = "Downloading prices (" + a + " of " + b + ")…"; frac = b == 0 ? 0 : (double) a / b; drawControls(); },
                    (got, failed) -> {
                        if (!failed.isEmpty() && got.isEmpty()) app.toast("Couldn't reach the price service. Using saved prices.", null);
                        compute(d, uk, fs);
                    });
            }
        }.execute();
    }

    private void compute(Def d, String uk, List<String> syms) {
        status = d.backtest() ? "Picking stocks and running the backtest…" : "Picking stocks…"; frac = -1; drawControls();
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() {
                Result r = StrategyBook.run(app, d, syms);
                Backtest b = d.backtest() ? StrategyBook.backtest(app, d, syms) : null;
                return new Object[]{r, b};
            }
            @Override protected void done() {
                status = null;
                try { Object[] o = get(); if (d == def) { result = (Result) o[0]; backtest = (Backtest) o[1]; ranUniverse = uk; } }
                catch (Exception ex) { app.toast("Something went wrong running the strategy: " + ex.getMessage(), null); }
                if (app.section().equals("strategies")) { drawControls(); drawResults(); }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ results
    private void drawResults() {
        Theme t = Theme.T;
        if (result == null) {
            Ui.Card c = Kit.card("Today's picks", null);
            String what = def.needs() == Needs.PRICES ? "downloads price history for each stock (about a second each the first time)"
                : def.needs() == Needs.FUNDAMENTALS ? "downloads the latest annual financials for every US-listed company from the SEC (a minute or two the first time, then once a week)"
                : "downloads price history and the latest annual financials from the SEC";
            c.add(Kit.empty("Press Run strategy to see which stocks it picks from " + universeLabel(universeKey()) + ". It " + what + "."));
            results.set(c); test.set(new JLabel()); return;
        }
        Result r = result;
        Ui.Card c = Kit.card("Today's picks: " + r.picks().size() + " from " + universeLabel(ranUniverse),
            r.picks().isEmpty() ? null : Ui.small("Add all to watchlist", () -> {
                int added = 0; for (Pick p : r.picks()) if (!s().watchlist.contains(p.symbol())) { s().watchlist.add(p.symbol()); added++; }
                app.changed(); app.toast(added == 0 ? "They're all on your watchlist already." : "Added " + added + " to your watchlist.", null);
            }));
        if (r.picks().isEmpty()) {
            c.add(Kit.empty(r.considered() == 0 ? "No data for this universe yet. Press Update data to download it."
                : "Nothing in this universe passes every rule right now. That happens: strict strategies sit out when nothing qualifies. Try a bigger universe."));
        } else {
            String[] heads = new String[3 + r.cols().size()]; int[] w = new int[heads.length]; StringBuilder al = new StringBuilder("r_");
            heads[0] = "#"; w[0] = 22; heads[1] = "Stock"; w[1] = 180;
            for (int i = 0; i < r.cols().size(); i++) { heads[2 + i] = r.cols().get(i); w[2 + i] = 120; al.append('r'); }
            heads[heads.length - 1] = "Why"; w[w.length - 1] = -220; al.append('_');
            Kit.Grid g = new Kit.Grid(heads, w, al.toString());
            int n = 1;
            for (Pick p : r.picks()) {
                JComponent[] cells = new JComponent[heads.length];
                cells[0] = Ui.mono(String.valueOf(n++), 12.5f, t.muted);
                Ui.VBox nm = new Ui.VBox(0); nm.add(Ui.text(p.symbol(), Theme.semibold(13.5f), t.ink), false);
                JLabel sub = Ui.text(p.name().length() > 30 ? p.name().substring(0, 29) + "…" : p.name(), Theme.body(11.5f), t.muted); nm.add(sub, false);
                cells[1] = nm;
                int i = 2; for (String col : r.cols()) { String v = p.cols().getOrDefault(col, "—"); cells[i++] = Ui.mono(v, 13f, v.startsWith("-") || v.startsWith("−") ? t.sell : v.startsWith("+") ? t.buy : t.ink); }
                JLabel why = Ui.text(p.why(), Theme.body(12.5f), t.muted); why.setToolTipText(p.why()); cells[i] = why;
                g.row(() -> app.analyze(p.symbol()), cells);
            }
            c.add(g);
        }
        for (String x : r.notes()) c.add(Ui.hint(x));
        if (r.lacking() > 0) c.add(Ui.hint(r.lacking() + " of " + (r.considered() + r.lacking()) + " stocks were left out for missing "
            + (def.needs() == Needs.PRICES ? "price history (a year or more is needed)." : "financials or a price.")));
        if (def.needs() != Needs.PRICES && !app.fundamentals().isEmpty())
            c.add(Ui.hint("Financials are each company's " + app.fundamentals().year() + " annual figures as filed with the SEC, downloaded " + ResearchView.ago(app.fundamentals().fetched()) + ". Click a row for the full breakdown in Research."));
        else c.add(Ui.hint("Click a row for the full breakdown in Research."));
        results.set(c);
        drawTest();
    }

    private void drawTest() {
        Theme t = Theme.T;
        if (!def.backtest()) {
            Ui.Card c = Kit.card("Track record", null);
            c.add(Ui.para("This strategy needs past years of company financials to test properly, so there's no backtest here. The published results are under How it has done above.", Theme.body(13.5f), t.muted));
            test.set(c); return;
        }
        Backtest b = backtest;
        Ui.Card c = Kit.card("Backtest", Kit.legend(def.name(), t.accent, "Whole universe, equal amounts", t.slow));
        if (b == null) { c.add(Kit.empty("Not enough price history to backtest yet: it needs at least a dozen stocks with more than a year of prices, plus the S&P 500.")); test.set(c); return; }
        c.add(Ui.kpis(
            new Ui.Kpi("Return a year", Fmt.pct(b.cagr()), b.cagr() >= 0 ? t.buy : t.sell, "Universe " + Fmt.pct(b.uCagr())),
            new Ui.Kpi("Grew $10,000 to", Fmt.money(10000 * b.strategy()[b.strategy().length - 1]), null, "Universe " + Fmt.money(10000 * b.universe()[b.universe().length - 1])),
            new Ui.Kpi("Worst drop", Fmt.pctu(Math.abs(b.dd())), null, "Universe " + Fmt.pctu(Math.abs(b.uDd()))),
            new Ui.Kpi("Yearly swing", Fmt.pctu(b.vol()), null, "Universe " + Fmt.pctu(b.uVol()))));
        String[] lab = Arrays.stream(b.dates()).map(x -> x.substring(0, 7)).toArray(String[]::new);
        Charts.Line ln = new Charts.Line(lab, v -> Fmt.money(v * 10000), 240).xTicks(6);
        ln.add(new Charts.Series(b.universe(), t.slow, 1.6f, true, false, false));
        ln.add(new Charts.Series(b.strategy(), t.accent, 2.2f, false, true, true));
        c.add(ln);
        boolean yearly = def.id().equals("dogs") || def.id().equals("divgrowth");
        c.add(Ui.hint(String.format(Locale.US, "%s to %s, %d %s rebalances, top %d stocks held in equal amounts, before costs and taxes. %s",
            b.from(), b.to(), b.rebalances(), yearly ? "yearly" : "monthly", def.picks(), worst(b))
            + (yearly ? " Worst drop and swing are measured from one year-end to the next, so they understate the dips within each year." : "")));
        c.add(Ui.hint("Survivorship bias: this tests today's list of stocks, so companies that shrank, were bought or went bust along the way are missing. That flatters both lines. Use it to compare the strategy with its universe, not as a forecast."));
        test.set(c);
    }
    /** Names the stretch where the strategy fell furthest behind its universe. */
    private static String worst(Backtest b) {
        double[] s = b.strategy(), u = b.universe(); int bi = -1, bj = -1; double worst = 0;
        double peak = 1; int pi = 0;
        for (int i = 0; i < s.length; i++) {
            double rel = s[i] / u[i];
            if (rel > peak) { peak = rel; pi = i; }
            if (rel / peak - 1 < worst) { worst = rel / peak - 1; bi = pi; bj = i; }
        }
        if (bi < 0 || worst > -0.03) return "It never fell meaningfully behind the universe in this period.";
        return String.format(Locale.US, "Its weakest stretch was %s to %s, when it fell %s behind the universe.", b.dates()[bi].substring(0, 7), b.dates()[bj].substring(0, 7), Fmt.pctu(-worst));
    }
}
