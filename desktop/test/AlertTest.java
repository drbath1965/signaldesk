import com.signaldesk.json.Json;
import com.signaldesk.model.*;
import com.signaldesk.signals.*;
import com.signaldesk.store.*;
import com.signaldesk.ui.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import javax.swing.SwingUtilities;
/** Alerts: each kind's rule, saving and loading, and an alert going off end to end in a running app. */
public class AlertTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  public static void main(String[] args) throws Exception {
    // price: fires once at the level, in the direction set when it was made, then switches off
    Alert up = Alert.price("AAPL", 200, 190), down = Alert.price("AAPL", 180, 190);
    check(up.above && !down.above, "direction comes from where the price is when the alert is made");
    check(AlertRunner.evalPrice(up, 199.99, "Apple") == null && up.on, "no notice below the level");
    Notice n = AlertRunner.evalPrice(up, 200.5, "Apple Inc.");
    check(n != null && !up.on && up.fired == 1 && n.title.equals("AAPL reached $200.00") && n.text.startsWith("Apple Inc. is at $200.50") && n.tone.equals("up"), "fires at or above the level, then turns off: " + (n == null ? null : n.title));
    check(AlertRunner.evalPrice(up, 210, "") == null, "a fired price alert stays quiet");
    check(AlertRunner.evalPrice(down, 181, "") == null && AlertRunner.evalPrice(down, 179, "") != null, "a falling alert fires at or below its level");

    // call: the first look only records; each change fires
    Alert c = Alert.call("MSFT");
    check(AlertRunner.evalCall(c, "HOLD", "x") == null && AlertRunner.evalCall(c, "HOLD", "x") == null, "first look and no change: quiet");
    Notice cn = AlertRunner.evalCall(c, "SELL", "Trend broke.");
    check(cn != null && cn.title.equals("MSFT: call changed to Sell") && cn.text.startsWith("Was Hold.") && cn.tone.equals("down"), "a change fires: " + (cn == null ? null : cn.title));

    // bot: Ready and Exit fire, other changes are recorded quietly
    Alert b = Alert.bot("SPY", "trend", "1H");
    check(AlertRunner.evalBot(b, "Trend Rider", new Bots.Status(Bots.State.IDLE, "")) == null, "bot: first look quiet");
    Notice bn = AlertRunner.evalBot(b, "Trend Rider", new Bots.Status(Bots.State.READY, "Buy: EMA cross."));
    check(bn != null && bn.title.equals("Trend Rider is Ready on SPY (1H)") && bn.tone.equals("up"), "bot turning Ready fires");
    check(AlertRunner.evalBot(b, "Trend Rider", new Bots.Status(Bots.State.READY, "")) == null, "staying Ready doesn't repeat");
    check(AlertRunner.evalBot(b, "Trend Rider", new Bots.Status(Bots.State.IN_TRADE, "")) == null, "In trade is quiet");
    check(AlertRunner.evalBot(b, "Trend Rider", new Bots.Status(Bots.State.EXIT, "")) != null && b.fired == 2, "turning Exit fires");

    // crypto: a new signal on a finished bar fires; the forming bar doesn't count
    PriceSeries eth = PriceDownloader.download("ETH-USD", null).series(), btc = PriceDownloader.download("BTC-USD", null).series();
    CryptoStrategy full = CryptoStrategy.run(eth, btc, new CryptoParams());
    CryptoStrategy.Signal lastSig = null; for (CryptoStrategy.Signal s : full.signals) if (s.i() <= full.n - 2) lastSig = s;
    int cut = lastSig.i() + 1;   // the bar where that signal is still forming
    Alert ca = Alert.crypto("ETH-USD", "1D");
    check(AlertRunner.evalCrypto(ca, "ETH-USD", CryptoStrategy.run(eth.head(cut), btc, new CryptoParams())) == null, "first look at an older day only records");
    Notice crn = AlertRunner.evalCrypto(ca, "ETH-USD", CryptoStrategy.run(eth.head(cut + 1), btc, new CryptoParams()));
    check(crn != null && crn.title.equals("ETH-USD: Crypto Trend " + (lastSig.buy() ? "buy" : "sell") + " signal (1D)"), "the signal fires once its bar has finished: " + (crn == null ? null : crn.title + " / " + crn.text));
    check(AlertRunner.evalCrypto(ca, "ETH-USD", full) == null, "and isn't repeated later");

    // saved and loaded
    Studio st = Studio.fresh(); st.alerts.add(up); st.alerts.add(c); st.alerts.add(ca); st.notices.add(n); st.notices.add(cn);
    Studio back = Studio.from(Json.obj(Json.parse(Json.write(st.toJson()))));
    check(back.alerts.size() == 3 && back.alerts.get(0).level == 200 && !back.alerts.get(0).on && back.alerts.get(1).seen.get("call").equals("SELL")
      && back.alerts.get(2).seen.containsKey("ETH-USD") && back.notices.size() == 2 && back.unread() == 2 && back.notices.get(1).title.equals(cn.title), "alerts, what they've seen, and notifications are saved");
    check(Alert.crypto("BTC-USD", "4H").sameAs(Alert.crypto("BTC-USD", "4H")) && !Alert.crypto("BTC-USD", "4H").sameAs(Alert.crypto("BTC-USD", "1H")), "duplicates are spotted by kind, symbol and timeframe");

    // end to end in a running app
    SwingUtilities.invokeAndWait(() -> Theme.install(false));
    Studio s = Studio.fresh(); MainFrame[] fr = new MainFrame[1];
    System.setProperty("signaldesk.offline", "true");
    SwingUtilities.invokeAndWait(() -> fr[0] = new MainFrame(s, new StudioStore(AppPaths.studioFile()), new PriceStore(AppPaths.pricesDir()), null));
    MainFrame app = fr[0];
    PriceSeries msft = PriceDownloader.download("MSFT", null).series();
    Alert hit = Alert.price("MSFT", Math.floor(msft.last() * 0.9), Double.NaN);   // made "above" a level the price is already over
    Alert miss = Alert.price("MSFT", Math.ceil(msft.last() * 2), msft.last());
    Alert cc = Alert.call("MSFT");
    s.alerts.addAll(List.of(hit, miss, cc));
    CountDownLatch l = new CountDownLatch(3);
    SwingUtilities.invokeLater(() -> { for (Alert a : List.of(hit, miss, cc)) app.alertRunner().check(a, l::countDown); });
    l.await(); Thread.sleep(300);
    System.out.println("  title: " + app.getTitle() + "   notices: " + s.notices.stream().map(x -> x.title).toList());
    check(s.notices.size() == 1 && s.notices.get(0).title.startsWith("MSFT reached") && !hit.on && miss.on, "only the reached level goes off, into the inbox");
    check(cc.seen.containsKey("call") && cc.fired == 0, "the call alert records today's call without a notice");
    check(s.unread() == 1 && app.getTitle().startsWith("(1) "), "the window title counts unread notices");
    SwingUtilities.invokeAndWait(() -> app.alerts(null));
    Thread.sleep(300);
    check(s.unread() == 0 && !app.getTitle().startsWith("("), "opening Alerts marks them read");
    SwingUtilities.invokeAndWait(() -> app.alerts("new:ETH-USD:CRYPTO:4H"));
    for (int i = 0; i < 250; i++) { Notice x = new Notice(); x.title = "n" + i; s.notices.add(0, x); }
    Studio again = Studio.from(Json.obj(Json.parse(Json.write(s.toJson()))));
    check(again.notices.size() == Notice.KEEP, "no more than " + Notice.KEEP + " notifications are kept");
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
}
