import com.signaldesk.model.*;
import com.signaldesk.signals.*;
import com.signaldesk.store.*;
import com.signaldesk.ui.*;
import com.signaldesk.ui.views.StrategyBook;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import javax.swing.SwingUtilities;
/** The nine strategies pick by their stated rules, and the backtests are internally consistent. */
public class StrategyTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  public static void main(String[] a) throws Exception {
    SwingUtilities.invokeAndWait(() -> Theme.install(false));
    Studio s = Studio.fresh(); MainFrame[] fr = new MainFrame[1];
    System.setProperty("signaldesk.offline", "true");   // no launch-time downloads; this test fetches what it needs
    SwingUtilities.invokeAndWait(() -> fr[0] = new MainFrame(s, new StudioStore(AppPaths.studioFile()), new PriceStore(AppPaths.pricesDir()), null));
    MainFrame app = fr[0];
    app.market().refresh(); app.fundamentals().refresh(null);
    List<String> top = StrategyBook.universe(app, "top100"), dow = StrategyBook.universe(app, "dow");
    System.out.println("  top100 = " + top.size() + " " + top);
    check(top.get(0).equals("AAPL") && !top.contains("NIO") && !top.contains("NOK"), "Largest N comes from the market data by value, US companies only");
    check(dow.size() == 30 && dow.contains("NVDA"), "Dow 30 universe");
    Set<String> all = new LinkedHashSet<>(top); all.addAll(dow); all.add(Universe.BENCHMARK);
    CountDownLatch done = new CountDownLatch(1);
    SwingUtilities.invokeLater(() -> app.priceService().refresh(new ArrayList<>(all), false, null, (got, failed) -> { System.out.println("  prices: " + got.size() + " got, failed " + failed); done.countDown(); }));
    done.await();
    List<String> uni = new ArrayList<>(new LinkedHashSet<String>() {{ addAll(top); addAll(dow); }});

    // momentum: sorted by 12-1 month return, and it's the top of the universe
    StrategyBook.Result m = StrategyBook.run(app, StrategyBook.find("momentum"), uni);
    double prev = Double.POSITIVE_INFINITY, worstPicked = Double.POSITIVE_INFINITY; boolean sorted = true;
    for (StrategyBook.Pick p : m.picks()) { double v = mom(app, p.symbol()); if (v > prev + 1e-12) sorted = false; prev = v; worstPicked = Math.min(worstPicked, v); }
    int better = 0; for (String x : uni) if (!m.picks().stream().anyMatch(p -> p.symbol().equals(x)) && app.priceService().analysis(x) != null && mom(app, x) > worstPicked) better++;
    check(m.picks().size() == 10 && sorted && better == 0, "momentum picks the 10 best 12-1 month returns, best first");
    StrategyBook.Result lv = StrategyBook.run(app, StrategyBook.find("lowvol"), uni);
    prev = -1; sorted = true; for (StrategyBook.Pick p : lv.picks()) { double v = app.priceService().analysis(p.symbol()).stats().vol1y; if (v < prev) sorted = false; prev = v; }
    check(lv.picks().size() == 10 && sorted, "low volatility picks the calmest, calmest first");
    StrategyBook.Result dg = StrategyBook.run(app, StrategyBook.find("dogs"), dow);
    System.out.println("  dogs: " + names(dg));
    check(dg.picks().size() == 10 && dg.picks().get(0).symbol().equals("VZ") && dg.picks().stream().allMatch(p -> dow.contains(p.symbol())), "Dogs of the Dow: 10 highest yields from the Dow, VZ first");
    StrategyBook.Result gr = StrategyBook.run(app, StrategyBook.find("divgrowth"), uni);
    System.out.println("  dividend growers: " + names(gr) + " " + gr.picks().stream().map(p -> p.cols().get("Years of increases")).toList());
    check(names(gr).containsAll(List.of("KO", "PG", "MCD")) && gr.picks().stream().allMatch(p -> Integer.parseInt(p.cols().get("Years of increases").replace("+", "")) >= 10), "dividend growers finds the companies that raise every year (KO, PG, MCD), all 10+ years");

    StrategyBook.Result v = StrategyBook.run(app, StrategyBook.find("value"), uni);
    System.out.println("  value: " + names(v));
    check(v.picks().stream().anyMatch(p -> p.symbol().equals("F")) && v.picks().stream().allMatch(p -> Double.parseDouble(p.cols().get("P/E")) > 0), "value picks profitable companies and includes the cheap one (F)");
    StrategyBook.Result mg = StrategyBook.run(app, StrategyBook.find("magic"), uni);
    System.out.println("  magic: " + names(mg));
    check(!mg.picks().isEmpty() && mg.picks().stream().noneMatch(p -> Set.of("JPM", "BAC", "BRK-B").contains(p.symbol())), "the Magic Formula leaves out financial companies");
    StrategyBook.Result q = StrategyBook.run(app, StrategyBook.find("quality"), uni);
    check(q.picks().stream().allMatch(p -> Double.parseDouble(p.cols().get("Debt / equity")) <= 1.5), "quality keeps debt to equity at 1.5 or under (" + names(q) + ")");
    StrategyBook.Result fs = StrategyBook.run(app, StrategyBook.find("fscore"), uni);
    System.out.println("  F-score: " + names(fs) + " " + fs.notes());
    check(fs.picks().stream().anyMatch(p -> p.symbol().equals("F")) && fs.picks().stream().allMatch(p -> Integer.parseInt(p.cols().get("F-score").split("/")[0]) >= 7), "F-score picks cheap companies scoring 7+, including F (9/9)");
    StrategyBook.Result cs = StrategyBook.run(app, StrategyBook.find("canslim"), uni);
    System.out.println("  CAN SLIM: " + names(cs) + " " + cs.notes());
    check(!cs.notes().isEmpty() && cs.notes().get(0).startsWith("M:"), "CAN SLIM reports the market test");

    // backtests
    for (String id : List.of("momentum", "lowvol", "dogs", "divgrowth")) {
      StrategyBook.Def d = StrategyBook.find(id); List<String> u = d.fixedUniverse() != null ? dow : uni;
      StrategyBook.Backtest b = StrategyBook.backtest(app, d, u);
      boolean inc = true; for (int i = 1; i < b.dates().length; i++) if (b.dates()[i].compareTo(b.dates()[i - 1]) <= 0) inc = false;
      boolean yearly = id.equals("dogs") || id.equals("divgrowth");
      System.out.println(String.format(Locale.US, "  %-9s %s→%s %3d rebalances  strategy %+.1f%%/yr dd %.0f%%   universe %+.1f%%/yr dd %.0f%%", id, b.from(), b.to(), b.rebalances(), b.cagr() * 100, b.dd() * 100, b.uCagr() * 100, b.uDd() * 100));
      check(inc && b.strategy().length == b.universe().length && b.strategy()[0] == 1 && (yearly ? b.rebalances() >= 10 && b.rebalances() <= 12 : b.rebalances() >= 119 && b.rebalances() <= 122), id + " backtest: 10 years, " + (yearly ? "yearly" : "monthly") + " steps");
      // holding every stock must equal the universe line
      StrategyBook.Def allIn = new StrategyBook.Def(d.id(), d.name(), d.family(), d.needs(), d.source(), d.idea(), d.rules(), d.evidence(), d.caveats(), d.fixedUniverse(), 10000, true, d.term());
      if (!id.equals("divgrowth") && !id.equals("dogs")) { StrategyBook.Backtest bb = StrategyBook.backtest(app, allIn, u); check(Math.abs(bb.strategy()[bb.strategy().length - 1] - bb.universe()[bb.universe().length - 1]) < 1e-9, id + ": holding everything matches the universe exactly"); }
    }
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
  static double mom(MainFrame app, String s) { double[] c = app.priceService().analysis(s).series().close(); int L = c.length - 1; return c[L - 21] / c[L - 252] - 1; }
  static List<String> names(StrategyBook.Result r) { return r.picks().stream().map(StrategyBook.Pick::symbol).toList(); }
}
