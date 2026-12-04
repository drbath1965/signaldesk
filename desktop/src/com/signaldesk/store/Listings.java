package com.signaldesk.store;

import java.io.IOException;
import java.io.InputStream;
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
 * Every security listed on US exchanges, from the Nasdaq Trader symbol directory (the official lists exchanges
 * and data vendors use): nasdaqlisted.txt for Nasdaq, otherlisted.txt for NYSE, NYSE American, NYSE Arca,
 * Cboe BZX and IEX, and mfundslist.txt for mutual funds. Saved as listings/listings.tsv and refreshed weekly.
 */
public final class Listings {
    public enum Kind {
        STOCK("Stock"), ETF("ETF"), FUND("Mutual fund"), OTHER("Other");
        public final String label; Kind(String l) { label = l; }
    }
    /** One listing. symbol is what Signal Desk and Yahoo use; detail says what an "Other" is (warrant, preferred…). */
    public record Entry(String symbol, String name, String exchange, Kind kind, String detail) {}

    public static final String[] EXCHANGES = {"Nasdaq", "NYSE", "NYSE American", "NYSE Arca", "Cboe BZX", "IEX", "Mutual funds"};
    public static final Duration REFRESH = Duration.ofDays(7);
    private static final String[] FILES = {"nasdaqlisted.txt", "otherlisted.txt", "mfundslist.txt"};
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private final Path dir;
    private List<Entry> all = List.of();
    private Instant fetched;
    public Listings(Path root) { this.dir = root.resolve("listings"); load(); }

    public synchronized List<Entry> all() { return all; }
    public synchronized Instant fetched() { return fetched; }
    public synchronized boolean stale() { return fetched == null || Duration.between(fetched, Instant.now()).compareTo(REFRESH) > 0; }
    public synchronized Entry find(String sym) { for (Entry e : all) if (e.symbol().equals(sym)) return e; return null; }

    /** Counts by exchange and by kind, for the summary line. */
    public synchronized Map<String, Integer> countBy(boolean byExchange) {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (byExchange) for (String x : EXCHANGES) m.put(x, 0); else for (Kind k : Kind.values()) m.put(k.label, 0);
        for (Entry e : all) m.merge(byExchange ? e.exchange() : e.kind().label, 1, Integer::sum);
        return m;
    }

    // ------------------------------------------------------------------ download
    /** Downloads the three lists (about 3 MB), replacing the saved copy only if all of them arrive. Calls progress(done, 3). */
    public void refresh(java.util.function.BiConsumer<Integer, Integer> progress) throws Exception {
        Map<String, String> text = new LinkedHashMap<>();
        int k = 0;
        for (String f : FILES) { text.put(f, fetch(f)); if (progress != null) progress.accept(++k, FILES.length); }
        List<Entry> out = new ArrayList<>();
        out.addAll(parseNasdaq(text.get("nasdaqlisted.txt")));
        out.addAll(parseOther(text.get("otherlisted.txt")));
        out.addAll(parseFunds(text.get("mfundslist.txt")));
        if (out.size() < Integer.getInteger("signaldesk.minListings", 1000)) throw new IOException("The symbol lists came back nearly empty (" + out.size() + " entries).");
        Map<String, Entry> uniq = new TreeMap<>();
        for (Entry e : out) uniq.putIfAbsent(e.symbol(), e);
        List<Entry> list = new ArrayList<>(uniq.values());
        save(list);
        synchronized (this) { all = Collections.unmodifiableList(list); fetched = Instant.now(); }
    }
    private static String fetch(String file) throws Exception {
        String base = System.getProperty("signaldesk.listBase");
        List<String> urls = base != null ? List.of(base + "/dynamic/SymDir/" + file)
            : List.of("https://www.nasdaqtrader.com/dynamic/SymDir/" + file, "ftp://ftp.nasdaqtrader.com/symboldirectory/" + file);
        Exception last = null;
        for (String u : urls) {
            try {
                if (u.startsWith("ftp:")) {
                    var c = URI.create(u).toURL().openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(60000);
                    try (InputStream in = c.getInputStream()) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); }
                }
                HttpRequest req = HttpRequest.newBuilder(URI.create(u)).timeout(Duration.ofSeconds(60)).header("User-Agent", "Mozilla/5.0 (Signal Desk)").GET().build();
                HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (r.statusCode() == 200 && r.body().contains("|")) return r.body();
                last = new IOException("The symbol directory answered " + r.statusCode() + " for " + file + ".");
            } catch (Exception e) { last = e; }
        }
        throw last;
    }

    // ------------------------------------------------------------------ parsing
    /** Pipe-separated with a header row and a closing "File Creation Time" line; columns are found by name. */
    private static List<Map<String, String>> rows(String text) {
        List<Map<String, String>> out = new ArrayList<>();
        if (text == null) return out;
        String[] lines = text.replace("\r", "").split("\n");
        if (lines.length < 2) return out;
        String[] head = lines[0].split("\\|", -1);
        for (int i = 1; i < lines.length; i++) {
            String ln = lines[i];
            if (ln.isBlank() || ln.startsWith("File Creation Time")) continue;
            String[] c = ln.split("\\|", -1); Map<String, String> m = new HashMap<>();
            for (int j = 0; j < head.length && j < c.length; j++) m.put(head[j].trim(), c[j].trim());
            out.add(m);
        }
        return out;
    }
    static List<Entry> parseNasdaq(String text) {
        List<Entry> out = new ArrayList<>();
        for (Map<String, String> r : rows(text)) {
            if ("Y".equals(r.get("Test Issue"))) continue;
            String sym = r.getOrDefault("Symbol", ""), name = tidy(r.getOrDefault("Security Name", ""));
            if (sym.isEmpty()) continue;
            boolean etf = "Y".equals(r.get("ETF"));
            String other = otherKind(name);
            out.add(new Entry(yahoo(sym), name, "Nasdaq", etf ? Kind.ETF : other != null ? Kind.OTHER : Kind.STOCK, other == null ? tier(r.get("Market Category")) : other));
        }
        return out;
    }
    static List<Entry> parseOther(String text) {
        List<Entry> out = new ArrayList<>();
        for (Map<String, String> r : rows(text)) {
            if ("Y".equals(r.get("Test Issue"))) continue;
            String sym = r.getOrDefault("ACT Symbol", r.getOrDefault("CQS Symbol", "")), name = tidy(r.getOrDefault("Security Name", ""));
            if (sym.isEmpty()) continue;
            String ex = switch (r.getOrDefault("Exchange", "")) { case "N" -> "NYSE"; case "A" -> "NYSE American"; case "P" -> "NYSE Arca"; case "Z" -> "Cboe BZX"; case "V" -> "IEX"; default -> "Other"; };
            boolean etf = "Y".equals(r.get("ETF"));
            String other = sym.contains("$") ? "Preferred" : otherKind(name);
            out.add(new Entry(yahoo(sym), name, ex, etf ? Kind.ETF : other != null ? Kind.OTHER : Kind.STOCK, other == null ? "" : other));
        }
        return out;
    }
    static List<Entry> parseFunds(String text) {
        List<Entry> out = new ArrayList<>();
        for (Map<String, String> r : rows(text)) {
            String type = r.getOrDefault("Type", "");
            if (!type.equals("MF") && !type.equals("MS")) continue;   // mutual funds only; no money market, annuities or UITs
            String sym = r.getOrDefault("Fund Symbol", "");
            if (!sym.matches("[A-Z]{5}")) continue;
            String fam = r.getOrDefault("Fund Family Name", "");
            out.add(new Entry(sym, tidy(r.getOrDefault("Fund Name", "")).replace(";", ", "), "Mutual funds", Kind.FUND, fam));
        }
        return out;
    }
    private static String tier(String cat) {
        return switch (cat == null ? "" : cat) { case "Q" -> "Global Select"; case "G" -> "Global Market"; case "S" -> "Capital Market"; default -> ""; };
    }
    /** Warrants, rights, units, preferreds and notes are listed too; they're kept apart from ordinary shares. */
    private static String otherKind(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("warrant")) return "Warrant";
        if (n.matches(".*\\bright(s)?\\b.*") && !n.contains("copyright")) return "Right";
        if (n.matches(".*\\bunits?\\b.*")) return "Unit";
        if (n.contains("preferred") || n.contains("depositary shares each representing")) return "Preferred";
        if (n.contains(" notes due") || n.contains("debentures") || n.contains("senior notes")) return "Note";
        return null;
    }
    /** Names come with a trailing share description ("Apple Inc. - Common Stock"); keep the company part. */
    static String tidy(String name) {
        String s = name.replaceAll("\\s+", " ").trim();
        int i = s.indexOf(" - ");
        String head = i > 0 ? s.substring(0, i) : s;
        String tail = i > 0 ? s.substring(i + 3).toLowerCase(Locale.ROOT) : "";
        if (tail.startsWith("common stock") || tail.startsWith("class a common") || tail.startsWith("ordinary shares") || tail.startsWith("american depositary")) return head;
        if (i < 0) s = s.replaceFirst("\\s+(Class [A-Z] )?(Common Stock|Ordinary Shares)$", "");
        return s.length() > 120 ? s.substring(0, 117) + "…" : s;
    }
    /** Exchange symbols as Yahoo writes them: class shares BRK.B → BRK-B, preferreds ABC$A → ABC-PA, warrants .WS → -WT, units .U → -UN. */
    static String yahoo(String sym) {
        String s = sym.trim().toUpperCase(Locale.ROOT);
        if (s.contains("$")) { String[] p = s.split("\\$", 2); return p[0] + "-P" + p[1].replace(".", ""); }
        if (s.endsWith(".WS")) return s.substring(0, s.length() - 3) + "-WT";
        if (s.matches(".+\\.WS\\.[A-Z]")) return s.replace(".WS.", "-WT");
        if (s.endsWith(".U")) return s.substring(0, s.length() - 2) + "-UN";
        if (s.matches("[A-Z]{1,5}\\.[A-Z]")) return s.replace('.', '-');
        return s.replace('.', '-');
    }

    // ------------------------------------------------------------------ saved copy
    private void save(List<Entry> list) throws IOException {
        Files.createDirectories(dir);
        StringBuilder b = new StringBuilder("symbol\tname\texchange\tkind\tdetail\n");
        for (Entry e : list) b.append(e.symbol()).append('\t').append(e.name().replace('\t', ' ')).append('\t').append(e.exchange()).append('\t').append(e.kind().name()).append('\t').append(e.detail().replace('\t', ' ')).append('\n');
        Path f = dir.resolve("listings.tsv"), tmp = dir.resolve("listings.tsv.tmp");
        Files.writeString(tmp, b.toString(), StandardCharsets.UTF_8);
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    private synchronized void load() {
        Path f = dir.resolve("listings.tsv");
        if (!Files.exists(f)) return;
        try {
            List<Entry> list = new ArrayList<>();
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            for (String ln : lines.subList(1, lines.size())) {
                String[] c = ln.split("\t", -1); if (c.length < 5) continue;
                try { list.add(new Entry(c[0], c[1], c[2], Kind.valueOf(c[3]), c[4])); } catch (IllegalArgumentException ignored) {}
            }
            all = Collections.unmodifiableList(list); fetched = Files.getLastModifiedTime(f).toInstant();
        } catch (IOException ignored) {}
    }
}
