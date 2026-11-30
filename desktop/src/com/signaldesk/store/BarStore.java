package com.signaldesk.store;

import com.signaldesk.signals.PriceSeries;
import com.signaldesk.signals.Timeframe;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Intraday bars saved next to the daily prices: prices/intraday/SYMBOL_5m.csv, replaced on each download. */
public final class BarStore {
    /** Intraday bars older than this are fetched again. */
    public static final Duration FRESH = Duration.ofSeconds(60);
    private final Path dir;
    public BarStore(Path pricesDir) { this.dir = pricesDir.resolve("intraday"); }
    private Path file(String sym, Timeframe tf) { return dir.resolve(PriceStore.clean(sym).replace('^', '_') + "_" + tf.interval + ".csv"); }

    public synchronized boolean isFresh(String sym, Timeframe tf) {
        try { Path f = file(sym, tf); return Files.exists(f) && Duration.between(Files.getLastModifiedTime(f).toInstant(), Instant.now()).compareTo(FRESH) < 0; }
        catch (IOException e) { return false; }
    }
    public synchronized Instant fetchedAt(String sym, Timeframe tf) {
        try { Path f = file(sym, tf); return Files.exists(f) ? Files.getLastModifiedTime(f).toInstant() : null; } catch (IOException e) { return null; }
    }
    public synchronized PriceSeries get(String sym, Timeframe tf) {
        Path f = file(sym, tf);
        if (!Files.exists(f)) return null;
        try {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            int n = lines.size() - 1; if (n < 1) return null;
            List<String> d = new ArrayList<>(n); double[] o = new double[n], h = new double[n], l = new double[n], c = new double[n], v = new double[n]; int k = 0;
            for (String ln : lines.subList(1, lines.size())) {
                String[] x = ln.split(","); if (x.length < 6) continue;
                d.add(x[0]); o[k] = Double.parseDouble(x[1]); h[k] = Double.parseDouble(x[2]); l[k] = Double.parseDouble(x[3]); c[k] = Double.parseDouble(x[4]); v[k] = Double.parseDouble(x[5]); k++;
            }
            if (k < n) { o = java.util.Arrays.copyOf(o, k); h = java.util.Arrays.copyOf(h, k); l = java.util.Arrays.copyOf(l, k); c = java.util.Arrays.copyOf(c, k); v = java.util.Arrays.copyOf(v, k); }
            return new PriceSeries(PriceStore.clean(sym), d, c, o, h, l, c.clone(), v);
        } catch (Exception e) { return null; }
    }
    public synchronized void put(PriceSeries s, Timeframe tf) throws IOException {
        Files.createDirectories(dir);
        StringBuilder b = new StringBuilder("Time,Open,High,Low,Close,Volume\n");
        for (int i = 0; i < s.size(); i++)
            b.append(s.dates().get(i)).append(',').append(s.open()[i]).append(',').append(s.high()[i]).append(',').append(s.low()[i]).append(',').append(s.rawClose()[i]).append(',').append((long) s.vol(i)).append('\n');
        Path f = file(s.symbol(), tf), tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(tmp, b.toString(), StandardCharsets.UTF_8);
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
