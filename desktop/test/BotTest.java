import com.signaldesk.model.*;
import com.signaldesk.signals.*;
import com.signaldesk.store.*;
import com.signaldesk.ui.*;
import java.util.*;
import javax.swing.SwingUtilities;
/** Every bot on daily, hourly, 4-hour and 5-minute bars; structure reads; and a bot trading the practice portfolio. */
public class BotTest {
  static int fails = 0;
  static void check(boolean ok, String what) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }
  static PriceSeries head(PriceSeries s, int n) {
    return new PriceSeries(s.symbol(), new ArrayList<>(s.dates().subList(0, n)), Arrays.copyOf(s.close(), n), Arrays.copyOf(s.open(), n), Arrays.copyOf(s.high(), n),
      Arrays.copyOf(s.low(), n), Arrays.copyOf(s.rawClose(), n), Arrays.copyOf(s.volume(), n));
  }
  public static void main(String[] a) throws Exception {
    PriceStore prices = new PriceStore(AppPaths.pricesDir());
    PriceDownloader.Result d = PriceDownloader.download("AAPL", null); prices.put(d.series(), d.name(), d.fetched(), d.type());
    PriceSeries daily = d.series();
    PriceSeries h1 = PriceDownloader.intraday("BTC-USD", Timeframe.H1).series();
    PriceSeries m5 = PriceDownloader.intraday("MSFT", Timeframe.M5).series();
    check(h1.size() > 5000 && h1.lastDate().length() == 16, "hourly crypto bars download with times (" + h1.size() + " bars, last " + h1.lastDate() + ")");
    check(m5.size() > 1000, "5-minute stock bars download (" + m5.size() + " bars)");
    PriceSeries h4 = Timeframe.fourHour(h1), w1 = Timeframe.weekly(daily);
    check(h4.size() > h1.size() / 5 && h4.size() < h1.size() / 3, "4-hour bars built from hourly (" + h4.size() + ")");
    check(w1.size() > daily.size() / 6 && w1.size() < daily.size() / 4, "weekly bars built from daily (" + w1.size() + ")");
    double hi = -1; for (int i = 0; i < 4 && i < h1.size(); i++) hi = Math.max(hi, h1.high()[i]);
    check(Math.abs(h4.high()[0] - hi) < 1e-9 || !h1.dates().get(0).substring(0, 10).equals(h1.dates().get(3).substring(0, 10)), "a 4-hour bar's high is the highest of its hourly bars");
    SignalParams p = new SignalParams();
    Object[][] sets = {{daily.tail(1500), Timeframe.D1}, {h1.tail(1500), Timeframe.H1}, {h4.tail(1500), Timeframe.H4}, {m5.tail(1500), Timeframe.M5}, {w1, Timeframe.W1}};
    for (Object[] st : sets) {
      PriceSeries s = (PriceSeries) st[0]; Timeframe tf = (Timeframe) st[1];
      Bots.Ctx x = new Bots.Ctx(s, tf, p); StringBuilder b = new StringBuilder();
      for (Bots.Bot bot : Bots.ALL) {
        Bots.Status status = bot.status(x);
        if (bot.works(tf)) { Bots.Backtest r = bot.backtest(x); b.append(String.format(Locale.US, "%s %s %d trades %+.0f%% | ", bot.id, status.state().label, r.trades().size(), r.total() * 100)); }
        else { b.append(bot.id).append(" offline | "); check(status.state() == Bots.State.OFFLINE, bot.name + " reports offline on " + tf.label); }
      }
      Structure sr = Structure.of(s, tf.label);
      System.out.println("  " + tf.label + ": " + b);
      System.out.println("  " + tf.label + " structure: " + sr.trend.label + " / " + sr.structure + " / " + sr.momentum + " / " + sr.volatility + " / " + sr.state + " / " + sr.observations.size() + " observations");
    }
    Bots.Ctx xo = new Bots.Ctx(m5.tail(1500), Timeframe.M5, p);
    Bots.Backtest orb = Bots.find("orb").backtest(xo);
    boolean sameDay = true; for (Bots.Trade t : orb.trades()) if (!xo.s.dates().get(t.in()).substring(0, 10).equals(xo.s.dates().get(t.out()).substring(0, 10))) sameDay = false;
    check(!orb.trades().isEmpty() && sameDay, "Opening Range trades open and close within the same session (" + orb.trades().size() + " trades)");

    // a bot's holdings for a bar don't change when later bars arrive
    Bots.Ctx full = new Bots.Ctx(daily, Timeframe.D1, p), part = new Bots.Ctx(head(daily, daily.size() - 40), Timeframe.D1, p);
    boolean stable = true;
    for (Bots.Bot bot : Bots.ALL) { if (!bot.works(Timeframe.D1) || bot.id.equals("crypto")) continue; boolean[] a1 = bot.positions(full), a2 = bot.positions(part); for (int i = 0; i < a2.length; i++) if (a1[i] != a2[i]) { stable = false; System.out.println("  unstable: " + bot.id + " at " + i); break; } }
    check(stable, "every bot's past decisions stay the same as new bars arrive");

    // Crypto Trend strategy
    PriceSeries btc = PriceDownloader.download("BTC-USD", null).series(), eth = PriceDownloader.download("ETH-USD", null).series();
    com.signaldesk.model.CryptoParams cp = new com.signaldesk.model.CryptoParams();
    CryptoStrategy cs = CryptoStrategy.run(eth, btc, cp);
    boolean alt = true; for (int i = 0; i < cs.signals.size(); i++) if (cs.signals.get(i).buy() != (i % 2 == 0)) alt = false;
    check(!cs.signals.isEmpty() && alt, "crypto signals alternate buy, sell, buy… (" + cs.signals.size() + " signals)");
    boolean ratchet = true; for (int i = 1; i < cs.n; i++) if (cs.held[i] && cs.held[i - 1] && !Double.isNaN(cs.stop[i - 1]) && cs.stop[i] < cs.stop[i - 1] - 1e-9) ratchet = false;
    check(ratchet, "the trailing stop is never lowered during a trade");
    boolean filt = true; for (CryptoStrategy.Signal x : cs.signals) if (x.buy() && !cs.regime[x.i()]) filt = false;
    check(cs.hasMarket && filt, "no ETH buys while Bitcoin is below its 50 EMA");
    cp.btcFilter = false; CryptoStrategy free = CryptoStrategy.run(eth, btc, cp); cp.btcFilter = true;
    check(free.signals.size() >= cs.signals.size(), "turning the market filter off allows at least as many signals (" + free.signals.size() + " vs " + cs.signals.size() + ")");
    Bots.Ctx cx = new Bots.Ctx(eth, Timeframe.D1, p); cx.market = btc; cx.cp = cp;
    check(Arrays.equals(Bots.find("crypto").positions(cx), cs.held), "the Crypto Trend bot holds exactly when the Crypto page's strategy does");
    System.out.println("  ETH 1D: call " + cs.call + " — " + cs.why + String.format(Locale.US, " | strategy %+.0f%% vs hold %+.0f%%, %d trades", cs.total * 100, cs.buyHold * 100, cs.trades.size()));

    // a bot trading the practice portfolio
    SwingUtilities.invokeAndWait(() -> Theme.install(false));
    Studio s = Studio.fresh(); StudioStore store = new StudioStore(AppPaths.studioFile());
    MainFrame[] f = new MainFrame[1];
    System.setProperty("signaldesk.offline", "true");
    SwingUtilities.invokeAndWait(() -> f[0] = new MainFrame(s, store, prices, null));
    Bots.Bot trend = Bots.find("trend");
    int n = daily.size(); PriceSeries tail = daily; int off = 0;
    boolean[] pos = trend.positions(new Bots.Ctx(daily, Timeframe.D1, p));
    int in = -1, out = -1;
    for (int i = n - 1500; i < pos.length - 1; i++) if (pos[i] && !pos[i - 1]) { in = i; break; }
    for (int i = in + 1; in > 0 && i < pos.length; i++) if (!pos[i]) { out = i; break; }
    check(in > 0 && out > in, "found a Trend Rider buy and sell in the daily history");
    System.out.println("  entry " + tail.dates().get(in) + " = " + daily.dates().get(in + off) + " at " + tail.close()[in]);
    BotRun r = new BotRun(); r.bot = "trend"; r.symbol = "AAPL"; r.tf = "1D"; r.dollars = 5000; s.botRuns.add(r);
    final int I = in + off, O = out + off;
    SwingUtilities.invokeAndWait(() -> {
      // the run only learns the newest bar the first time, without trading
      f[0].bots().evaluate(r, head(daily, I), Timeframe.D1);
      int t0 = s.practice.trades.size();
      f[0].bots().evaluate(r, head(daily, I + 1), Timeframe.D1);
      System.out.println("  after buy bar: trades=" + s.practice.trades.size() + " shares=" + r.shares + " status=" + r.status);
      check(t0 == 0 && s.practice.trades.size() == 1 && s.practice.trades.get(0).buy() && r.shares > 0, "a fresh buy signal places one practice buy");
      check(Math.abs(s.practice.trades.get(0).amount() - 5000) < 1 && s.practice.trades.get(0).note().startsWith("Trend Rider"), "it spends the set amount and is labeled with the bot's name");
      f[0].bots().evaluate(r, head(daily, I + 1), Timeframe.D1);
      check(s.practice.trades.size() == 1, "the same bar is never acted on twice");
      f[0].bots().evaluate(r, head(daily, O), Timeframe.D1);
      f[0].bots().evaluate(r, head(daily, O + 1), Timeframe.D1);
      check(s.practice.trades.size() == 2 && !s.practice.trades.get(1).buy() && r.shares == 0 && s.practice.positions().get("AAPL") == null, "the sell signal sells everything the bot bought");
    });
    System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    System.exit(fails == 0 ? 0 : 1);
  }
}
