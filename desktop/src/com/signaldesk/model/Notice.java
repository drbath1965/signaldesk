package com.signaldesk.model;

import com.signaldesk.json.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/** One alert that went off: shown as a desktop notification and kept in the Alerts inbox. */
public final class Notice {
    public static final int KEEP = 200;
    public String id = "nt-" + Ids.next(), time = "", symbol = "", title = "", text = "", alertId = "", tf = "";
    /** "up" for good-news style (buy, price reached going up), "down" for sell or falling, "" otherwise: picks the colour. */
    public String tone = "";
    public boolean read;

    public static Notice from(Map<String, Object> m) {
        Notice n = new Notice();
        n.id = Json.str(m, "id", n.id); n.time = Json.str(m, "time", ""); n.symbol = Json.str(m, "symbol", ""); n.title = Json.str(m, "title", "");
        n.text = Json.str(m, "text", ""); n.alertId = Json.str(m, "alertId", ""); n.tf = Json.str(m, "tf", ""); n.tone = Json.str(m, "tone", ""); n.read = Json.bool(m, "read", false);
        return n;
    }
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("time", time); m.put("symbol", symbol); m.put("title", title); m.put("text", text); m.put("alertId", alertId); m.put("tf", tf); m.put("tone", tone); m.put("read", read);
        return m;
    }
}
