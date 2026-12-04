package com.signaldesk.store;

import com.signaldesk.json.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BiConsumer;

/**
 * Company financials for every US filer, from the SEC's XBRL "frames" API: one request per line item returns
 * that item for every company for a calendar year, so two years of the main statements take about 40 requests.
 * Numbers are as reported in annual filings (10-K), matched to the calendar year that best fits each fiscal year.
 * Saved as listings/fundamentals.json and refreshed weekly.
 */
public final class Fundamentals {
    /** One company's two most recent years. Arrays hold [latest, prior]; NaN where not reported. */
    public static final class Co {
        public String symbol, name; public long cik; public int year;
        public final double[] revenue = nan(), grossProfit = nan(), opIncome = nan(), netIncome = nan(), cfo = nan(), eps = nan(), shares = nan(),
            assets = nan(), curAssets = nan(), curLiab = nan(), liabilities = nan(), equity = nan(), ltDebt = nan(), ppe = nan(), cash = nan();
        static double[] nan() { return new double[]{Double.NaN, Double.NaN}; }
        double[] field(String k) {
            return switch (k) { case "revenue" -> revenue; case "grossProfit" -> grossProfit; case "opIncome" -> opIncome; case "netIncome" -> netIncome; case "cfo" -> cfo;
                case "eps" -> eps; case "shares" -> shares; case "assets" -> assets; case "curAssets" -> curAssets; case "curLiab" -> curLiab; case "liabilities" -> liabilities;
                case "equity" -> equity; case "ltDebt" -> ltDebt; case "ppe" -> ppe; case "cash" -> cash; default -> null; };
        }
    }
    /** Line items: our key, unit, taxonomy tags to try in order, and whether it's a point-in-time (balance sheet) value. */
    private static final Object[][] ITEMS = {
        {"revenue", "USD", new String[]{"Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet"}, false},
        {"grossProfit", "USD", new String[]{"GrossProfit"}, false},
        {"opIncome", "USD", new String[]{"OperatingIncomeLoss"}, false},
        {"netIncome", "USD", new String[]{"NetIncomeLoss"}, false},
        {"cfo", "USD", new String[]{"NetCashProvidedByUsedInOperatingActivities"}, false},
        {"eps", "USD-per-shares", new String[]{"EarningsPerShareDiluted", "EarningsPerShareBasic"}, false},
        {"shares", "shares", new String[]{"WeightedAverageNumberOfDilutedSharesOutstanding"}, false},
        {"assets", "USD", new String[]{"Assets"}, true},
        {"curAssets", "USD", new String[]{"AssetsCurrent"}, true},
        {"curLiab", "USD", new String[]{"LiabilitiesCurrent"}, true},
        {"liabilities", "USD", new String[]{"Liabilities"}, true},
        {"equity", "USD", new String[]{"StockholdersEquity"}, true},
        {"ltDebt", "USD", new String[]{"LongTermDebtNoncurrent", "LongTermDebt"}, true},
        {"ppe", "USD", new String[]{"PropertyPlantAndEquipmentNet"}, true},
        {"cash", "USD", new String[]{"CashAndCashEquivalentsAtCarryingValue"}, true},
    };
    public static final Duration REFRESH = Duration.ofDays(7);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
    /** The SEC asks automated tools to identify themselves. */
    static final String UA = "SignalDesk/2.6 desktop investing app (github.com/drbath1965/signaldesk) drbath1965@users.noreply.github.com";

    private final Path file;
    private Map<String, Co> bySym = Map.of();
    private Instant fetched; private int year;
    public Fundamentals(Path root) { file = root.resolve("listings").resolve("fundamentals.json"); load(); }
    public synchronized Co get(String sym) { return bySym.get(sym); }
    public synchronized boolean isEmpty() { return bySym.isEmpty(); }
    public synchronized int size() { return bySym.size(); }
    public synchronized int year() { return year; }
    public synchronized Instant fetched() { return fetched; }
    public synchronized boolean stale() { return fetched == null || Duration.between(fetched, Instant.now()).compareTo(REFRESH) > 0; }

    private static String base(String host) { return System.getProperty("signaldesk.secBase", host); }
    private static String http(String url) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(90)).header("User-Agent", UA).header("Accept", "application/json").GET().build();
            HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() == 200) return r.body();
            if (r.statusCode() == 404) return null;
            if (r.statusCode() == 429 || r.statusCode() >= 500) { Thread.sleep(1500L * (attempt + 1)); continue; }
            throw new IOException("The SEC answered " + r.statusCode() + " for " + url.substring(url.lastIndexOf('/') + 1));
        }
        throw new IOException("The SEC is busy; try again in a minute.");
    }

    /** Downloads the ticker map and every line item for the latest full year and the one before. progress gets (done, total). */
    public void refresh(BiConsumer<Integer, Integer> progress) throws Exception {
        Map<Long, String[]> tick = new HashMap<>();   // cik -> {symbol, name}; first ticker listed is the main share class
        Map<String, Object> tm = Json.obj(Json.parse(http(base("https://www.sec.gov") + "/files/company_tickers.json")));
        for (Object o : tm.values()) {
            Map<String, Object> x = Json.obj(o);
            long cik = (long) Json.num(x, "cik_str", 0); String sym = Json.str(x, "ticker", "").toUpperCase(Locale.ROOT).replace('.', '-');
            if (cik > 0 && !sym.isEmpty()) tick.putIfAbsent(cik, new String[]{sym, Json.str(x, "title", "")});
        }
        int y = Integer.getInteger("signaldesk.secYear", LocalDate.now().getYear() - 1);
        // early in the year few companies have filed; step back a year if the latest frame is thin
        String probe = http(base("https://data.sec.gov") + "/api/xbrl/frames/us-gaap/Assets/USD/CY" + y + "Q4I.json");
        if (probe == null || Json.arr(Json.obj(Json.parse(probe)), "data").size() < Integer.getInteger("signaldesk.minFiler", 2000)) y--;
        Map<Long, Co> cos = new HashMap<>();
        int total = 0; for (Object[] it : ITEMS) total += ((String[]) it[2]).length * 2; int done = 0;
        for (Object[] it : ITEMS) {
            String key = (String) it[0], unit = (String) it[1]; boolean inst = (boolean) it[3];
            for (String tag : (String[]) it[2]) for (int k = 0; k < 2; k++) {
                String period = "CY" + (y - k) + (inst ? "Q4I" : "");
                String body = http(base("https://data.sec.gov") + "/api/xbrl/frames/us-gaap/" + tag + "/" + unit + "/" + period + ".json");
                if (progress != null) progress.accept(++done, total);
                Thread.sleep(130);   // stay well under the SEC's 10 requests a second
                if (body == null) continue;
                for (Object o : Json.arr(Json.obj(Json.parse(body)), "data")) {
                    Map<String, Object> x = Json.obj(o);
                    long cik = (long) Json.num(x, "cik", 0); String[] t = tick.get(cik); if (t == null) continue;
                    Co c = cos.computeIfAbsent(cik, c0 -> { Co n = new Co(); n.cik = cik; n.symbol = t[0]; n.name = t[1]; return n; });
                    double[] f = c.field(key);
                    if (Double.isNaN(f[k])) f[k] = Json.num(x, "val", Double.NaN);   // first tag that reports wins
                }
            }
        }
        if (cos.size() < Integer.getInteger("signaldesk.minListings", 1000)) throw new IOException("The SEC data came back nearly empty (" + cos.size() + " companies).");
        Map<String, Co> out = new TreeMap<>();
        for (Co c : cos.values()) { c.year = y; out.putIfAbsent(c.symbol, c); }
        save(out, y);
        synchronized (this) { bySym = Collections.unmodifiableMap(out); fetched = Instant.now(); year = y; }
    }

    // ------------------------------------------------------------------ ratios
    static double div(double a, double b) { return Double.isNaN(a) || Double.isNaN(b) || b == 0 ? Double.NaN : a / b; }
    /** Everything the strategies and Research show, worked out at a given share price and market value. */
    public record Ratios(double pe, double pb, double roe, double roa, double debtToEquity, double currentRatio, double grossMargin, double opMargin,
                         double revenueGrowth, double epsGrowth, double earningsYield, double returnOnCapital, double grossProfitability, int fScore, int fKnown) {}
    public static Ratios ratios(Co c, double price, double marketCap) {
        double mcap = !Double.isNaN(marketCap) && marketCap > 0 ? marketCap : price * c.shares[0];
        double pe = c.eps[0] > 0 ? price / c.eps[0] : Double.NaN;
        double pb = c.equity[0] > 0 ? div(mcap, c.equity[0]) : Double.NaN;
        double roe = c.equity[0] > 0 ? div(c.netIncome[0], c.equity[0]) : Double.NaN;
        double roa = div(c.netIncome[0], Double.isNaN(c.assets[1]) ? c.assets[0] : c.assets[1]);
        double debt = Double.isNaN(c.ltDebt[0]) ? 0 : c.ltDebt[0], cash = Double.isNaN(c.cash[0]) ? 0 : c.cash[0];
        double de = c.equity[0] > 0 ? debt / c.equity[0] : Double.NaN;
        double cr = div(c.curAssets[0], c.curLiab[0]);
        double gm = div(c.grossProfit[0], c.revenue[0]), om = div(c.opIncome[0], c.revenue[0]);
        double rg = c.revenue[1] > 0 ? c.revenue[0] / c.revenue[1] - 1 : Double.NaN;
        double eg = c.eps[1] > 0 ? c.eps[0] / c.eps[1] - 1 : Double.NaN;
        double ev = mcap + debt - cash;
        double ey = ev > 0 ? div(c.opIncome[0], ev) : Double.NaN;
        // Greenblatt's return on capital: operating income over net working capital (excluding cash) plus net fixed assets
        double nwc = Double.isNaN(c.curAssets[0]) || Double.isNaN(c.curLiab[0]) ? 0 : Math.max(0, c.curAssets[0] - cash - c.curLiab[0]);
        double cap = nwc + (Double.isNaN(c.ppe[0]) ? 0 : c.ppe[0]);
        double roc = cap > 0 ? div(c.opIncome[0], cap) : Double.NaN;
        double gpa = div(c.grossProfit[0], c.assets[0]);
        // Piotroski F-score: nine yes/no tests of profitability, balance sheet and efficiency
        int f = 0, known = 0;
        double roaPrev = div(c.netIncome[1], c.assets[1]);
        Boolean[] tests = {
            Double.isNaN(roa) ? null : roa > 0,
            Double.isNaN(c.cfo[0]) ? null : c.cfo[0] > 0,
            Double.isNaN(roa) || Double.isNaN(roaPrev) ? null : roa > roaPrev,
            Double.isNaN(c.cfo[0]) || Double.isNaN(c.netIncome[0]) ? null : c.cfo[0] > c.netIncome[0],
            Double.isNaN(c.assets[0]) || Double.isNaN(c.assets[1]) ? null : lev(c, 0) <= lev(c, 1),
            Double.isNaN(cr) || Double.isNaN(div(c.curAssets[1], c.curLiab[1])) ? null : cr > div(c.curAssets[1], c.curLiab[1]),
            Double.isNaN(c.shares[0]) || Double.isNaN(c.shares[1]) ? null : c.shares[0] <= c.shares[1] * 1.005,
            Double.isNaN(gm) || Double.isNaN(div(c.grossProfit[1], c.revenue[1])) ? null : gm > div(c.grossProfit[1], c.revenue[1]),
            Double.isNaN(div(c.revenue[0], c.assets[1])) || Double.isNaN(div(c.revenue[1], c.assets[1])) ? null : div(c.revenue[0], c.assets[0]) > div(c.revenue[1], c.assets[1]),
        };
        for (Boolean b : tests) if (b != null) { known++; if (b) f++; }
        return new Ratios(pe, pb, roe, roa, de, cr, gm, om, rg, eg, ey, roc, gpa, f, known);
    }
    private static double lev(Co c, int k) { double d = Double.isNaN(c.ltDebt[k]) ? 0 : c.ltDebt[k]; return div(d, c.assets[k]); }
    /** The nine F-score tests in words, in the same order as the score counts them. */
    public static final String[] FSCORE_TESTS = {"Profitable (positive return on assets)", "Positive operating cash flow", "Return on assets improved",
        "Cash flow above net income (earnings backed by cash)", "Long-term debt fell relative to assets", "Current ratio improved",
        "No new shares issued", "Gross margin improved", "Asset turnover improved"};

    // ------------------------------------------------------------------ saved copy
    private void save(Map<String, Co> m, int y) throws IOException {
        Files.createDirectories(file.getParent());
        List<Object> l = new ArrayList<>();
        for (Co c : m.values()) {
            Map<String, Object> o = new LinkedHashMap<>(); o.put("s", c.symbol); o.put("n", c.name); o.put("cik", c.cik);
            for (Object[] it : ITEMS) { double[] f = c.field((String) it[0]); if (!Double.isNaN(f[0]) || !Double.isNaN(f[1])) o.put((String) it[0], Arrays.asList(f[0], f[1])); }
            l.add(o);
        }
        Path tmp = file.resolveSibling("fundamentals.json.tmp");
        Files.writeString(tmp, Json.write(Map.of("year", y, "companies", l)), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    private synchronized void load() {
        if (!Files.exists(file)) return;
        try {
            Map<String, Object> root = Json.obj(Json.parse(Files.readString(file, StandardCharsets.UTF_8)));
            int y = (int) Json.num(root, "year", 0); Map<String, Co> m = new TreeMap<>();
            for (Object o : Json.arr(root, "companies")) {
                Map<String, Object> x = Json.obj(o); Co c = new Co();
                c.symbol = Json.str(x, "s", ""); c.name = Json.str(x, "n", ""); c.cik = (long) Json.num(x, "cik", 0); c.year = y;
                for (Object[] it : ITEMS) {
                    List<Object> v = Json.arr(x, (String) it[0]); double[] f = c.field((String) it[0]);
                    for (int k = 0; k < 2 && k < v.size(); k++) f[k] = v.get(k) instanceof Number n ? n.doubleValue() : Double.NaN;
                }
                m.put(c.symbol, c);
            }
            bySym = Collections.unmodifiableMap(m); year = y; fetched = Files.getLastModifiedTime(file).toInstant();
        } catch (Exception ignored) {}
    }
}
