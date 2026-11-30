package com.signaldesk.model;

import com.signaldesk.json.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/** Settings for the Crypto page's trend strategy. */
public final class CryptoParams {
    public int fast = 21, slow = 50;
    /** Trailing stop distance in multiples of the 14-bar average true range. */
    public double atrMult = 3.0;
    /** No new buys while RSI is above this (too stretched). */
    public double rsiMax = 75;
    /** Only buy coins other than Bitcoin while Bitcoin is above its slow EMA. */
    public boolean btcFilter = true;
    /** Trading cost per side, as a fraction (0.001 = 0.1%), typical of crypto exchanges. */
    public double fee = 0.001;
    public String tf = "1D";

    public static CryptoParams from(Map<String, Object> m) {
        CryptoParams p = new CryptoParams();
        p.fast = (int) Json.num(m, "fast", 21); p.slow = (int) Json.num(m, "slow", 50); p.atrMult = Json.num(m, "atrMult", 3);
        p.rsiMax = Json.num(m, "rsiMax", 75); p.btcFilter = Json.bool(m, "btcFilter", true); p.fee = Json.num(m, "fee", 0.001);
        p.tf = Json.str(m, "tf", "1D");
        p.fix(); return p;
    }
    public void fix() {
        fast = Math.max(3, Math.min(100, fast)); slow = Math.max(fast + 2, Math.min(300, slow));
        atrMult = Math.max(0.5, Math.min(10, atrMult)); rsiMax = Math.max(50, Math.min(100, rsiMax)); fee = Math.max(0, Math.min(0.02, fee));
    }
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fast", fast); m.put("slow", slow); m.put("atrMult", atrMult); m.put("rsiMax", rsiMax); m.put("btcFilter", btcFilter); m.put("fee", fee); m.put("tf", tf);
        return m;
    }
}
