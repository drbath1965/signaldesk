package com.signaldesk.model;

import com.signaldesk.json.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Something to watch for and tell you about: a price level, a change in today's call, a new Crypto Trend signal,
 * or a bot setting up. Checked about once a minute while Signal Desk is open.
 */
public final class Alert {
    public enum Kind { PRICE, CALL, CRYPTO, BOT }
    /** Crypto alerts on this symbol cover every coin on the Crypto page. */
    public static final String ALL_COINS = "*";

    public String id = "al-" + Ids.next(), symbol = "";
    public Kind kind = Kind.PRICE;
    /** Price alerts: the level, and whether it fires at or above it (true) or at or below it. */
    public double level;
    public boolean above = true;
    /** Timeframe for crypto and bot alerts ("1H", "4H", "1D" …) and the bot's id. */
    public String tf = "1D", bot = "";
    public boolean on = true;
    public String created = "", lastFired = "";
    public int fired;
    /** What was last seen, so a change is noticed once: the call, the newest signal's bar per coin, or the bot's state. */
    public final Map<String, String> seen = new LinkedHashMap<>();

    public static Alert price(String sym, double level, double now) { Alert a = new Alert(); a.symbol = sym; a.kind = Kind.PRICE; a.level = level; a.above = Double.isNaN(now) || level >= now; return a; }
    public static Alert call(String sym) { Alert a = new Alert(); a.symbol = sym; a.kind = Kind.CALL; return a; }
    public static Alert crypto(String sym, String tf) { Alert a = new Alert(); a.symbol = sym; a.kind = Kind.CRYPTO; a.tf = tf; return a; }
    public static Alert bot(String sym, String bot, String tf) { Alert a = new Alert(); a.symbol = sym; a.kind = Kind.BOT; a.bot = bot; a.tf = tf; return a; }

    /** True when the same thing is already being watched (price alerts never count as duplicates). */
    public boolean sameAs(Alert o) {
        return kind != Kind.PRICE && kind == o.kind && symbol.equals(o.symbol) && (kind == Kind.CALL || tf.equals(o.tf)) && (kind != Kind.BOT || bot.equals(o.bot));
    }

    public static Alert from(Map<String, Object> m) {
        Alert a = new Alert();
        a.id = Json.str(m, "id", a.id); a.symbol = Json.str(m, "symbol", "");
        try { a.kind = Kind.valueOf(Json.str(m, "kind", "PRICE")); } catch (Exception e) { a.kind = Kind.PRICE; }
        a.level = Json.num(m, "level", 0); a.above = Json.bool(m, "above", true); a.tf = Json.str(m, "tf", "1D"); a.bot = Json.str(m, "bot", "");
        a.on = Json.bool(m, "on", true); a.created = Json.str(m, "created", ""); a.lastFired = Json.str(m, "lastFired", ""); a.fired = (int) Json.num(m, "fired", 0);
        for (Map.Entry<String, Object> e : Json.obj(m, "seen").entrySet()) a.seen.put(e.getKey(), String.valueOf(e.getValue()));
        return a;
    }
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("symbol", symbol); m.put("kind", kind.name()); m.put("level", level); m.put("above", above); m.put("tf", tf); m.put("bot", bot);
        m.put("on", on); m.put("created", created); m.put("lastFired", lastFired); m.put("fired", fired); m.put("seen", new LinkedHashMap<String, Object>(seen));
        return m;
    }
}
