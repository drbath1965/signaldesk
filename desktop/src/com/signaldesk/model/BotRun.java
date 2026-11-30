package com.signaldesk.model;

import com.signaldesk.json.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A bot switched on to trade one symbol in the practice portfolio. It buys a fixed dollar amount on each fresh
 * buy signal and sells everything it bought on the sell signal. It only acts on finished bars, once per bar.
 */
public final class BotRun {
    public String id = "br-" + Ids.next(), bot, symbol, tf = "1D";
    public double dollars = 5000;
    public boolean on = true;
    /** Bar time of the last bar this run has looked at, so it acts on each bar once. */
    public String lastBar = "";
    /** Shares this run bought and still holds. */
    public double shares;
    public String started = "", status = "";

    public static BotRun from(Map<String, Object> m) {
        BotRun r = new BotRun();
        r.id = Json.str(m, "id", r.id); r.bot = Json.str(m, "bot", "trend"); r.symbol = Json.str(m, "symbol", "SPY"); r.tf = Json.str(m, "tf", "1D");
        r.dollars = Json.num(m, "dollars", 5000); r.on = Json.bool(m, "on", true); r.lastBar = Json.str(m, "lastBar", "");
        r.shares = Json.num(m, "shares", 0); r.started = Json.str(m, "started", ""); r.status = Json.str(m, "status", "");
        return r;
    }
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("bot", bot); m.put("symbol", symbol); m.put("tf", tf); m.put("dollars", dollars); m.put("on", on);
        m.put("lastBar", lastBar); m.put("shares", shares); m.put("started", started); m.put("status", status);
        return m;
    }
}
