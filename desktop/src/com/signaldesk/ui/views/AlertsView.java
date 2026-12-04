package com.signaldesk.ui.views;

import com.signaldesk.calc.Dates;
import com.signaldesk.model.Alert;
import com.signaldesk.model.Notice;
import com.signaldesk.signals.*;
import com.signaldesk.store.PriceStore;
import com.signaldesk.store.UiPrefs;
import com.signaldesk.ui.*;
import java.awt.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * Alerts: set a price level, a change in today's call, a Crypto Trend signal or a bot setting up, and see the
 * ones that went off. Checking happens in the background on every page while Signal Desk is open.
 */
public final class AlertsView extends View {
    private final Slot form = new Slot(), list = new Slot(), inbox = new Slot(), settings = new Slot();
    private String symbol = "", tfLabel = "1D", bot = "trend";
    private Alert.Kind kind = Alert.Kind.PRICE;
    private boolean allCoins;
    private JTextField symField, levelField;
    private final Set<String> fresh = new HashSet<>();   // notices that were unread when the page opened
    private boolean showAll;

    public AlertsView(MainFrame app, String arg) {
        super(app);
        // "new:SYM", "new:SYM:KIND", "new:SYM:KIND:TF" or "new:SYM:BOT:TF:botId"
        if (arg != null && arg.startsWith("new:")) {
            String[] p = arg.split(":");
            if (p.length > 1) symbol = p[1];
            if (p.length > 2) try { kind = Alert.Kind.valueOf(p[2]); } catch (Exception ignored) {}
            if (p.length > 3) tfLabel = p[3];
            if (p.length > 4) bot = p[4];
            if (symbol.equals(Alert.ALL_COINS)) { allCoins = true; symbol = ""; }
        } else {
            symbol = UiPrefs.get("alerts.sym", "");
        }
    }

    @Override public JComponent build() {
        for (Notice n : s().notices) if (!n.read) { fresh.add(n.id); n.read = true; }
        if (!fresh.isEmpty()) SwingUtilities.invokeLater(app::noticesChanged);
        Ui.VBox root = new Ui.VBox(16);
        root.add(Kit.head("Alerts", "Know when something happens",
            "Get a notice when a price reaches a level, today's call changes, Crypto Trend gives a signal, or a bot sets up. Signal Desk checks about once a minute on every page while it's open.",
            Help.q(app, "alerts")));
        Ui.VBox main = new Ui.VBox(16);
        if (!fresh.isEmpty()) { main.add(inbox); main.add(form); main.add(list); }
        else { main.add(form); main.add(list); main.add(inbox); }
        root.add(Ui.rail(Ui.top(main), Ui.top(settings), 300));
        drawForm(); refresh();
        return root;
    }

    @Override public void refresh() { drawList(); drawInbox(); drawSettings(); }

    // ------------------------------------------------------------------ new alert
    private void drawForm() {
        Theme t = Theme.T;
        Ui.Card c = Kit.card("New alert", null);
        Alert.Kind[] kinds = Alert.Kind.values();
        c.add(Ui.seg(new String[]{"Price level", "Call changes", "Crypto signal", "Bot signal"}, Arrays.asList(kinds).indexOf(kind),
            i -> { keepSymbol(); kind = kinds[i]; if (kind == Alert.Kind.CRYPTO && !Set.of("1H", "4H", "1D").contains(tfLabel)) tfLabel = "4H"; drawForm(); }), false);
        c.add(Ui.para(switch (kind) {
            case PRICE -> "Tells you once when the price reaches your level, rising or falling, then switches itself off. Uses the latest price, refreshed at least every two minutes.";
            case CALL -> "Tells you whenever the Research page's call for this symbol changes between Buy, Sell, Hold and Wait, using your Research strategy settings.";
            case CRYPTO -> "Tells you when the Crypto Trend strategy gives a new buy or sell on a finished bar, the same signals as the Crypto page.";
            case BOT -> "Tells you when a Workspace bot turns Ready (a buy signal) or Exit (a sell signal) on this symbol. It doesn't trade; switch a bot on in the Workspace for that.";
        }, Theme.body(13f), t.muted));

        Ui.HBox row = new Ui.HBox(10);
        symField = Ui.field(symbol, 9); symField.setFont(Theme.mono(14f)); symField.setPreferredSize(new Dimension(130, 32));
        if (kind == Alert.Kind.CRYPTO) {
            row.add(Ui.seg(new String[]{"One coin", "Every coin"}, allCoins ? 1 : 0, i -> { keepSymbol(); allCoins = i == 1; drawForm(); }));
            if (!allCoins) { if (symbol.isBlank() || !symbol.endsWith("-USD")) symField.setText("BTC-USD"); row.add(symField); }
            String[] tfs = {"1H", "4H", "1D"};
            row.add(Ui.text("on", Theme.body(13f), t.muted));
            row.add(Ui.seg(tfs, Math.max(0, Arrays.asList(tfs).indexOf(tfLabel)), i -> { keepSymbol(); tfLabel = tfs[i]; }));
        } else {
            row.add(Ui.text("Symbol", Theme.body(13f), t.muted)); row.add(symField);
        }
        if (kind == Alert.Kind.PRICE) {
            double now = price(symbol);
            levelField = Ui.field(Double.isNaN(now) ? "" : plain(now), 8); levelField.setFont(Theme.mono(14f)); levelField.setHorizontalAlignment(JTextField.RIGHT); levelField.setPreferredSize(new Dimension(110, 32));
            row.add(Ui.text("reaches  $", Theme.body(13f), t.muted)); row.add(levelField);
        }
        if (kind == Alert.Kind.BOT) {
            Opt[] bots = Bots.ALL.stream().map(b -> new Opt(b.id, b.name)).toArray(Opt[]::new);
            JComboBox<Opt> bc = Ui.combo(bots, Opt.find(bots, bot));
            bc.addActionListener(e -> { keepSymbol(); bot = ((Opt) bc.getSelectedItem()).key(); Bots.Bot b = Bots.find(bot); if (b != null && !b.works(Timeframe.of(tfLabel))) tfLabel = b.best.split("[ ,]")[0]; drawForm(); });
            Opt[] tfs = Arrays.stream(Timeframe.values()).map(x -> new Opt(x.label, x.label)).toArray(Opt[]::new);
            JComboBox<Opt> tc = Ui.combo(tfs, Opt.find(tfs, Timeframe.of(tfLabel).label));
            tc.addActionListener(e -> tfLabel = ((Opt) tc.getSelectedItem()).key());
            row.add(bc); row.add(Ui.text("on", Theme.body(13f), t.muted)); row.add(tc);
        }
        row.add(Ui.primary("Create alert", this::create));
        row.glue();
        c.add(row, false);
        if (kind == Alert.Kind.PRICE) {
            double now = price(symbol);
            c.add(Ui.hint(Double.isNaN(now) ? "Type a ticker such as AAPL, VOO or BTC-USD and the level to watch for. It fires going up if the level is above today's price, going down if below."
                : symbol + " is at " + px(now) + " now. A level above that fires on the way up; below it, on the way down."));
        }
        if (kind == Alert.Kind.BOT) { Bots.Bot b = Bots.find(bot); if (b != null) c.add(Ui.hint(b.name + ": " + b.about + (b.best.equalsIgnoreCase("any") ? " Works on any timeframe." : " Works best on " + b.best + " charts."))); }
        form.set(c);
        symField.addActionListener(e -> create());
        if (levelField != null) levelField.addActionListener(e -> create());
    }
    private void keepSymbol() { if (symField != null) symbol = PriceStore.clean(symField.getText()); }

    private double price(String sym) {
        if (sym == null || sym.isBlank()) return Double.NaN;
        PriceSeries p = app.prices().get(PriceStore.clean(sym)); return p == null ? Double.NaN : p.last();
    }
    static String plain(double v) { return v >= 100 ? String.format(Locale.US, "%.0f", v) : v >= 1 ? String.format(Locale.US, "%.2f", v) : String.format(Locale.US, "%.4f", v); }
    static String px(double v) { return v >= 1 ? String.format(Locale.US, "$%,.2f", v) : String.format(Locale.US, "$%.4f", v); }

    private void create() {
        keepSymbol();
        String sym = kind == Alert.Kind.CRYPTO && allCoins ? Alert.ALL_COINS : symbol;
        if (sym.isBlank()) { app.toast("Type a symbol first.", null); return; }
        UiPrefs.put("alerts.sym", symbol);
        switch (kind) {
            case PRICE -> {
                Double lv = Ui.parse(levelField.getText());
                if (lv == null || lv <= 0) { app.toast("Type the price to watch for.", null); return; }
                PriceSeries have = app.prices().get(sym);
                if (have != null) add(Alert.price(sym, lv, have.last()));
                else app.priceService().fetch(sym, false, s -> add(Alert.price(sym, lv, s.last())), ex -> app.toast("Couldn't find " + sym + ": " + PriceService.explain(ex), null));
            }
            case CALL -> add(Alert.call(sym));
            case CRYPTO -> add(Alert.crypto(sym, tfLabel));
            case BOT -> {
                Bots.Bot b = Bots.find(bot);
                if (b != null && !b.works(Timeframe.of(tfLabel))) { app.toast(b.name + " works on " + b.best + " charts.", null); return; }
                add(Alert.bot(sym, bot, Timeframe.of(tfLabel).label));
            }
        }
    }
    private void add(Alert a) {
        for (Alert x : s().alerts) if (x.sameAs(a)) { x.on = true; app.changed(); app.toast("You already have that alert. It's switched on.", null); return; }
        a.created = java.time.LocalDate.now().toString();
        s().alerts.add(0, a);
        app.changed();
        app.toast("Alert set: " + describe(a), null);
        app.alertRunner().check(a, () -> { if (app.section().equals("alerts")) drawList(); app.saveSoon(); });
        if (a.kind == Alert.Kind.PRICE) drawForm();
    }

    // ------------------------------------------------------------------ your alerts
    /** One line saying what an alert watches. */
    public static String describe(Alert a) {
        return switch (a.kind) {
            case PRICE -> a.symbol + (a.above ? " rises to " : " falls to ") + px(a.level);
            case CALL -> a.symbol + " call changes";
            case CRYPTO -> (a.symbol.equals(Alert.ALL_COINS) ? "Any coin" : a.symbol) + ": Crypto Trend signal on " + a.tf;
            case BOT -> { Bots.Bot b = Bots.find(a.bot); yield a.symbol + ": " + (b == null ? a.bot : b.name) + " Ready or Exit on " + a.tf; }
        };
    }
    private String status(Alert a) {
        if (!a.on) return a.kind == Alert.Kind.PRICE && a.fired > 0 ? "Reached; off" : "Paused";
        return switch (a.kind) {
            case PRICE -> { String l = a.seen.get("last"); double v = l == null ? price(a.symbol) : Double.parseDouble(l);
                yield Double.isNaN(v) ? "Waiting for a price" : px(v) + String.format(Locale.US, " · %.1f%% away", Math.abs(a.level / v - 1) * 100); }
            case CALL -> { String c = a.seen.get("call"); yield c == null ? "Checking…" : "Now " + c.charAt(0) + c.substring(1).toLowerCase(Locale.ROOT); }
            case CRYPTO -> { if (a.symbol.equals(Alert.ALL_COINS)) yield "Watching " + AlertRunner.coins(app).size() + " coins";
                String k = a.seen.get(a.symbol); yield k == null ? "Checking…" : k.equals("none") ? "No signal yet" : "Last: " + k.substring(k.lastIndexOf(' ') + 1) + " " + k.substring(0, k.lastIndexOf(' ')); }
            case BOT -> { String st = a.seen.get("state"); if (st == null) yield "Checking…"; try { yield "Now " + Bots.State.valueOf(st).label; } catch (Exception e) { yield st; } }
        };
    }

    private void drawList() {
        Theme t = Theme.T;
        List<Alert> al = s().alerts;
        Ui.Card c = Kit.card("Your alerts" + (al.isEmpty() ? "" : " (" + al.size() + ")"), al.isEmpty() ? null : Ui.small("Check now", () -> { app.alertRunner().checkAll(); app.toast("Checking your alerts…", null); }));
        if (al.isEmpty()) { c.add(Kit.empty("No alerts yet. Set one above, or use the Alert buttons on Research, Workspace and Crypto.")); list.set(c); return; }
        Kit.Grid g = new Kit.Grid(new String[]{"Alert", "Now", "Went off", "", ""}, new int[]{-200, 170, 160, 76, 86}, "_ll__");
        for (Alert a : al) {
            JLabel what = Ui.text(describe(a), Theme.semibold(13.5f), a.on ? t.ink : t.muted);
            JLabel now = Ui.text(status(a), Theme.body(12.5f), t.muted);
            JLabel went = Ui.text(a.fired == 0 ? "Not yet" : a.fired + (a.fired == 1 ? " time" : " times") + ", " + ago(a.lastFired), Theme.body(12.5f), a.fired == 0 ? t.muted : t.ink);
            Ui.Btn tog = Ui.small(a.on ? "Pause" : a.kind == Alert.Kind.PRICE && a.fired > 0 ? "Re-arm" : "Resume", () -> {
                a.on = !a.on;
                if (a.on && a.kind == Alert.Kind.PRICE) { double v = price(a.symbol); if (!Double.isNaN(v)) a.above = a.level >= v; }
                if (a.on) a.seen.clear();   // start fresh, so a change while paused isn't reported late
                app.changed(); if (a.on) app.alertRunner().check(a, () -> { if (app.section().equals("alerts")) drawList(); });
            });
            Ui.Btn del = Ui.small("Remove", () -> { int i = s().alerts.indexOf(a); s().alerts.remove(a); app.changed(); app.toast("Removed the alert", () -> s().alerts.add(Math.min(i, s().alerts.size()), a)); });
            g.row(() -> open(a.symbol.equals(Alert.ALL_COINS) ? "" : a.symbol, a.kind), what, now, went, tog, del);
        }
        c.add(g);
        list.set(c);
    }

    // ------------------------------------------------------------------ notifications
    private void drawInbox() {
        Theme t = Theme.T;
        List<Notice> ns = s().notices;
        Ui.Card c = Kit.card("Notifications" + (fresh.isEmpty() ? "" : " · " + fresh.size() + " new"), ns.isEmpty() ? null
            : Ui.small("Clear all", () -> { List<Notice> old = new ArrayList<>(ns); ns.clear(); app.noticesChanged(); app.toast("Cleared " + old.size() + " notifications", () -> ns.addAll(old)); }));
        if (ns.isEmpty()) { c.add(Kit.empty("Nothing has gone off yet. Alerts that fire show up here, newest first, and as a desktop notification.")); inbox.set(c); return; }
        Kit.Grid g = new Kit.Grid(new String[]{"", "When", "What happened", ""}, new int[]{14, 130, -300, 70}, "_l_r");
        int shown = 0;
        for (Notice n : ns) {
            if (!showAll && shown == 25) break; shown++;
            boolean isNew = fresh.contains(n.id);
            JComponent dot = isNew ? Ui.dot(n.tone.equals("down") ? t.sell : n.tone.equals("up") ? t.buy : t.accent) : new JLabel();
            Ui.VBox w = new Ui.VBox(1);
            w.add(Ui.text(n.title, isNew ? Theme.semibold(13.5f) : Theme.medium(13.5f), n.tone.equals("down") ? t.sell : n.tone.equals("up") ? t.buy : t.ink), false);
            w.add(Ui.para(n.text, Theme.body(12.5f), t.muted));
            Alert.Kind k = Alert.Kind.PRICE; for (Alert a : s().alerts) if (a.id.equals(n.alertId)) k = a.kind;
            Alert.Kind kk = k;
            g.row(() -> open(n.symbol, kk), dot, Ui.text(when(n.time), Theme.body(12.5f), t.muted), w, Ui.text("Open ›", Theme.medium(12.5f), t.accent));
        }
        c.add(g);
        if (!showAll && ns.size() > 25) c.add(Ui.link("Show all " + ns.size(), () -> { showAll = true; drawInbox(); }), false);
        c.add(Ui.hint("The last " + Notice.KEEP + " are kept."));
        inbox.set(c);
    }
    private void open(String sym, Alert.Kind k) {
        if (sym.isBlank()) { app.crypto(null); return; }
        switch (k) { case CRYPTO -> app.crypto(sym); case BOT -> app.workspace(sym); default -> app.analyze(sym); }
    }
    static String when(String time) {
        if (time == null || time.length() < 16) return time == null ? "" : time;
        String today = java.time.LocalDate.now().toString(), yest = java.time.LocalDate.now().minusDays(1).toString();
        String hm = time.substring(11, 16);
        return time.startsWith(today) ? "Today " + hm : time.startsWith(yest) ? "Yesterday " + hm : Dates.dayLong(time.substring(0, 10)) + " " + hm;
    }
    static String ago(String time) { return when(time).replace("Today ", "today ").replace("Yesterday ", "yesterday "); }

    // ------------------------------------------------------------------ settings
    private void drawSettings() {
        Theme t = Theme.T;
        Ui.Card c = Kit.card("How you're told", null);
        boolean desk = UiPrefs.getBool("alerts.desktop", true), snd = UiPrefs.getBool("alerts.sound", true);
        c.add(Ui.caps("Desktop notification"), false);
        if (AlertRunner.desktopSupported()) c.add(Ui.seg(new String[]{"On", "Off"}, desk ? 0 : 1, i -> UiPrefs.put("alerts.desktop", i == 0)), false);
        else c.add(Ui.hint("This computer doesn't offer desktop notifications to Java apps, so alerts appear in the window and here."));
        c.add(Ui.caps("Sound"), false);
        c.add(Ui.seg(new String[]{"On", "Off"}, snd ? 0 : 1, i -> UiPrefs.put("alerts.sound", i == 0)), false);
        c.add(Ui.hint("A message also appears at the bottom of the window, and the Alerts item in the sidebar shows how many are new."));
        Instant lc = app.alertRunner().lastCheck();
        long on = s().alerts.stream().filter(a -> a.on).count();
        c.add(Ui.caps("Checking"), false);
        c.add(Ui.para(on == 0 ? "No alerts are switched on." : on + (on == 1 ? " alert is" : " alerts are") + " checked about once a minute"
            + (lc == null ? "." : "; last checked " + (Duration.between(lc, Instant.now()).toSeconds() < 60 ? "under a minute ago." : Duration.between(lc, Instant.now()).toMinutes() + " min ago.")), Theme.body(13f), t.ink));
        c.add(Ui.hint("Alerts only run while Signal Desk is open (it can be minimized). Stock prices move during market hours; crypto trades around the clock. Prices can lag the market by a few minutes."));
        settings.set(c);
    }
}
