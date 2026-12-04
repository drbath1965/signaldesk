import com.signaldesk.store.*;
import java.util.*;
/** SEC fundamentals: ticker map, frames download, tag fallbacks, saved copy, and the ratios and F-score worked out from them. */
public class FundamentalsTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  static boolean near(double a, double b) { return Math.abs(a - b) <= 1e-6 * Math.max(1, Math.abs(b)); }
  public static void main(String[] a) throws Exception {
    Fundamentals f = new Fundamentals(AppPaths.root());
    check(f.isEmpty() && f.stale(), "starts empty and stale");
    int[] last = {0, 0};
    f.refresh((d, n) -> { last[0] = d; last[1] = n; });
    System.out.println("  " + f.size() + " companies for " + f.year() + "; progress ended at " + last[0] + "/" + last[1]);
    check(f.year() == 2025 && f.size() == 45, "downloads every company with a ticker for the latest full year (45, year 2025)");
    check(last[0] == last[1] && last[1] > 20, "progress counts every frame request");
    check(f.get("GOOG") == null && f.get("GOOGL") != null, "a company with two share classes is filed under its first ticker");
    check(f.get("BRK-B") != null, "BRK-B keeps its dash");
    Fundamentals.Co ko = f.get("KO");
    check(ko != null && ko.revenue[0] > 0 && ko.revenue[1] > 0, "revenue falls back to the newer revenue tag when Revenues isn't reported (KO)");
    check(Double.isNaN(f.get("JPM").grossProfit[0]), "a bank without gross profit is left blank, not zero");
    Fundamentals.Co F = f.get("F");
    check(F.netIncome[0] == 8e9 && F.netIncome[1] == 5e9 && F.equity[0] == 60e9 && F.eps[0] == 2.0, "latest and prior year line up (F: $8B vs $5B net income)");

    Fundamentals.Ratios r = Fundamentals.ratios(F, 11.8, 47e9);
    System.out.println("  F: " + r);
    check(near(r.pe(), 5.9) && near(r.pb(), 47e9 / 60e9) && near(r.roe(), 8e9 / 60e9), "P/E, price-to-book and ROE");
    check(near(r.debtToEquity(), 95e9 / 60e9) && near(r.currentRatio(), 110.0 / 90) && near(r.grossMargin(), 30.0 / 185) && near(r.opMargin(), 11.0 / 185), "debt to equity, current ratio and margins");
    check(near(r.revenueGrowth(), 185.0 / 176 - 1) && near(r.epsGrowth(), 0.6), "revenue and EPS growth against the year before");
    check(near(r.earningsYield(), 11e9 / (47e9 + 95e9 - 25e9)), "earnings yield = operating income / enterprise value");
    check(near(r.returnOnCapital(), 11e9 / ((110e9 - 25e9 - 90e9 > 0 ? 110e9 - 25e9 - 90e9 : 0) + 40e9)), "return on capital = operating income / (working capital ex cash + fixed assets)");
    check(r.fScore() == 9 && r.fKnown() == 9, "an improving company passes all nine F-score tests (" + r.fScore() + "/" + r.fKnown() + ")");
    Fundamentals.Ratios rj = Fundamentals.ratios(f.get("JPM"), 200, Double.NaN);
    check(rj.fKnown() < 9 && Double.isNaN(rj.grossProfitability()), "tests that need missing figures are skipped, not failed (JPM " + rj.fScore() + "/" + rj.fKnown() + ")");
    check(Fundamentals.FSCORE_TESTS.length == 9, "nine F-score tests are described");

    Fundamentals again = new Fundamentals(AppPaths.root());
    check(again.size() == f.size() && again.year() == 2025 && !again.stale() && again.get("F").cfo[1] == 9e9 && Double.isNaN(again.get("JPM").grossProfit[0]), "the saved copy reloads, blanks included");
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
}
