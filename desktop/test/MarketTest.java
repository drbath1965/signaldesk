import com.signaldesk.model.*;
import com.signaldesk.store.*;
import com.signaldesk.ui.*;
import com.signaldesk.ui.views.Screens;
import java.util.*;
import javax.swing.SwingUtilities;
/** Whole-market snapshot download and parsing, whole-market screens, and the "under $X" finder's filters. */
public class MarketTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  public static void main(String[] a) throws Exception {
    MarketSnapshot m = new MarketSnapshot(AppPaths.root());
    check(m.isEmpty() && m.stale(), "starts empty and stale");
    m.refresh();
    System.out.println("  " + m.all().size() + " stocks; sectors " + m.sectors());
    MarketSnapshot.Row brk = m.get("BRK-B"), f = m.get("F"), nio = m.get("NIO"), aapl = m.get("AAPL");
    check(brk != null && brk.exchange().equals("NYSE") && brk.marketCap() > 9e11, "BRK/B is read as BRK-B on NYSE with its market value");
    check(f != null && Math.abs(f.price() - 11.8) < 1e-9 && f.volume() == 60e6 && f.sector().equals("Consumer Discretionary") && Math.abs(f.changePct() + 0.011) < 1e-9, "prices like $11.80, volumes and -1.10% changes parse");
    check(aapl != null && aapl.name().equals("AAPL Holdings Inc.") || aapl != null && !aapl.name().endsWith("Common Stock"), "the trailing 'Common Stock' is trimmed from names");
    check(m.get("NOPX") == null, "rows without a price are skipped");
    check(nio != null && nio.country().equals("China"), "country is kept");
    MarketSnapshot again = new MarketSnapshot(AppPaths.root());
    check(again.all().size() == m.all().size() && !again.stale() && again.get("F").marketCap() == 47e9, "the saved copy reloads");

    SwingUtilities.invokeAndWait(() -> Theme.install(false));
    System.setProperty("signaldesk.offline", "true");
    Studio s = Studio.fresh(); MainFrame[] fr = new MainFrame[1];
    SwingUtilities.invokeAndWait(() -> fr[0] = new MainFrame(s, new StudioStore(AppPaths.studioFile()), new PriceStore(AppPaths.pricesDir()), null));
    Screen u = Screen.underPrice(20);
    List<MarketSnapshot.Row> mm = Screens.marketMatches(fr[0], u);
    List<String> syms = new ArrayList<>(); for (MarketSnapshot.Row r : mm) syms.add(r.symbol());
    System.out.println("  under $20: " + syms);
    check(mm.size() == 16 && syms.get(0).equals("F"), "under $20 finds the 16 US stocks with enough size and volume, largest first");
    check(!syms.contains("NIO") && !syms.contains("NOK") && !syms.contains("TINY") && !syms.contains("THIN"), "foreign, tiny and thinly traded stocks are left out");
    for (MarketSnapshot.Row r : mm) if (r.price() > 20 || r.marketCap() < 300e6 || r.volume() < 500e3) { check(false, "every match obeys the limits: " + r.symbol()); break; }
    u.rankTop = 5; check(Screens.symbols(fr[0], u).size() == 5, "only the largest N are sent for ranking");
    Screen fin = Screen.blank(); fin.lists.clear(); fin.market = true; fin.sectors.add("Finance"); fin.mExchanges.add("NYSE"); fin.minCap = 100e9;
    List<String> big = new ArrayList<>(); for (MarketSnapshot.Row r : Screens.marketMatches(fr[0], fin)) big.add(r.symbol());
    check(big.equals(List.of("BRK-B", "JPM", "BAC")), "sector + exchange + market value filters combine (" + big + ")");
    System.out.println("  " + Screens.describe(Screen.underPrice(20)));
    Screen rt = Screen.from(Screen.underPrice(12.5).toJson());
    check(rt.market && rt.maxPrice == 12.5 && rt.minCap == 300e6 && rt.usOnly && rt.rankTop == 60 && rt.id.equals(Screen.UNDER_ID), "a whole-market screen saves and reloads");
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
}
