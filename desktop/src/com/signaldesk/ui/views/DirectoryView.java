package com.signaldesk.ui.views;

import com.signaldesk.model.Screen;
import com.signaldesk.store.Listings;
import com.signaldesk.store.Listings.Entry;
import com.signaldesk.ui.*;
import com.signaldesk.ui.PriceService.Analysis;
import java.awt.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * Directory: every stock, ETF and mutual fund listed in the US, from the official Nasdaq Trader symbol lists.
 * Search and filter by exchange and type, then download prices for any of them, add them to the watchlist,
 * or turn a selection into a custom screen on Picks.
 */
public final class DirectoryView extends View {
    private static String query = "", kind = "core", sort = "symbol";
    private static final Set<String> exchanges = new LinkedHashSet<>(), selected = new LinkedHashSet<>();
    private static boolean savedOnly;
    private static final int PAGE = 100, MAX_BATCH = 500;
    private final Slot summary = new Slot(), filters = new Slot(), results = new Slot(), selBar = new Slot(), status = new Slot();
    private int shown = PAGE;
    private boolean fetching; private int fetchDone = -1, fetchTotal;
    private javax.swing.Timer debounce;
    private List<Entry> matches = List.of();

    public DirectoryView(MainFrame app, String arg) { super(app); if (arg != null) query = arg; }
    private Listings L() { return app.listings(); }

    @Override public JComponent build() {
        Ui.VBox root = new Ui.VBox(16);
        Ui.HBox right = new Ui.HBox(10); right.add(status); right.add(Ui.btn("Update lists", () -> refreshLists(true)));
        root.add(Kit.head("Directory · NYSE, Nasdaq and mutual funds", "Directory", "Every US-listed stock, ETF and mutual fund. Search and filter the whole list, then download prices for the ones you want to study.", right));
        root.add(summary);
        root.add(filters);
        root.add(selBar);
        root.add(results);
        root.add(Ui.hint("Lists come from the Nasdaq Trader symbol directory, which covers Nasdaq, NYSE, NYSE American, NYSE Arca, Cboe BZX and IEX, plus Nasdaq's mutual fund list. Test symbols are left out. Prices download from Yahoo Finance only when you ask."));
        debounce = new javax.swing.Timer(180, e -> { shown = PAGE; drawResults(); }); debounce.setRepeats(false);
        drawFilters(); redraw();
        if (L().all().isEmpty() || L().stale()) { if (!Boolean.getBoolean("signaldesk.offline") || L().all().isEmpty()) SwingUtilities.invokeLater(() -> refreshLists(false)); }
        return root;
    }
    @Override public void refresh() { drawResults(); }
    private void redraw() { drawSummary(); drawResults(); drawStatus(); }

    // ------------------------------------------------------------------ lists
    private void refreshLists(boolean force) {
        if (fetching) return;
        if (!force && !L().all().isEmpty() && !L().stale()) return;
        fetching = true; drawStatus();
        new SwingWorker<Void, Integer>() {
            @Override protected Void doInBackground() throws Exception { L().refresh((d, n) -> publish(d)); return null; }
            @Override protected void process(List<Integer> ks) { drawStatus(); }
            @Override protected void done() {
                fetching = false;
                try { get(); app.toast("Symbol lists updated: " + String.format(Locale.US, "%,d", L().all().size()) + " listings", null); }
                catch (Exception ex) { Throwable c = ex.getCause() == null ? ex : ex.getCause();
                    app.toast(L().all().isEmpty() ? "Couldn't download the symbol lists. Check your internet connection and press Update lists." : "Couldn't update the symbol lists; showing the saved copy.", null);
                    System.err.println("listings: " + c); }
                if (app.section().equals("directory")) redraw();
            }
        }.execute();
    }
    private void drawStatus() {
        Theme t = Theme.T; String s; Color c = t.muted;
        if (fetching) { s = "Downloading symbol lists…"; c = t.accent; }
        else if (fetchDone >= 0) { s = "Downloading prices " + fetchDone + " of " + fetchTotal + "…"; c = t.accent; }
        else if (L().fetched() != null) s = "Lists updated " + ResearchView.ago(L().fetched());
        else s = "";
        status.set(Ui.text(s, Theme.body(12.5f), c));
    }
    private void drawSummary() {
        Theme t = Theme.T;
        if (L().all().isEmpty()) { summary.set(new JLabel()); return; }
        List<Ui.Kpi> k = new ArrayList<>();
        k.add(new Ui.Kpi("All listings", String.format(Locale.US, "%,d", L().all().size()), "US exchanges and mutual funds"));
        Map<String, Integer> ex = L().countBy(true), kd = L().countBy(false);
        k.add(new Ui.Kpi("Nasdaq", fmt(ex.get("Nasdaq")), "listed securities"));
        k.add(new Ui.Kpi("NYSE family", fmt(ex.get("NYSE") + ex.get("NYSE American") + ex.get("NYSE Arca")), fmt(ex.get("NYSE")) + " NYSE · " + fmt(ex.get("NYSE Arca")) + " Arca"));
        k.add(new Ui.Kpi("Stocks", fmt(kd.get("Stock")), fmt(kd.get("Other")) + " warrants, rights, units, preferreds"));
        k.add(new Ui.Kpi("ETFs", fmt(kd.get("ETF")), "exchange-traded funds"));
        k.add(new Ui.Kpi("Mutual funds", fmt(kd.get("Mutual fund")), "share classes"));
        summary.set(Ui.kpis(k.toArray(new Ui.Kpi[0])));
    }
    private static String fmt(Integer n) { return String.format(Locale.US, "%,d", n == null ? 0 : n); }

    // ------------------------------------------------------------------ filters
    private void drawFilters() {
        Theme t = Theme.T;
        Ui.Card c = new Ui.Card(10);
        Ui.HBox top = new Ui.HBox(12);
        JTextField f = Ui.field(query, 24); f.setFont(Theme.body(15f)); f.setPreferredSize(new Dimension(320, 36));
        f.setToolTipText("Symbol or name, such as AAPL, Vanguard or semiconductor");
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            void ch() { query = f.getText(); debounce.restart(); }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { ch(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { ch(); }
        });
        top.add(Ui.text("Search", Theme.medium(13.5f), t.muted)); top.add(f);
        String[] kk = {"core", "STOCK", "ETF", "FUND", "OTHER", "all"};
        top.add(Ui.seg(new String[]{"Stocks, ETFs, funds", "Stocks", "ETFs", "Mutual funds", "Other", "Everything"}, Arrays.asList(kk).indexOf(kind), i -> { kind = kk[i]; shown = PAGE; drawFilters(); drawResults(); }));
        top.glue();
        c.add(top, false);
        Ui.HBox ex = new Ui.HBox(14);
        ex.add(Ui.text("Exchanges:", Theme.body(13f), t.muted));
        for (String x : Listings.EXCHANGES) {
            JCheckBox cb = new JCheckBox(x, exchanges.contains(x)); cb.setOpaque(false); cb.setFont(Theme.body(13f)); cb.setForeground(t.ink);
            cb.addActionListener(e -> { if (cb.isSelected()) exchanges.add(x); else exchanges.remove(x); shown = PAGE; drawResults(); });
            ex.add(cb);
        }
        ex.add(Ui.text("(none ticked = all)", Theme.body(12f), t.muted));
        ex.glue();
        JCheckBox so = new JCheckBox("Prices saved", savedOnly); so.setOpaque(false); so.setFont(Theme.body(13f)); so.setForeground(t.ink);
        so.setToolTipText("Only symbols you've already downloaded prices for");
        so.addActionListener(e -> { savedOnly = so.isSelected(); shown = PAGE; drawResults(); });
        ex.add(so);
        JComboBox<Opt> sorter = Ui.combo(new Opt[]{new Opt("symbol", "Sort by symbol"), new Opt("name", "Sort by name"), new Opt("exchange", "Sort by exchange")}, null);
        sorter.setPreferredSize(new Dimension(170, 32));
        for (int i = 0; i < sorter.getItemCount(); i++) if (sorter.getItemAt(i).key().equals(sort)) sorter.setSelectedIndex(i);
        sorter.addActionListener(e -> { sort = ((Opt) sorter.getSelectedItem()).key(); drawResults(); });
        ex.add(sorter);
        c.add(ex, false);
        filters.set(c);
        SwingUtilities.invokeLater(() -> { f.requestFocusInWindow(); f.setCaretPosition(f.getText().length()); });
    }
    private boolean kindOk(Entry e) {
        return switch (kind) { case "core" -> e.kind() != Listings.Kind.OTHER; case "all" -> true; default -> e.kind().name().equals(kind); };
    }
    private List<Entry> filter() {
        String q = query.trim().toUpperCase(Locale.ROOT); String ql = query.trim().toLowerCase(Locale.ROOT);
        List<Entry> exact = new ArrayList<>(), starts = new ArrayList<>(), rest = new ArrayList<>();
        for (Entry e : L().all()) {
            if (!kindOk(e)) continue;
            if (!exchanges.isEmpty() && !exchanges.contains(e.exchange())) continue;
            if (savedOnly && !app.prices().has(e.symbol())) continue;
            if (q.isEmpty()) { rest.add(e); continue; }
            if (e.symbol().equals(q)) exact.add(e);
            else if (e.symbol().startsWith(q)) starts.add(e);
            else if (e.name().toLowerCase(Locale.ROOT).contains(ql) || e.detail().toLowerCase(Locale.ROOT).contains(ql)) rest.add(e);
        }
        Comparator<Entry> cmp = switch (sort) {
            case "name" -> Comparator.comparing((Entry e) -> e.name().toLowerCase(Locale.ROOT));
            case "exchange" -> Comparator.comparing(Entry::exchange).thenComparing(Entry::symbol);
            default -> Comparator.comparing(Entry::symbol);
        };
        starts.sort(Comparator.comparing((Entry e) -> e.symbol().length()).thenComparing(cmp)); rest.sort(cmp);
        List<Entry> out = new ArrayList<>(exact); out.addAll(starts); out.addAll(rest);
        return out;
    }

    // ------------------------------------------------------------------ results
    private void drawResults() {
        Theme t = Theme.T;
        drawSelBar();
        if (L().all().isEmpty()) {
            Ui.Card c = Kit.card("No symbol lists yet", null);
            c.add(Kit.empty(fetching ? "Downloading the lists of every US-listed security (about 3 MB). This takes a few seconds." : "Press Update lists to download every stock, ETF and mutual fund listed in the US. It's about 3 MB and refreshes itself weekly."));
            if (!fetching) c.add(Ui.primary("Download the lists", () -> refreshLists(true)), false);
            results.set(c); return;
        }
        matches = filter();
        Ui.Card c = Kit.card(String.format(Locale.US, "%,d match%s", matches.size(), matches.size() == 1 ? "" : "es"),
            matches.size() <= MAX_BATCH && !matches.isEmpty() ? Ui.small("Select all " + matches.size(), () -> { for (Entry e : matches) selected.add(e.symbol()); drawResults(); })
            : Ui.text("Narrow to " + MAX_BATCH + " or fewer to select all", Theme.body(12.5f), t.muted));
        if (matches.isEmpty()) { c.add(Kit.empty("Nothing matches. Try fewer words, another type, or untick an exchange.")); results.set(c); return; }
        Kit.Grid g = new Kit.Grid(new String[]{"", "Symbol", "Name", "Exchange", "Type", "Price", "Score", "", ""},
            new int[]{18, 80, -260, 110, 110, 84, 48, 22, 74}, "_____rr__");
        for (Entry e : matches.subList(0, Math.min(shown, matches.size()))) {
            String sym = e.symbol();
            JCheckBox cb = new JCheckBox("", selected.contains(sym)); cb.setOpaque(false);
            cb.addActionListener(ev -> { if (cb.isSelected()) selected.add(sym); else selected.remove(sym); drawSelBar(); });
            Analysis a = app.prices().has(sym) ? app.priceService().analysis(sym) : null;
            com.signaldesk.store.MarketSnapshot.Row mr = app.market().get(sym);
            JLabel name = Ui.text(e.name(), Theme.body(13f), t.ink);
            name.setToolTipText(e.name() + (e.detail().isBlank() ? "" : " · " + e.detail()) + (mr == null || mr.sector().isBlank() ? "" : " · " + mr.sector() + (mr.industry().isBlank() ? "" : ", " + mr.industry()))
                + (mr == null || Double.isNaN(mr.marketCap()) || mr.marketCap() <= 0 ? "" : " · market value " + Screens.big(mr.marketCap())));
            JLabel px = a != null ? Ui.mono(Kit.price(a.stats().last), 13f, t.ink) : mr != null ? Ui.mono(Kit.price(mr.price()), 13f, t.muted) : Ui.mono("—", 13f, t.muted);
            if (a == null && mr != null) px.setToolTipText("Last price from today's market data; download prices for the full history");
            String typ = e.kind() == Listings.Kind.OTHER ? e.detail() : e.kind().label;
            g.row(() -> app.analyze(sym), cb, Ui.text(sym, Theme.monoBold(13f), t.ink), name,
                Ui.text(e.exchange().equals("Mutual funds") ? (e.detail().isBlank() ? "Fund" : e.detail()) : e.exchange(), Theme.body(12.5f), t.muted),
                Ui.text(typ, Theme.body(12.5f), t.muted),
                px,
                a == null ? null : Kit.score(a.score(), true), star(sym), Ui.small("Research", () -> app.analyze(sym)));
        }
        c.add(g);
        if (matches.size() > shown) {
            Ui.HBox more = new Ui.HBox(10);
            more.add(Ui.btn("Show " + Math.min(PAGE, matches.size() - shown) + " more", () -> { shown += PAGE; drawResults(); }));
            more.add(Ui.text("Showing " + shown + " of " + String.format(Locale.US, "%,d", matches.size()) + ". Search or filter to narrow the list.", Theme.body(12.5f), t.muted));
            c.add(more, false);
        }
        results.set(c);
    }
    private JComponent star(String x) {
        boolean on = s().watchlist.contains(x);
        Ui.Btn b = new Ui.Btn(on ? "★" : "☆", Ui.Btn.Kind.LINK, true);
        b.setFont(Theme.body(15f)); b.setForeground(on ? Theme.T.slow : Theme.T.muted);
        b.setToolTipText(on ? "On your watchlist. Click to remove." : "Add to watchlist");
        b.addActionListener(e -> { if (on) s().watchlist.remove(x); else s().watchlist.add(x); app.changed(); });
        return b;
    }

    // ------------------------------------------------------------------ selection actions
    private void drawSelBar() {
        Theme t = Theme.T;
        if (selected.isEmpty()) { selBar.set(new JLabel()); return; }
        Ui.Card c = new Ui.Card(0).fill(t.holdBg); c.setBorder(BorderFactory.createEmptyBorder(10, 16, 10, 16));
        Ui.HBox h = new Ui.HBox(10);
        long have = selected.stream().filter(x -> app.prices().has(x)).count();
        h.add(Ui.text(selected.size() + " selected", Theme.semibold(14f), t.ink));
        h.add(Ui.text(have + " with saved prices", Theme.body(12.5f), t.muted));
        h.glue();
        boolean busy = fetchDone >= 0 || app.priceService().busy();
        Ui.Btn dl = Ui.primary(busy ? "Downloading…" : "Download prices", this::downloadSelected); dl.setEnabled(!busy);
        h.add(dl);
        h.add(Ui.small("Add to watchlist", () -> {
            int n = 0; for (String x : selected) if (!s().watchlist.contains(x)) { s().watchlist.add(x); n++; }
            app.changed(); app.toast("Added " + n + " to the watchlist", null);
        }));
        h.add(Ui.small("Rank in Picks", this::toScreen));
        h.add(Ui.link("Clear", () -> { selected.clear(); drawResults(); }));
        c.add(h);
        selBar.set(c);
    }
    private void downloadSelected() {
        List<String> syms = new ArrayList<>(selected);
        if (syms.size() > MAX_BATCH) { app.toast("Select " + MAX_BATCH + " or fewer at a time.", null); return; }
        long need = syms.stream().filter(x -> !app.prices().isFresh(x)).count();
        if (need > 60 && JOptionPane.showConfirmDialog(app, "Download full price histories for " + need + " symbols? This takes about " + Math.max(1, need / 2 / 60) + "–" + Math.max(2, need / 60) + " minutes, one symbol at a time.",
            "Download prices", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        fetchDone = 0; fetchTotal = syms.size(); drawStatus(); drawSelBar();
        app.priceService().refresh(syms, false, (d, n) -> { fetchDone = d; fetchTotal = n; drawStatus(); }, (got, failed) -> {
            fetchDone = -1; drawStatus();
            app.toast("Prices ready for " + got.size() + (failed.isEmpty() ? "" : "; none found for " + failed.size() + (failed.size() <= 5 ? " (" + String.join(", ", failed) + ")" : "")), null);
            if (app.section().equals("directory")) drawResults();
        });
    }
    /** A custom screen that ranks exactly the selected symbols, opened on Picks. */
    private void toScreen() {
        Screen sc = new Screen(); sc.name = "From Directory (" + selected.size() + ")"; sc.extra.addAll(selected); sc.sort = "score";
        s().screens.add(sc); app.changed();
        com.signaldesk.store.UiPrefs.put("picks.list", "screen:" + sc.id);
        app.navigate("picks");
        app.toast("Made a screen of " + selected.size() + " symbols. Edit its rules on Picks.", null);
    }
}
