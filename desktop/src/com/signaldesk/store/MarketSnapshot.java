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
import java.util.*;

/**
 * One row per US stock with today's price, change, volume, market value, sector and industry, from Nasdaq's
 * stock screener feed (the data behind nasdaq.com's screener page). One request covers NYSE, Nasdaq and
 * NYSE American, so the whole market can be filtered instantly before any price histories are downloaded.
 * Saved as listings/market.json; refreshed when more than a day old.
 */
public final class MarketSnapshot {
    public record Row(String symbol, String name, double price, double changePct, double volume, double marketCap,
                      String sector, String industry, String country, String exchange) {}

    public static final Duration REFRESH = Duration.ofHours(20);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Path file;
    private Map<String, Row> rows = Map.of();
    private Instant fetched;

    public MarketSnapshot(Path root) { file = root.resolve("listings").resolve("market.json"); load(); }
    public synchronized Collection<Row> all() { return rows.values(); }
    public synchronized Row get(String sym) { return rows.get(sym); }
    public synchronized Instant fetched() { return fetched; }
    public synchronized boolean stale() { return fetched == null || Duration.between(fetched, Instant.now()).compareTo(REFRESH) > 0; }
    public synchronized boolean isEmpty() { return rows.isEmpty(); }
    /** Sectors present, most common first. */
    public synchronized List<String> sectors() {
        Map<String, Integer> m = new HashMap<>();
        for (Row r : rows.values()) if (!r.sector().isBlank()) m.merge(r.sector(), 1, Integer::sum);
        List<String> l = new ArrayList<>(m.keySet()); l.sort((a, b) -> m.get(b) - m.get(a)); return l;
    }

    /** Downloads the whole-market table, one request per exchange, and keeps it only if it looks complete. */
    public void refresh() throws Exception {
        String base = System.getProperty("signaldesk.marketBase", "https://api.nasdaq.com");
        Map<String, Row> out = new TreeMap<>();
        for (String[] ex : new String[][]{{"nasdaq", "Nasdaq"}, {"nyse", "NYSE"}, {"amex", "NYSE American"}}) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/screener/stocks?tableonly=true&download=true&exchange=" + ex[0]))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                .header("Accept", "application/json, text/plain, */*").header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://www.nasdaq.com").header("Referer", "https://www.nasdaq.com/").GET().build();
            HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) throw new IOException("The market data service answered " + r.statusCode() + ".");
            for (Row row : parse(r.body(), ex[1])) out.putIfAbsent(row.symbol(), row);
        }
        if (out.size() < Integer.getInteger("signaldesk.minListings", 1000)) throw new IOException("The market data came back nearly empty (" + out.size() + " stocks).");
        save(out);
        synchronized (this) { rows = Collections.unmodifiableMap(out); fetched = Instant.now(); }
    }

    /** Finds the rows array wherever it sits (data.rows or data.table.rows) and reads each field by any of its usual names. */
    static List<Row> parse(String body, String exchange) {
        Object root = Json.parse(body);
        List<Object> list = findRows(root);
        List<Row> out = new ArrayList<>();
        for (Object o : list) {
            Map<String, Object> m = Json.obj(o);
            String sym = str(m, "symbol").trim().toUpperCase(Locale.ROOT);
            if (sym.isEmpty() || sym.contains(" ") || sym.contains("^")) continue;
            sym = sym.replace('/', '-').replace('.', '-');
            double price = num(str(m, "lastsale", "lastSalePrice", "last", "price"));
            if (!(price > 0)) continue;
            out.add(new Row(sym, Listings.tidy(str(m, "name", "companyName")), price, num(str(m, "pctchange", "percentageChange", "pctChange")) / 100,
                num(str(m, "volume")), num(str(m, "marketCap", "marketcap")), str(m, "sector"), str(m, "industry"), str(m, "country"), exchange));
        }
        return out;
    }
    private static List<Object> findRows(Object o) {
        if (o instanceof Map<?, ?> m) {
            Object r = m.get("rows");
            if (r instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map) return Json.arr(r);
            for (Object v : m.values()) { List<Object> x = findRows(v); if (!x.isEmpty()) return x; }
        }
        return List.of();
    }
    private static String str(Map<String, Object> m, String... keys) {
        for (String k : keys) { Object v = m.get(k); if (v != null) return Json.str(m, k, ""); }
        return "";
    }
    /** "$1,234.56", "-1.25%", "2,345,678" and "NA" all read cleanly. */
    static double num(String s) {
        String t = s.replace("$", "").replace(",", "").replace("%", "").trim();
        if (t.isEmpty() || t.equalsIgnoreCase("NA") || t.equalsIgnoreCase("N/A")) return Double.NaN;
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private void save(Map<String, Row> m) throws IOException {
        Files.createDirectories(file.getParent());
        List<Object> l = new ArrayList<>();
        for (Row r : m.values()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("s", r.symbol()); o.put("n", r.name()); o.put("p", r.price()); o.put("c", r.changePct()); o.put("v", r.volume()); o.put("m", r.marketCap());
            o.put("sec", r.sector()); o.put("ind", r.industry()); o.put("co", r.country()); o.put("x", r.exchange());
            l.add(o);
        }
        Path tmp = file.resolveSibling("market.json.tmp");
        Files.writeString(tmp, Json.write(Map.of("rows", l)), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    private synchronized void load() {
        if (!Files.exists(file)) return;
        try {
            Map<String, Row> m = new TreeMap<>();
            for (Object o : Json.arr(Json.obj(Json.parse(Files.readString(file, StandardCharsets.UTF_8))), "rows")) {
                Map<String, Object> x = Json.obj(o);
                m.put(Json.str(x, "s", ""), new Row(Json.str(x, "s", ""), Json.str(x, "n", ""), Json.num(x, "p", Double.NaN), Json.num(x, "c", Double.NaN), Json.num(x, "v", Double.NaN),
                    Json.num(x, "m", Double.NaN), Json.str(x, "sec", ""), Json.str(x, "ind", ""), Json.str(x, "co", ""), Json.str(x, "x", "")));
            }
            rows = Collections.unmodifiableMap(m); fetched = Files.getLastModifiedTime(file).toInstant();
        } catch (Exception ignored) {}
    }
}
