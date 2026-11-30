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

    // a bot trading the practice portfolio
    SwingUtilities.invokeAndWait(() -> Theme.install(false));
    Studio s = Studio.fresh(); StudioStore store = new StudioStore(AppPaths.studioFile());
    MainFrame[] f = new MainFrame[1];
    System.setProperty("signaldesk.offline", "true");
    SwingUtilities.invokeAndWait(() -> f[0] = new MainFrame(s, store, prices, null));
    Bots.Bot trend = Bots.find("trend");
    int n = daily.size(); PriceSeries tail = daily.tail(1500); int off = n - 1500;
    boolean[] pos = trend.positions(new Bots.Ctx(tail, Timeframe.D1, p));
    int in = -1, out = -1;
    for (int i = 300; i < pos.length - 1; i++) if (pos[i] && !pos[i - 1]) { in = i; break; }
    for (int i = in + 1; in > 0 && i < pos.length; i++) if (!pos[i]) { out = i; break; }
    check(in > 0 && out > in, "found a Trend Rider buy and sell in the daily history");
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
