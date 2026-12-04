import com.signaldesk.ui.*;
import com.signaldesk.model.*;
import com.signaldesk.store.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;
/** Screenshots of every section. Downloads from the mock first, then runs offline so nothing moves while shooting. */
public class Shots {
  static Component find(Container c, Class<?> k) { for (Component x : c.getComponents()) { if (k.isInstance(x)) return x; if (x instanceof Container cc) { Component r = find(cc, k); if (r != null) return r; } } return null; }
  static java.util.List<Component> allButtons(Container c) { java.util.List<Component> l = new ArrayList<>(); for (Component x : c.getComponents()) { l.add(x); if (x instanceof Container cc) l.addAll(allButtons(cc)); } return l; }
  public static void main(String[] a) throws Exception {
    String out = a[0]; boolean dark = a.length > 1 && !a[1].equals("light");
    StudioStore store = new StudioStore(AppPaths.studioFile()); PriceStore prices = new PriceStore(AppPaths.pricesDir());
    Studio s = Studio.fresh(); s.theme = a.length > 1 ? a[1] : "light";
    Set<String> need = new LinkedHashSet<>(s.watchlist);
    for (String[] ix : Universe.INDEXES) need.add(ix[0]);
    need.add("^GSPC"); need.addAll(Universe.ALL.get(0).symbols()); need.addAll(Universe.find("dividends").symbols()); need.add("KO");
    for (String sym : need) {
      String c = PriceStore.clean(sym);
      if (prices.get(c) == null) { PriceDownloader.Result r = PriceDownloader.download(c, null); prices.put(r.series(), r.name(), r.fetched(), r.type()); }
    }
    // a practice portfolio a few weeks old
    var spx = prices.get("^GSPC"); int n = spx.size();
    String d0 = spx.dates().get(n - 30), d1 = spx.dates().get(n - 18), d2 = spx.dates().get(n - 6);
    s.practice.started = d0;
    s.practice.trades.add(new Practice.Trade(d0, "VOO", true, 60, prices.get("VOO").close()[prices.get("VOO").dates().indexOf(d0)]));
    s.practice.trades.add(new Practice.Trade(d0, "AAPL", true, 80, prices.get("AAPL").close()[prices.get("AAPL").dates().indexOf(d0)]));
    s.practice.trades.add(new Practice.Trade(d1, "BTC-USD", true, 0.15, prices.get("BTC-USD").close()[prices.get("BTC-USD").dates().indexOf(d1)]));
    s.practice.trades.add(new Practice.Trade(d2, "AAPL", false, 30, prices.get("AAPL").close()[prices.get("AAPL").dates().indexOf(d2)]));
    if (a.length > 2 && (a[2].contains("strat") || a[2].contains("research-f"))) {   // what the Strategies page needs
      MarketSnapshot ms = new MarketSnapshot(AppPaths.root()); ms.refresh(); new Fundamentals(AppPaths.root()).refresh(null);
      Set<String> more = new LinkedHashSet<>(Universe.find("dow").symbols()); for (MarketSnapshot.Row r : ms.all()) more.add(r.symbol());
      for (String c : more) if (prices.get(c) == null) { try { PriceDownloader.Result r = PriceDownloader.download(c, null); prices.put(r.series(), r.name(), r.fetched(), r.type()); } catch (Exception ex) { System.out.println("skip " + c); } }
    }
    if (a.length > 2 && a[2].contains("alerts")) {   // a few alerts and notifications to show
      com.signaldesk.model.Alert p1 = com.signaldesk.model.Alert.price("AAPL", 250, 230); p1.seen.put("last", "231.40");
      com.signaldesk.model.Alert p2 = com.signaldesk.model.Alert.price("VOO", 480, 500); p2.on = false; p2.fired = 1; p2.lastFired = java.time.LocalDate.now() + " 10:42:00";
      com.signaldesk.model.Alert c1 = com.signaldesk.model.Alert.call("MSFT"); c1.seen.put("call", "HOLD"); c1.fired = 2; c1.lastFired = java.time.LocalDate.now().minusDays(1) + " 15:05:00";
      com.signaldesk.model.Alert k1 = com.signaldesk.model.Alert.crypto("*", "4H");
      com.signaldesk.model.Alert b1 = com.signaldesk.model.Alert.bot("SPY", "trend", "1H"); b1.seen.put("state", "WATCHING");
      s.alerts.addAll(java.util.List.of(p1, c1, k1, b1, p2));
      String[][] ns = {{"VOO fell to $480.00", "Vanguard S&P 500 ETF is at $479.62, at or below your alert level of $480.00. This alert is now off.", "down", "10:42"},
        {"ETH-USD: Crypto Trend buy signal (4H)", "Buy at $3,412.80 on the 2026-12-04 08:00 bar. EMA 21 crossed above EMA 50.", "up", "08:01"},
        {"MSFT: call changed to Hold", "Was Buy. Uptrend in place but no fresh entry.", "", "y15:05"}};
      for (String[] x : ns) { com.signaldesk.model.Notice nt = new com.signaldesk.model.Notice(); nt.title = x[0]; nt.text = x[1]; nt.tone = x[2];
        nt.time = (x[3].startsWith("y") ? java.time.LocalDate.now().minusDays(1) + " " + x[3].substring(1) : java.time.LocalDate.now() + " " + x[3]) + ":00"; nt.read = x[3].startsWith("y"); s.notices.add(nt); }
    }
    s.lessons.put("stocks", 1.0); s.lessons.put("funds", 2 / 3.0); s.lessons.put("crypto", 1 / 3.0);
    s.screens.add(Screen.templates().get(0));
    System.setProperty("signaldesk.offline", "true");
    String mode = a.length > 1 ? a[1] : "light";
    SwingUtilities.invokeAndWait(() -> { Theme.install(mode); });
    MainFrame[] f = new MainFrame[1];
    SwingUtilities.invokeAndWait(() -> { f[0] = new MainFrame(s, store, prices, null); f[0].setSize(1440, 960); f[0].setVisible(true); });
    String[] secs = a.length > 2 ? a[2].split(",") : new String[]{"markets", "research", "picks", "practice", "learn", "lesson", "glossary", "backlog", "data"};
    for (String sec : secs) {
      SwingUtilities.invokeAndWait(() -> {
        switch (sec) {
          case "research" -> f[0].analyze("AAPL");
          case "lesson" -> f[0].learn("lesson:risk");
          case "glossary" -> f[0].learn("term:beta");
          case "research-ko" -> f[0].analyze("KO");
          case "under", "under-editor" -> {
            try {
              f[0].market().refresh();
              com.signaldesk.model.Screen u = com.signaldesk.model.Screen.underPrice(20); s.screens.add(0, u);
              for (String x : com.signaldesk.ui.views.Screens.symbols(f[0], u)) if (prices.get(x) == null) { PriceDownloader.Result r = PriceDownloader.download(x, null); prices.put(r.series(), r.name(), r.fetched(), r.type()); }
            } catch (Exception ex) { ex.printStackTrace(); }
            UiPrefs.put("picks.list", "screen:" + com.signaldesk.model.Screen.UNDER_ID); f[0].navigate("picks");
            if (sec.equals("under-editor")) SwingUtilities.invokeLater(() -> { for (Component c : allButtons(f[0].getContentPane())) if (c instanceof AbstractButton b && b.getText().equals("Edit rules")) { b.doClick(); break; } });
          }
          case "directory" -> { try { f[0].listings().refresh(null); } catch (Exception ex) { ex.printStackTrace(); } f[0].navigate("directory"); }
          case "directory-q" -> { f[0].navigate("directory"); }
          case "crypto-4h" -> { f[0].studio().crypto.tf = "4H"; f[0].crypto("SOL-USD"); }
          case "workspace" -> { com.signaldesk.ui.views.WorkspaceView.preset("AAPL", "1D"); f[0].navigate("workspace"); }
          case "ws-1h" -> { com.signaldesk.ui.views.WorkspaceView.preset("BTC-USD", "1H"); f[0].navigate("workspace"); }
          case "ws-5m" -> { com.signaldesk.ui.views.WorkspaceView.preset("MSFT", "5m"); f[0].navigate("workspace"); }
          case "dividends" -> { UiPrefs.put("picks.list", "dividends"); f[0].navigate("picks"); }
          case "screen" -> { UiPrefs.put("picks.list", "screen:" + s.screens.get(0).id); f[0].navigate("picks"); }
          case "editor" -> { UiPrefs.put("picks.list", "screen:" + s.screens.get(0).id); f[0].navigate("picks");
              SwingUtilities.invokeLater(() -> { for (Component c : allButtons(f[0].getContentPane())) if (c instanceof AbstractButton b && b.getText().equals("Edit rules")) { b.doClick(); break; } }); }
          case "learn" -> f[0].learn("lesson:none");
          case "strategies" -> f[0].strategies("magic:run");
          case "alerts" -> f[0].alerts(null);
          case "alerts-new" -> f[0].alerts("new:ETH-USD:BOT:4H:crypto");
          case "strat-mom" -> f[0].strategies("momentum:run");
          case "strat-dogs" -> f[0].strategies("dogs:run");
          case "research-f" -> { try { f[0].fundamentals().refresh(null); } catch (Exception ex) { ex.printStackTrace(); } f[0].analyze("F"); }
          default -> f[0].navigate(sec);
        }
      });
      Thread.sleep(sec.startsWith("strat") ? 5000 : sec.startsWith("research") ? 1500 : sec.startsWith("w") || sec.startsWith("crypto") ? 6000 : 600);
      if (sec.endsWith("editor")) {
        Thread.sleep(800);
        SwingUtilities.invokeAndWait(() -> {
          for (Window w : Window.getWindows()) if (w instanceof JDialog d && d.isVisible()) {
            try { BufferedImage img = new BufferedImage(d.getContentPane().getWidth(), d.getContentPane().getHeight(), BufferedImage.TYPE_INT_RGB);
              Graphics2D g = img.createGraphics(); d.getContentPane().printAll(g); g.dispose();
              ImageIO.write(img, "png", new File(out + "/" + sec + (dark ? "-" + a[1] : "") + ".png")); } catch (Exception e) { e.printStackTrace(); }
            d.dispose();
          }
        });
        continue;
      }
      SwingUtilities.invokeAndWait(() -> {
        try {
          JScrollPane sp = (JScrollPane) find(f[0].getContentPane(), JScrollPane.class);
          JComponent view = (JComponent) sp.getViewport().getView();
          int w = sp.getViewport().getWidth();
          for (int i = 0; i < 3; i++) { view.setSize(w, view.getPreferredSize().height); view.validate(); }
          int h = view.getHeight();
          Component side = f[0].getContentPane().getComponent(0);
          BufferedImage img = new BufferedImage(side.getWidth() + w, Math.max(h, side.getHeight()), BufferedImage.TYPE_INT_RGB);
          Graphics2D g = img.createGraphics(); g.setColor(Theme.T.paper); g.fillRect(0, 0, img.getWidth(), img.getHeight());
          side.printAll(g);
          g.translate(side.getWidth(), 0); view.printAll(g); g.dispose();
          ImageIO.write(img, "png", new File(out + "/" + sec + (dark ? "-" + a[1] : "") + ".png"));
        } catch (Exception e) { e.printStackTrace(); }
      });
    }
    System.exit(0);
  }
}
