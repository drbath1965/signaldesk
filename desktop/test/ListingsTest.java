import com.signaldesk.store.*;
import java.util.*;
/** Symbol directory: download from the mock, parse, classify, map to Yahoo symbols, save and reload. */
public class ListingsTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  public static void main(String[] a) throws Exception {
    Listings L = new Listings(AppPaths.root());
    check(L.all().isEmpty() && L.stale(), "starts empty and stale");
    L.refresh(null);
    List<Listings.Entry> all = L.all();
    System.out.println("  " + all.size() + " listings, by exchange " + L.countBy(true) + ", by type " + L.countBy(false));
    Listings.Entry aapl = L.find("AAPL"), brk = L.find("BRK-B"), qqq = L.find("QQQ"), voo = L.find("VOO"), vfiax = L.find("VFIAX");
    check(aapl != null && aapl.name().equals("Apple Inc.") && aapl.exchange().equals("Nasdaq") && aapl.kind() == Listings.Kind.STOCK, "AAPL is a Nasdaq stock named Apple Inc.");
    check(brk != null && brk.exchange().equals("NYSE") && brk.kind() == Listings.Kind.STOCK, "BRK.B is saved as Yahoo's BRK-B, a NYSE stock");
    check(qqq != null && qqq.kind() == Listings.Kind.ETF && voo != null && voo.kind() == Listings.Kind.ETF && voo.exchange().equals("NYSE Arca"), "QQQ and VOO are ETFs (VOO on NYSE Arca)");
    check(vfiax != null && vfiax.kind() == Listings.Kind.FUND && vfiax.detail().equals("Vanguard"), "VFIAX is a Vanguard mutual fund");
    check(L.find("VMFXX") == null && L.find("ANNUX") == null, "money market funds and annuities are left out");
    check(L.find("ZXZZT") == null && L.find("CBOE1") == null, "test issues are left out");
    Listings.Entry pref = L.find("BAC-PK"), w = L.find("ABCDW"), ws = L.find("XYZ-WT"), u = L.find("ABCDU");
    check(pref != null && pref.kind() == Listings.Kind.OTHER && pref.detail().equals("Preferred"), "BAC$K becomes BAC-PK, a preferred");
    check(w != null && w.detail().equals("Warrant") && ws != null && ws.detail().equals("Warrant") && u != null && u.detail().equals("Unit"), "warrants (ABCDW, XYZ.WS → XYZ-WT) and units are marked Other");
    check(L.find("T") != null && L.find("T").kind() == Listings.Kind.STOCK, "AT&T (a name with no share description) is still a stock");
    Listings again = new Listings(AppPaths.root());
    check(again.all().size() == all.size() && !again.stale() && again.find("BRK-B") != null, "the saved copy reloads (" + again.all().size() + " listings)");
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
}
