package com.signaldesk.ui.views;

import com.signaldesk.store.Fundamentals;
import com.signaldesk.store.MarketSnapshot;
import com.signaldesk.store.PriceStore;
import com.signaldesk.store.Universe;
import com.signaldesk.signals.*;
import com.signaldesk.ui.MainFrame;
import com.signaldesk.ui.PriceService.Analysis;
import java.time.LocalDate;
import java.util.*;

/**
 * Nine widely studied stock-picking strategies: what each does, where it comes from, how it has done in published
 * research, where it falls short, and the rule set that picks today's names from a universe of stocks.
 * Price-based strategies also get a simple rebalanced backtest over the same universe.
 */
public final class StrategyBook {
    private StrategyBook() {}
    public enum Needs { PRICES, FUNDAMENTALS, BOTH }
    public record Def(String id, String name, String family, Needs needs, String source, String idea, List<String> rules, String evidence, String caveats,
                      String fixedUniverse, int picks, boolean backtest, String term) {}
    public record Pick(String symbol, String name, double key, LinkedHashMap<String, String> cols, String why) {}
    public record Result(List<Pick> picks, List<String> cols, int considered, int lacking, List<String> notes) {}

    public static final List<Def> ALL = List.of(
        new Def("momentum", "Momentum (12-1)", "Price", Needs.PRICES,
            "Jegadeesh & Titman, \"Returns to Buying Winners and Selling Losers\", Journal of Finance (1993)",
            "Stocks that rose most over the past year tend to keep outperforming for the next several months. The most recent month is skipped because very short-term moves tend to reverse.",
            List.of("Measure each stock's return from 12 months ago to 1 month ago", "Buy the 10 with the highest return", "Rebalance monthly"),
            "Jegadeesh and Titman found that buying the past 3–12 months' winners and selling the losers earned about 1% a month in US stocks from 1965 to 1989. The effect has since been found in many countries and asset classes, and is one of the most widely documented patterns in markets.",
            "Momentum can crash when markets turn sharply, as in the 2009 rebound when beaten-down stocks led. Monthly rebalancing means frequent trading and taxes.",
            null, 10, true, "Momentum"),
        new Def("lowvol", "Low volatility", "Price", Needs.PRICES,
            "Ang, Hodrick, Xing & Zhang (2006); Baker, Bradley & Wurgler, Financial Analysts Journal (2011)",
            "Calmer stocks have historically earned returns similar to, or better than, jumpier ones, with much smaller swings. Investors tend to overpay for exciting, volatile stocks.",
            List.of("Measure each stock's volatility over the past year", "Buy the 10 calmest", "Rebalance monthly"),
            "Studies of US stocks from the 1960s onward found the least volatile stocks delivered higher risk-adjusted returns than the most volatile, contradicting the idea that more risk always pays more.",
            "Low-volatility portfolios tend to lag in strong bull markets and lean toward utilities and consumer staples, which can be hurt by rising interest rates.",
            null, 10, true, "Volatility"),
        new Def("dogs", "Dogs of the Dow", "Price", Needs.PRICES,
            "Popularized by Michael O'Higgins, Beating the Dow (1991)",
            "Each year, buy the 10 Dow stocks with the highest dividend yields. A high yield on a blue chip often means its price is temporarily out of favor.",
            List.of("Look only at the 30 Dow Jones Industrial Average stocks", "Rank by dividend yield over the past 12 months", "Buy the top 10 in equal amounts", "Rebalance once a year"),
            "The approach beat the Dow in many years of the 1970s–1990s, which made it popular. Since then its record has been mixed, ahead in some years and behind in others.",
            "Thirty stocks is a narrow pool, and a high yield can signal a dividend about to be cut. Yields here come from the price history.",
            "dow", 10, true, "Dividend yield"),
        new Def("divgrowth", "Dividend growers", "Price", Needs.PRICES,
            "In the spirit of the S&P 500 Dividend Aristocrats (25+ years of increases)",
            "Companies that raise their dividend year after year tend to be steady, profitable businesses with disciplined management.",
            List.of("Find each stock's typical dividend payment in each calendar year", "Keep stocks that raised it in each of the last 10 full years", "Rank by current yield, top 10", "Rebalance once a year"),
            "S&P's Dividend Aristocrats index has historically delivered returns close to the S&P 500 with somewhat smaller drops in downturns.",
            "This uses 10 years rather than the Aristocrats' 25, because it can only see the price history saved here. Dividend growers can trail in fast, tech-led rallies.",
            null, 10, true, "Dividend"),
        new Def("value", "Value (low P/E and P/B)", "Fundamental", Needs.FUNDAMENTALS,
            "Benjamin Graham; Fama & French, \"The Cross-Section of Expected Stock Returns\" (1992)",
            "Buy profitable companies that look cheap compared with their earnings and their net assets.",
            List.of("Keep profitable companies (positive earnings and book value)", "Rank by price-to-earnings and by price-to-book", "Buy the 10 with the best combined rank"),
            "Fama and French found cheap stocks (high book value relative to price) beat expensive ones in US data from 1963 to 1990, and value investing has a long record going back to Graham.",
            "Value lagged growth for much of 2010–2020. Cheap stocks are sometimes cheap for good reasons (value traps).",
            null, 10, false, "Value investing"),
        new Def("quality", "Quality", "Fundamental", Needs.FUNDAMENTALS,
            "Novy-Marx, \"The Other Side of Value: The Gross Profitability Premium\" (2013)",
            "Buy highly profitable companies with modest debt. Profitable firms have historically earned higher returns, especially combined with value.",
            List.of("Keep companies with positive operating cash flow and debt below 1.5× equity", "Rank by gross profit to assets and by return on equity", "Buy the 10 with the best combined rank"),
            "Novy-Marx found that firms with high gross profits relative to assets earned higher returns than unprofitable firms, about as strongly as cheap stocks beat expensive ones.",
            "Quality stocks are often expensive, and quality can lag in junk rallies when the weakest companies bounce hardest.",
            null, 10, false, "Return on equity"),
        new Def("magic", "Magic Formula", "Fundamental", Needs.FUNDAMENTALS,
            "Joel Greenblatt, The Little Book That Beats the Market (2005)",
            "Buy good businesses at bargain prices: companies that earn a lot on the capital they use, and whose earnings are high relative to their total price.",
            List.of("Leave out financial companies and utilities", "Rank by earnings yield (operating income ÷ enterprise value)", "Rank by return on capital (operating income ÷ working capital plus fixed assets)", "Buy the 10 with the best combined rank; hold about a year"),
            "Greenblatt reported very strong results for his backtest from 1988 to 2004. Independent tests have found smaller but often positive excess returns, with long stretches of lagging the market.",
            "The formula can lag for years at a time, which is when most people abandon it. Greenblatt suggests holding 20–30 stocks and buying in stages.",
            null, 10, false, "Earnings yield"),
        new Def("fscore", "Piotroski F-score", "Fundamental", Needs.FUNDAMENTALS,
            "Joseph Piotroski, \"Value Investing: The Use of Historical Financial Statement Information\" (2000)",
            "Among cheap stocks, buy the ones whose finances are getting stronger. Nine simple yes/no tests score profitability, balance-sheet health and efficiency.",
            List.of("Take the cheapest 30% of the universe by price-to-book", "Score each on the nine F-score tests (0–9)", "Keep scores of 7 or more", "Buy the highest scores, cheapest first"),
            "Piotroski found that among cheap stocks, buying high scorers and selling low scorers would have earned about 23% a year in US data from 1976 to 1996.",
            "Much of the original advantage came from small, thinly traded stocks. Tests need two years of comparable filings, so some companies score on fewer than nine.",
            null, 10, false, "Piotroski F-score"),
        new Def("canslim", "CAN SLIM (partial)", "Both", Needs.BOTH,
            "William O'Neil, How to Make Money in Stocks (1988), founder of Investor's Business Daily",
            "Growth stocks leading the market: fast-growing earnings, near new highs, stronger than most stocks, bought only when the overall market is rising.",
            List.of("C/A: earnings per share up 25% or more on the year before", "N: price within 15% of its 52-week high", "L: 12-month return in the top 30% of the universe", "M: S&P 500 above its 200-day average", "Rank by 12-month return"),
            "O'Neil built the method from studying the biggest winning stocks since the 1950s. Screens based on it have had strong periods and sharp drawdowns.",
            "Only annual earnings are available here, so quarterly growth (C) is approximated. Supply (S) and institutional ownership (I) aren't checked.",
            null, 10, false, "Momentum"));

    public static Def find(String id) { for (Def d : ALL) if (d.id().equals(id)) return d; return ALL.get(0); }

    // ------------------------------------------------------------------ universes
    public static final String[][] UNIVERSES = {{"top100", "Largest 100 US stocks"}, {"top300", "Largest 300 US stocks"}, {"dow", "Dow 30"},
        {"stocks", "Large US stocks (30)"}, {"dividends", "Dividend payers"}, {"watchlist", "My watchlist"}};
    public static List<String> universe(MainFrame app, String key) {
        if (key.startsWith("top")) {
            int n = Integer.parseInt(key.substring(3));
            List<MarketSnapshot.Row> rows = new ArrayList<>(app.market().all());
            rows.removeIf(r -> Double.isNaN(r.marketCap()) || r.marketCap() <= 0 || (!r.country().isBlank() && !r.country().equalsIgnoreCase("United States")));
            rows.sort(Comparator.comparingDouble(r -> -r.marketCap()));
            List<String> out = new ArrayList<>(); for (int i = 0; i < Math.min(n, rows.size()); i++) out.add(rows.get(i).symbol());
            if (!out.isEmpty()) return out;
            key = "stocks";   // no market data yet
        }
        if (key.equals("watchlist")) { List<String> w = new ArrayList<>(); for (String x : app.studio().watchlist) if (app.prices().type(x) == AssetType.STOCK) w.add(x); return w; }
        Universe.List_ u = Universe.find(key);
        List<String> out = new ArrayList<>(); if (u != null) for (String x : u.symbols()) out.add(PriceStore.clean(x)); return out;
    }

    // ------------------------------------------------------------------ picks
    static String pct(double v) { return Double.isNaN(v) ? "—" : String.format(Locale.US, "%+.1f%%", v * 100); }
    static String upct(double v) { return Double.isNaN(v) ? "—" : String.format(Locale.US, "%.1f%%", v * 100); }
    static String x2(double v) { return Double.isNaN(v) ? "—" : String.format(Locale.US, "%.1f", v); }

    /** Today's picks from the given symbols, using whatever prices and fundamentals are saved. */
    public static Result run(MainFrame app, Def d, List<String> syms) {
        List<Pick> all = new ArrayList<>(); int lacking = 0; List<String> notes = new ArrayList<>(); List<String> cols;
        Fundamentals F = app.fundamentals();
        switch (d.id()) {
            case "momentum" -> {
                cols = List.of("12–1 months", "Last month", "Volatility");
                for (String s : syms) { Analysis a = app.priceService().analysis(s); if (a == null || a.series().size() < 260) { lacking++; continue; }
                    double[] c = a.series().close(); int L = c.length - 1; double m = c[L - 21] / c[L - 252] - 1;
                    all.add(pick(app, s, -m, "Up " + upct(m) + " from 12 months to 1 month ago.", "12–1 months", pct(m), "Last month", pct(c[L] / c[L - 21] - 1), "Volatility", upct(a.stats().vol1y))); }
            }
            case "lowvol" -> {
                cols = List.of("Volatility", "1 year", "Beta");
                for (String s : syms) { Analysis a = app.priceService().analysis(s); if (a == null || Double.isNaN(a.stats().vol1y)) { lacking++; continue; }
                    all.add(pick(app, s, a.stats().vol1y, "Typical yearly swing of " + upct(a.stats().vol1y) + ".", "Volatility", upct(a.stats().vol1y), "1 year", pct(a.stats().r1y), "Beta", Double.isNaN(a.stats().beta) ? "—" : String.format(Locale.US, "%.2f", a.stats().beta))); }
            }
            case "dogs" -> {
                cols = List.of("Dividend yield", "Paid per share", "1 year");
                for (String s : syms) { Analysis a = app.priceService().analysis(s); if (a == null) { lacking++; continue; }
                    double y = a.stats().divYield; if (!(y > 0)) continue;
                    all.add(pick(app, s, -y, "Yields " + upct(y) + " on the past year's dividends.", "Dividend yield", upct(y), "Paid per share", String.format(Locale.US, "$%.2f", a.stats().div.ttm()), "1 year", pct(a.stats().r1y))); }
            }
            case "divgrowth" -> {
                cols = List.of("Years of increases", "Dividend yield", "Growth a year");
                int last = LocalDate.now().getYear() - 1;
                for (String s : syms) { Analysis a = app.priceService().analysis(s); if (a == null) { lacking++; continue; }
                    Map<Integer, Double> yr = yearly(a.series());
                    int streak = streak(yr, last); if (streak < 10) continue;
                    double g = Math.pow(yr.get(last) / yr.get(last - 5), 1 / 5.0) - 1;
                    all.add(pick(app, s, -a.stats().divYield, "Raised its dividend " + streak + " years running.", "Years of increases", streak + (streak >= 25 ? "+" : ""), "Dividend yield", upct(a.stats().divYield), "Growth a year", pct(g))); }
            }
            case "value", "quality", "magic", "fscore" -> {
                Map<String, Fundamentals.Ratios> rs = new LinkedHashMap<>();
                for (String s : syms) { Fundamentals.Co c = F.get(s); double px = price(app, s); if (c == null || Double.isNaN(px)) { lacking++; continue; }
                    MarketSnapshot.Row mr = app.market().get(s);
                    if (d.id().equals("magic") && mr != null && (mr.sector().equalsIgnoreCase("Finance") || mr.sector().equalsIgnoreCase("Utilities") || mr.sector().equalsIgnoreCase("Real Estate"))) continue;
                    rs.put(s, Fundamentals.ratios(c, px, mr == null ? Double.NaN : mr.marketCap())); }
                cols = switch (d.id()) { case "value" -> List.of("P/E", "P/B", "Return on equity"); case "quality" -> List.of("Gross profit / assets", "Return on equity", "Debt / equity");
                    case "magic" -> List.of("Earnings yield", "Return on capital", "P/E"); default -> List.of("F-score", "P/B", "P/E"); };
                if (d.id().equals("value")) {
                    rs.entrySet().removeIf(e -> !(e.getValue().pe() > 0) || !(e.getValue().pb() > 0));
                    Map<String, Integer> r1 = rank(rs, Fundamentals.Ratios::pe, true), r2 = rank(rs, Fundamentals.Ratios::pb, true);
                    for (var e : rs.entrySet()) { var r = e.getValue(); all.add(pick(app, e.getKey(), r1.get(e.getKey()) + r2.get(e.getKey()), "P/E of " + x2(r.pe()) + " and price-to-book of " + x2(r.pb()) + ".", "P/E", x2(r.pe()), "P/B", x2(r.pb()), "Return on equity", upct(r.roe()))); }
                } else if (d.id().equals("quality")) {
                    rs.entrySet().removeIf(e -> { var r = e.getValue(); Fundamentals.Co c = F.get(e.getKey()); return Double.isNaN(r.grossProfitability()) || !(r.roe() > 0) || !(c.cfo[0] > 0) || r.debtToEquity() > 1.5; });
                    Map<String, Integer> r1 = rank(rs, Fundamentals.Ratios::grossProfitability, false), r2 = rank(rs, Fundamentals.Ratios::roe, false);
                    for (var e : rs.entrySet()) { var r = e.getValue(); all.add(pick(app, e.getKey(), r1.get(e.getKey()) + r2.get(e.getKey()), "Gross profit of " + upct(r.grossProfitability()) + " of assets; return on equity " + upct(r.roe()) + ".", "Gross profit / assets", upct(r.grossProfitability()), "Return on equity", upct(r.roe()), "Debt / equity", x2(r.debtToEquity()))); }
                } else if (d.id().equals("magic")) {
                    rs.entrySet().removeIf(e -> !(e.getValue().earningsYield() > 0) || !(e.getValue().returnOnCapital() > 0));
                    Map<String, Integer> r1 = rank(rs, Fundamentals.Ratios::earningsYield, false), r2 = rank(rs, Fundamentals.Ratios::returnOnCapital, false);
                    for (var e : rs.entrySet()) { var r = e.getValue(); all.add(pick(app, e.getKey(), r1.get(e.getKey()) + r2.get(e.getKey()), "Earns " + upct(r.returnOnCapital()) + " on its capital; earnings yield " + upct(r.earningsYield()) + ".", "Earnings yield", upct(r.earningsYield()), "Return on capital", upct(r.returnOnCapital()), "P/E", x2(r.pe()))); }
                } else {
                    List<Map.Entry<String, Fundamentals.Ratios>> cheap = new ArrayList<>(rs.entrySet()); cheap.removeIf(e -> !(e.getValue().pb() > 0));
                    cheap.sort(Comparator.comparingDouble(e -> e.getValue().pb()));
                    int keep = Math.max(1, (int) Math.ceil(cheap.size() * 0.3));
                    for (var e : cheap.subList(0, Math.min(keep, cheap.size()))) { var r = e.getValue(); if (r.fScore() < 7 || r.fKnown() < 7) continue;
                        all.add(pick(app, e.getKey(), -r.fScore() * 100 + r.pb(), "Scores " + r.fScore() + " of " + r.fKnown() + " on the F-score tests at " + x2(r.pb()) + "× book value.", "F-score", r.fScore() + "/" + r.fKnown(), "P/B", x2(r.pb()), "P/E", x2(r.pe()))); }
                    notes.add("Cheapest 30% by price-to-book: " + keep + " of " + cheap.size() + " companies with fundamentals.");
                }
            }
            default -> {   // CAN SLIM
                cols = List.of("EPS growth", "From 52-week high", "12 months");
                PriceSeries spx = app.prices().get(Universe.BENCHMARK); boolean market = true;
                if (spx != null && spx.size() > 200) { double[] sm = Indicators.sma(spx.close(), 200); market = spx.last() > sm[spx.size() - 1]; }
                notes.add(market ? "M: the S&P 500 is above its 200-day average, so the market test passes." : "M: the S&P 500 is below its 200-day average. O'Neil's rule is to hold off on new buys until the market turns up.");
                List<double[]> r12 = new ArrayList<>(); Map<String, Analysis> an = new HashMap<>();
                for (String s : syms) { Analysis a = app.priceService().analysis(s); if (a == null || Double.isNaN(a.stats().r1y)) { lacking++; continue; } an.put(s, a); r12.add(new double[]{a.stats().r1y}); }
                double[] sorted = an.values().stream().mapToDouble(a -> a.stats().r1y).sorted().toArray();
                double cut = sorted.length == 0 ? 0 : sorted[(int) Math.floor(sorted.length * 0.7)];
                for (var e : an.entrySet()) { Analysis a = e.getValue(); Fundamentals.Co c = F.get(e.getKey()); if (c == null) continue;
                    Fundamentals.Ratios r = Fundamentals.ratios(c, a.stats().last, Double.NaN);
                    double off = a.stats().last / a.stats().high52 - 1;
                    if (!(r.epsGrowth() >= 0.25) || off < -0.15 || a.stats().r1y < cut) continue;
                    all.add(pick(app, e.getKey(), -a.stats().r1y, "EPS up " + upct(r.epsGrowth()) + ", " + upct(-off) + " below its high, stronger than 70% of the universe.", "EPS growth", pct(r.epsGrowth()), "From 52-week high", pct(off), "12 months", pct(a.stats().r1y))); }
            }
        }
        all.sort(Comparator.comparingDouble(Pick::key));
        return new Result(all.subList(0, Math.min(d.picks(), all.size())), cols, syms.size() - lacking, lacking, notes);
    }
    private static Map<String, Integer> rank(Map<String, Fundamentals.Ratios> m, java.util.function.ToDoubleFunction<Fundamentals.Ratios> f, boolean asc) {
        List<String> k = new ArrayList<>(m.keySet()); k.sort(Comparator.comparingDouble(s -> (asc ? 1 : -1) * f.applyAsDouble(m.get(s))));
        Map<String, Integer> r = new HashMap<>(); for (int i = 0; i < k.size(); i++) r.put(k.get(i), i + 1); return r;
    }
    private static double price(MainFrame app, String s) {
        PriceSeries p = app.prices().get(s); if (p != null) return p.last();
        MarketSnapshot.Row r = app.market().get(s); return r == null ? Double.NaN : r.price();
    }
    private static Pick pick(MainFrame app, String s, double key, String why, String... kv) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>(); for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        String nm = app.prices().name(s); if (nm.isBlank()) { MarketSnapshot.Row r = app.market().get(s); if (r != null) nm = r.name(); }
        if (nm.isBlank()) { Fundamentals.Co c = app.fundamentals().get(s); if (c != null) nm = c.name; }
        return new Pick(s, nm, key, m, why);
    }
    /**
     * The typical (median) payment in each calendar year. Using the median rather than the yearly total means a year
     * that happens to hold five quarterly payments, or one special dividend, doesn't look like a raise followed by a cut.
     */
    static Map<Integer, Double> yearly(PriceSeries s) {
        Map<Integer, List<Double>> by = new TreeMap<>();
        for (Dividends.Payment p : Dividends.payments(s)) by.computeIfAbsent(Integer.parseInt(p.date().substring(0, 4)), k -> new ArrayList<>()).add(p.amount());
        Map<Integer, Double> m = new TreeMap<>();
        for (var e : by.entrySet()) { List<Double> v = e.getValue(); Collections.sort(v); int n = v.size(); m.put(e.getKey(), n % 2 == 1 ? v.get(n / 2) : (v.get(n / 2 - 1) + v.get(n / 2)) / 2); }
        return m;
    }
    /** Consecutive yearly raises in the typical payment, ending in the given year (by more than rounding). */
    static int streak(Map<Integer, Double> yr, int last) {
        int n = 0;
        for (int y = last; yr.containsKey(y) && yr.containsKey(y - 1) && yr.get(y) > yr.get(y - 1) * 1.001; y--) n++;
        return n;
    }

    // ------------------------------------------------------------------ backtest
    public record Backtest(String[] dates, double[] strategy, double[] universe, double cagr, double uCagr, double vol, double uVol, double dd, double uDd, int rebalances, String from, String to) {}

    /**
     * Rebalances on the first trading day of each month (each January for yearly strategies) over up to 10 years,
     * holding the top picks in equal amounts, against holding the whole universe in equal amounts.
     * The universe is today's list, so companies that dropped out or went bust are missing (survivorship bias).
     */
    public static Backtest backtest(MainFrame app, Def d, List<String> syms) {
        PriceSeries cal = app.prices().get(Universe.BENCHMARK);
        if (cal == null || cal.size() < 300) return null;
        Map<String, PriceSeries> ser = new LinkedHashMap<>(); Map<String, Map<Integer, Double>> divs = new HashMap<>();
        for (String s : syms) { PriceSeries p = app.prices().get(s); if (p != null && p.size() > 300) { ser.put(s, p); if (d.id().equals("divgrowth")) divs.put(s, yearly(p)); } }
        if (ser.size() < 12) return null;
        boolean yearly = d.id().equals("dogs") || d.id().equals("divgrowth");
        String start = LocalDate.parse(cal.lastDate()).minusYears(10).toString();
        List<Integer> reb = new ArrayList<>(); String prevKey = null;
        for (int i = 0; i < cal.size(); i++) { String dt = cal.dates().get(i); if (dt.compareTo(start) < 0) continue;
            String key = yearly ? dt.substring(0, 4) : dt.substring(0, 7); if (!key.equals(prevKey)) { reb.add(i); prevKey = key; } }
        reb.add(cal.size() - 1);
        if (reb.size() < 3) return null;
        List<String> dl = new ArrayList<>(); List<Double> sv = new ArrayList<>(), uv = new ArrayList<>();
        double eq = 1, ue = 1; dl.add(cal.dates().get(reb.get(0))); sv.add(eq); uv.add(ue);
        for (int k = 0; k + 1 < reb.size(); k++) {
            String d0 = cal.dates().get(reb.get(k)), d1 = cal.dates().get(reb.get(k + 1));
            List<double[]> scored = new ArrayList<>(); double uSum = 0; int uN = 0; Map<String, Double> ret = new HashMap<>();
            int year = Integer.parseInt(d0.substring(0, 4));
            for (var e : ser.entrySet()) {
                PriceSeries p = e.getValue(); int i0 = at(p, d0), i1 = at(p, d1);
                if (i0 < 260 || i1 <= i0 || !p.dates().get(i0).startsWith(d0.substring(0, 7))) continue;
                double r = p.close()[i1] / p.close()[i0] - 1; ret.put(e.getKey(), r); uSum += r; uN++;
                double m = switch (d.id()) {
                    case "momentum" -> p.close()[i0 - 21] / p.close()[i0 - 252] - 1;
                    case "lowvol" -> -vol(p.close(), i0);
                    case "dogs" -> trailingYield(p, i0);
                    default -> { Map<Integer, Double> y = divs.get(e.getKey()); yield streak(y, year - 1) >= 10 ? trailingYield(p, i0) : Double.NaN; }
                };
                if (!Double.isNaN(m) && (!d.id().equals("dogs") || m > 0)) scored.add(new double[]{m, ret.size() - 1});
            }
            if (uN == 0) continue;
            List<String> keys = new ArrayList<>(ret.keySet());
            scored.sort((x, y) -> Double.compare(y[0], x[0]));
            double sSum = 0; int sN = Math.min(d.picks(), scored.size());
            for (int i = 0; i < sN; i++) sSum += ret.get(keys.get((int) scored.get(i)[1]));
            eq *= 1 + (sN > 0 ? sSum / sN : uSum / uN); ue *= 1 + uSum / uN;
            dl.add(d1); sv.add(eq); uv.add(ue);
        }
        double years = Math.max(0.5, java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(dl.get(0)), LocalDate.parse(dl.get(dl.size() - 1))) / 365.25);
        double[] s = sv.stream().mapToDouble(x -> x).toArray(), u = uv.stream().mapToDouble(x -> x).toArray();
        double per = yearly ? 1 : 12;
        return new Backtest(dl.toArray(new String[0]), s, u, Math.pow(s[s.length - 1], 1 / years) - 1, Math.pow(u[u.length - 1], 1 / years) - 1,
            sd(s) * Math.sqrt(per), sd(u) * Math.sqrt(per), dd(s), dd(u), s.length - 1, dl.get(0), dl.get(dl.size() - 1));
    }
    private static int at(PriceSeries p, String d) {   // last bar on or before d
        int lo = 0, hi = p.size() - 1; if (p.dates().get(0).compareTo(d) > 0) return -1;
        while (lo < hi) { int m = (lo + hi + 1) / 2; if (p.dates().get(m).compareTo(d) <= 0) lo = m; else hi = m - 1; }
        return lo;
    }
    private static double vol(double[] c, int i) { double s = 0, q = 0; int n = 0; for (int k = i - 251; k <= i; k++) { double r = Math.log(c[k] / c[k - 1]); s += r; q += r * r; n++; } return Math.sqrt(Math.max(0, (q - s * s / n) / (n - 1)) * 252); }
    private static double trailingYield(PriceSeries p, int i) {
        String from = LocalDate.parse(p.dates().get(i)).minusYears(1).toString(), to = p.dates().get(i); double t = 0;
        for (Dividends.Payment x : Dividends.payments(p)) if (x.date().compareTo(from) > 0 && x.date().compareTo(to) <= 0) t += x.amount();
        return p.rawClose()[i] > 0 ? t / p.rawClose()[i] : 0;
    }
    private static double sd(double[] eq) { double s = 0, q = 0; int n = 0; for (int i = 1; i < eq.length; i++) { double r = eq[i] / eq[i - 1] - 1; s += r; q += r * r; n++; } return n < 2 ? Double.NaN : Math.sqrt(Math.max(0, (q - s * s / n) / (n - 1))); }
    private static double dd(double[] eq) { double pk = 0, m = 0; for (double v : eq) { pk = Math.max(pk, v); m = Math.min(m, v / pk - 1); } return m; }
}
