# Stand-in for Yahoo Finance's chart and search services, answering in their documented JSON shape.
import json, math, os, random, sys, time, datetime
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlparse, parse_qs, unquote
KNOWN = {"MSFT": ("Microsoft Corporation", 420.0), "AAPL": ("Apple Inc.", 230.0), "VTI": ("Vanguard Total Stock Market Index Fund ETF Shares", 300.0),
         "VXUS": ("Vanguard Total International Stock Index Fund ETF Shares", 65.0), "BND": ("Vanguard Total Bond Market Index Fund ETF Shares", 72.0), "BRK-B": ("Berkshire Hathaway Inc.", 470.0)}
LOG = []
DIV_FLAG = "/tmp/yahoo_mock_dividend"   # when this file exists, past adjusted closes shift (as after a dividend)
ETFS = {"SPYD","DVY","HDV","NOBL","DGRO","VIG","VYM","SCHD","VTI","VXUS","BND","SPY","VOO","QQQ","IWM","VEA","VWO","AGG","TLT","GLD","VNQ","SCHD","XLK"}
def kind(sym):
    if sym.startswith("^"): return "INDEX"
    if sym.endswith("-USD"): return "CRYPTOCURRENCY"
    if sym in ETFS: return "ETF"
    if len(sym) == 5 and sym.endswith("X"): return "MUTUALFUND"
    return "EQUITY"
# low-priced stocks for the "under $X" finder: price, market cap, volume, sector, country, exchange
CHEAP = {"F": (11.8, 47e9, 60e6, "Consumer Discretionary", "United States", "nyse"), "SOFI": (14.2, 15e9, 45e6, "Finance", "United States", "nasdaq"),
  "PLUG": (2.4, 2.1e9, 30e6, "Industrials", "United States", "nasdaq"), "NIO": (5.1, 10e9, 50e6, "Consumer Discretionary", "China", "nyse"),
  "SIRI": (19.5, 7e9, 4e6, "Telecommunications", "United States", "nasdaq"), "AAL": (16.9, 11e9, 25e6, "Industrials", "United States", "nasdaq"),
  "CCL": (18.4, 24e9, 20e6, "Consumer Discretionary", "United States", "nyse"), "LUMN": (7.3, 7.4e9, 15e6, "Telecommunications", "United States", "nyse"),
  "RIG": (3.9, 3.4e9, 22e6, "Energy", "United States", "nyse"), "NOK": (4.6, 25e9, 18e6, "Technology", "Finland", "nyse"),
  "VALE": (9.8, 42e9, 30e6, "Basic Materials", "Brazil", "nyse"), "SNAP": (8.9, 15e9, 28e6, "Technology", "United States", "nyse"),
  "LYFT": (13.6, 5.6e9, 12e6, "Technology", "United States", "nasdaq"), "HBAN": (16.2, 23e9, 17e6, "Finance", "United States", "nasdaq"),
  "KEY": (17.7, 17e9, 9e6, "Finance", "United States", "nyse"), "RF": (19.0, 17e9, 8e6, "Finance", "United States", "nyse"),
  "CLF": (10.4, 5e9, 11e6, "Basic Materials", "United States", "nyse"), "WBD": (9.2, 23e9, 25e6, "Consumer Discretionary", "United States", "nasdaq"),
  "TINY": (1.7, 45e6, 300e3, "Health Care", "United States", "nasdaq"), "THIN": (6.5, 900e6, 120e3, "Industrials", "United States", "amex"),
  "UEC": (6.8, 2.8e9, 9e6, "Energy", "United States", "amex"), "KGC": (9.6, 12e9, 14e6, "Basic Materials", "Canada", "nyse")}
def info(sym):
    if sym in CHEAP: return sym + " Corporation", CHEAP[sym][0]
    if sym in KNOWN: return KNOWN[sym]
    rnd = random.Random("px" + sym); k = kind(sym)
    base = {"INDEX": {"^GSPC": 6050.0, "^IXIC": 19800.0, "^DJI": 44700.0, "^RUT": 2400.0}.get(sym, 5000.0), "CRYPTOCURRENCY": {"BTC-USD": 91000.0, "ETH-USD": 3200.0, "SOL-USD": 180.0, "XRP-USD": 2.2, "ADA-USD": 0.8, "DOGE-USD": 0.31, "AVAX-USD": 35.0, "LINK-USD": 21.0, "LTC-USD": 100.0, "DOT-USD": 7.0}.get(sym, 50.0), "MUTUALFUND": 120.0}.get(k, 40 + rnd.random() * 400)
    nm = {"INDEX": "Index " + sym[1:], "CRYPTOCURRENCY": sym[:-4] + " USD", "MUTUALFUND": sym + " Index Fund Admiral Shares", "ETF": sym + " Index ETF"}.get(k, sym + " Holdings Inc.")
    return nm, base
def series(sym):
    name, px = info(sym); rnd = random.Random(sym); k = kind(sym)
    crypto = k == "CRYPTOCURRENCY"; fund = k == "MUTUALFUND"
    sig = 0.035 if crypto else 0.004 if sym in ("BND", "AGG", "VBTLX") else 0.010 if k in ("INDEX", "MUTUALFUND", "ETF") else 0.017
    drift = rnd.gauss(0.0003, 0.0003) + (0.001 if crypto else 0)
    rows = []
    d = datetime.date(2014, 9, 17) if crypto else datetime.date(1990, 1, 2); p = px * (0.002 if crypto else 0.05)
    while d <= datetime.date.today():
        if crypto or d.weekday() < 5:
            o = p * (1 + 0.004 * rnd.gauss(0, 1))
            p *= math.exp(drift + sig * rnd.gauss(0, 1))
            c = p
            h = max(o, c) * (1 + abs(rnd.gauss(0, 1)) * 0.006); l = min(o, c) * (1 - abs(rnd.gauss(0, 1)) * 0.006)
            t = int(datetime.datetime(d.year, d.month, d.day, 14, 30, tzinfo=datetime.timezone.utc).timestamp())
            if fund: o = h = l = c
            rows.append([t, o, h, l, c, 0 if fund else int(1e6 * (1 + abs(rnd.gauss(0, 1))))])
        d += datetime.timedelta(days=1)
    # end near a realistic price: scale the whole walk so the last close lands on the base price
    f = px / rows[-1][4]
    rows = [[r[0], round(r[1] * f, 4), round(r[2] * f, 4), round(r[3] * f, 4), round(r[4] * f, 4), r[5]] for r in rows]
    return name, rows
# yearly dividend yield of symbols that pay one (quarterly; bond funds monthly)
DIVS = {"KO": .03, "PEP": .028, "JNJ": .031, "PG": .024, "XOM": .034, "CVX": .042, "VZ": .064, "T": .05, "MO": .075, "PM": .04,
        "ABBV": .035, "PFE": .065, "MRK": .03, "IBM": .03, "MMM": .022, "O": .056, "MCD": .023, "HD": .024, "JPM": .021, "CSCO": .027,
        "TXN": .028, "KMB": .037, "CL": .022, "DUK": .037, "SO": .033, "NEE": .03, "LMT": .028, "UPS": .05, "CAT": .015, "WMT": .01,
        "SCHD": .036, "VYM": .028, "DVY": .035, "HDV": .034, "NOBL": .02, "SPYD": .044, "DGRO": .022, "VIG": .017,
        "AAPL": .0045, "MSFT": .008, "VOO": .012, "SPY": .012, "VTI": .013, "VFIAX": .012, "BND": .037, "AGG": .036}
GROWERS = {"KO", "PG", "JNJ", "MCD", "PEP", "CL"}
def factors(sym, rows):
    """Adjusted-close factors: each dividend lowers every earlier adjusted close, as Yahoo's adjclose does."""
    y = DIVS.get(sym, 0); n = len(rows); f = [1.0] * n
    if not y: return f
    step = 21 if sym in ("BND", "AGG") else 63; per = 12 if step == 21 else 4
    cum = 1.0
    for i in range(n - 1, 0, -1):
        f[i] = cum
        if (n - 1 - i) % step == 10:   # ex-dividend day
            # growers raise a fixed payout 6% every year; the others pay a fixed yield on the current price
            amt = y / per * rows[-1][4] / 1.06 ** (datetime.date.today().year - datetime.date.fromtimestamp(rows[i][0]).year) if sym in GROWERS else y / per * rows[i - 1][4]
            cum *= 1 - amt / rows[i - 1][4]
    f[0] = cum
    return f
def chart(sym, q):
    name, rows = series(sym)
    fs = factors(sym, rows)
    if "range" in q and q["range"][0] == "1mo": rows = rows[-31:]; fs = fs[-31:]
    div = os.path.exists(DIV_FLAG)
    ts = [r[0] for r in rows]
    adj = [round(r[4] * fs[i] * (0.97 if div and i < len(rows) - 5 else 1.0) * 0.99, 4) for i, r in enumerate(rows)]
    q0 = {"open": [r[1] for r in rows], "high": [r[2] for r in rows], "low": [r[3] for r in rows], "close": [r[4] for r in rows], "volume": [r[5] for r in rows]}
    q0["close"][len(rows) // 2] = None; adj[len(rows) // 2] = None   # a holiday gap, as Yahoo sometimes sends
    return {"chart": {"result": [{"meta": {"currency": "USD", "symbol": sym, "exchangeName": "NMS", "fullExchangeName": "NasdaqGS", "gmtoffset": -18000,
        "dataGranularity": "1d", "instrumentType": kind(sym), "longName": name, "shortName": name[:20], "regularMarketPrice": rows[-1][4]}, "timestamp": ts,
        "indicators": {"quote": [q0], "adjclose": [{"adjclose": adj}]}}], "error": None}}
def intraday(sym, q):
    """Minute or hourly bars that wander from each day's open to the daily close, inside the session."""
    iv = q["interval"][0]; mins = {"1m": 1, "2m": 2, "5m": 5, "15m": 15, "30m": 30, "60m": 60, "90m": 90}[iv]
    days = int(q.get("range", ["7d"])[0].rstrip("d"))
    name, rows = series(sym); k = kind(sym); crypto = k == "CRYPTOCURRENCY"
    off = 0 if crypto else -18000
    cut = datetime.date.today() - datetime.timedelta(days=days)
    rnd = random.Random(sym + iv)
    out = []; prev = None
    for r in rows:
        d = datetime.datetime.fromtimestamp(r[0], datetime.timezone.utc).date()
        if d <= cut: prev = r[4]; continue
        if prev is None: prev = r[1]
        start = datetime.datetime(d.year, d.month, d.day, 0, 0, tzinfo=datetime.timezone.utc) if crypto else datetime.datetime(d.year, d.month, d.day, 14, 30, tzinfo=datetime.timezone.utc)
        n = (24 * 60 if crypto else 390) // mins
        if d == datetime.date.today():   # today's session so far
            n = max(1, min(n, int((datetime.datetime.now(datetime.timezone.utc) - start).total_seconds() // 60 // mins) + 1))
        o0, c1 = prev, r[4]; p = o0; sd = abs(math.log(c1 / o0)) / math.sqrt(n) + 0.0015 * (3 if crypto else 1) * math.sqrt(mins / 60)
        for j in range(n):
            frac = (j + 1) / n
            target = o0 * (c1 / o0) ** frac
            o = p; p = target * math.exp(sd * rnd.gauss(0, 1) * (1 - frac) ** 0.5)
            h = max(o, p) * (1 + abs(rnd.gauss(0, 1)) * sd * .4); l = min(o, p) * (1 - abs(rnd.gauss(0, 1)) * sd * .4)
            t = int((start + datetime.timedelta(minutes=j * mins)).timestamp())
            v = 0 if k == "MUTUALFUND" else int(r[5] / n * (1.6 if j < 3 or j > n - 4 else 1) * (0.6 + rnd.random()))
            out.append([t, round(o, 4), round(h, 4), round(l, 4), round(p, 4), v])
        prev = r[4]
    q0 = {"open": [x[1] for x in out], "high": [x[2] for x in out], "low": [x[3] for x in out], "close": [x[4] for x in out], "volume": [x[5] for x in out]}
    return {"chart": {"result": [{"meta": {"currency": "USD", "symbol": sym, "exchangeName": "NMS", "fullExchangeName": "NasdaqGS", "gmtoffset": off,
        "dataGranularity": iv, "instrumentType": kind(sym), "longName": name, "shortName": name[:20], "regularMarketPrice": out[-1][4] if out else 0},
        "timestamp": [x[0] for x in out], "indicators": {"quote": [q0]}}], "error": None}}
NASDAQ_LISTED = """Symbol|Security Name|Market Category|Test Issue|Financial Status|Round Lot Size|ETF|NextShares
AAPL|Apple Inc. - Common Stock|Q|N|N|100|N|N
MSFT|Microsoft Corporation - Common Stock|Q|N|N|100|N|N
NVDA|NVIDIA Corporation - Common Stock|Q|N|N|100|N|N
AMZN|Amazon.com, Inc. - Common Stock|Q|N|N|100|N|N
GOOGL|Alphabet Inc. - Class A Common Stock|Q|N|N|100|N|N
META|Meta Platforms, Inc. - Class A Common Stock|Q|N|N|100|N|N
COST|Costco Wholesale Corporation - Common Stock|Q|N|N|100|N|N
NFLX|Netflix, Inc. - Common Stock|Q|N|N|100|N|N
ADBE|Adobe Inc. - Common Stock|Q|N|N|100|N|N
INTC|Intel Corporation - Common Stock|Q|N|N|100|N|N
CSCO|Cisco Systems, Inc. - Common Stock|Q|N|N|100|N|N
SOFI|SoFi Technologies, Inc. - Common Stock|Q|N|N|100|N|N
PLUG|Plug Power, Inc. - Common Stock|S|N|N|100|N|N
QQQ|Invesco QQQ Trust, Series 1|G|N|N|100|Y|N
VXUS|Vanguard Total International Stock ETF|G|N|N|100|Y|N
BND|Vanguard Total Bond Market ETF|G|N|N|100|Y|N
ABCDW|ABCD Acquisition Corp. - Warrant|S|N|N|100|N|N
ABCDU|ABCD Acquisition Corp. - Unit|S|N|N|100|N|N
ZXZZT|NASDAQ TEST STOCK|G|Y|N|100|N|N
File Creation Time: 1203202618:00|||||||
"""
OTHER_LISTED = """ACT Symbol|Security Name|Exchange|CQS Symbol|ETF|Round Lot Size|Test Issue|NASDAQ Symbol
BRK.B|Berkshire Hathaway Inc. Class B Common Stock|N|BRK.B|N|100|N|BRK=B
JPM|JP Morgan Chase & Co. Common Stock|N|JPM|N|100|N|JPM
KO|Coca-Cola Company (The) Common Stock|N|KO|N|100|N|KO
XOM|Exxon Mobil Corporation Common Stock|N|XOM|N|100|N|XOM
F|Ford Motor Company Common Stock|N|F|N|100|N|F
T|AT&T Inc.|N|T|N|100|N|T
PFE|Pfizer, Inc. Common Stock|N|PFE|N|100|N|PFE
BAC|Bank of America Corporation Common Stock|N|BAC|N|100|N|BAC
BAC$K|Bank of America Corporation Depositary shares each representing 1/1,000th of a share of 6.45% Preferred Stock|N|BACpK|N|100|N|BAC-K
SPY|SPDR S&P 500 ETF Trust|P|SPY|Y|100|N|SPY
VOO|Vanguard S&P 500 ETF|P|VOO|Y|100|N|VOO
SCHD|Schwab U.S. Dividend Equity ETF|P|SCHD|Y|100|N|SCHD
GLD|SPDR Gold Trust, SPDR Gold Shares|P|GLD|Y|100|N|GLD
UEC|Uranium Energy Corp. Common Stock|A|UEC|N|100|N|UEC
XYZ.WS|XYZ Holdings Warrants|N|XYZ.WS|N|100|N|XYZ=
CBOE1|Cboe Test Security|Z|CBOE1|N|100|Y|CBOE1
File Creation Time: 1203202618:00||||||||
"""
FUNDS = """Fund Symbol|Fund Name|Fund Family Name|Type|Category|Pricing Agent
VFIAX|Vanguard 500 Index Fund;Admiral|Vanguard|MF|O|Vanguard
VTSAX|Vanguard Total Stock Market Index Fund;Admiral|Vanguard|MF|O|Vanguard
FXAIX|Fidelity 500 Index Fund|Fidelity Investments|MF|O|Fidelity
AGTHX|American Funds The Growth Fund of America;A|American Funds|MF|O|Capital Group
DODGX|Dodge & Cox Stock Fund;I|Dodge & Cox|MF|O|Dodge & Cox
VMFXX|Vanguard Federal Money Market Fund|Vanguard|$$|O|Vanguard
ANNUX|Example Annuity Separate Account|Example Life|AN|O|Example
File Creation Time: 1203202618:00|||||
"""
LISTS = {"nasdaqlisted.txt": NASDAQ_LISTED, "otherlisted.txt": OTHER_LISTED, "mfundslist.txt": FUNDS}
def screener(exchange):
    """Nasdaq's stock screener feed: one row per stock with price, change, volume, market value, sector."""
    big = {"AAPL": (3.4e12, "Technology"), "MSFT": (3.1e12, "Technology"), "NVDA": (2.8e12, "Technology"), "AMZN": (2.0e12, "Consumer Discretionary"),
           "GOOGL": (2.1e12, "Technology"), "META": (1.3e12, "Technology"), "COST": (4e11, "Consumer Staples"), "NFLX": (3e11, "Consumer Discretionary"),
           "ADBE": (2e11, "Technology"), "INTC": (9e10, "Technology"), "CSCO": (2.3e11, "Technology"), "JPM": (6.5e11, "Finance"), "KO": (3e11, "Consumer Staples"),
           "XOM": (5e11, "Energy"), "PFE": (1.5e11, "Health Care"), "BAC": (3.3e11, "Finance"), "BRK/B": (9.8e11, "Finance"), "T": (1.9e11, "Telecommunications")}
    ex_of = {"AAPL": "nasdaq", "MSFT": "nasdaq", "NVDA": "nasdaq", "AMZN": "nasdaq", "GOOGL": "nasdaq", "META": "nasdaq", "COST": "nasdaq", "NFLX": "nasdaq",
             "ADBE": "nasdaq", "INTC": "nasdaq", "CSCO": "nasdaq", "JPM": "nyse", "KO": "nyse", "XOM": "nyse", "PFE": "nyse", "BAC": "nyse", "BRK/B": "nyse", "T": "nyse"}
    rows = []
    for sym, (cap, sec) in big.items():
        if ex_of[sym] != exchange: continue
        name, px = info(sym.replace("/", "-"))
        rows.append({"symbol": sym, "name": name + " Common Stock", "lastsale": "$%.2f" % px, "netchange": "0.85", "pctchange": "0.62%", "volume": "25000000",
                     "marketCap": "{:,.2f}".format(cap), "country": "United States", "ipoyear": "1990", "industry": sec + " Services", "sector": sec, "url": "/market-activity/stocks/" + sym.lower()})
    for sym, (px, cap, vol, sec, co, ex) in CHEAP.items():
        if ex != exchange: continue
        rows.append({"symbol": sym, "name": sym + " Corporation Common Stock", "lastsale": "$%.2f" % px, "netchange": "-0.12", "pctchange": "-1.10%", "volume": str(int(vol)),
                     "marketCap": "{:,.2f}".format(cap), "country": co, "ipoyear": "", "industry": sec + " Services", "sector": sec, "url": "/market-activity/stocks/" + sym.lower()})
    rows.append({"symbol": "NOPX", "name": "No Price Inc.", "lastsale": "NA", "netchange": "", "pctchange": "", "volume": "0", "marketCap": "", "country": "", "ipoyear": "", "industry": "", "sector": "", "url": ""})
    return {"data": {"asOf": None, "headers": {"symbol": "Symbol", "name": "Name"}, "rows": rows}, "message": None, "status": {"rCode": 200}}
# ---- SEC EDGAR stand-in: company_tickers.json and XBRL frames, with made-up but consistent annual figures
DOW = ["AAPL","AMGN","AMZN","AXP","BA","CAT","CRM","CSCO","CVX","DIS","GS","HD","HON","IBM","JNJ","JPM","KO","MCD","MMM","MRK","MSFT","NKE","NVDA","PG","SHW","TRV","UNH","V","VZ","WMT"]
SEC_SYMS = sorted(set(DOW) | {"GOOGL", "META", "COST", "NFLX", "ADBE", "INTC", "XOM", "PFE", "BAC", "BRK-B", "T", "F", "SOFI", "AAL", "CCL"})
FIN = {"AXP", "GS", "JPM", "TRV", "V", "BAC", "BRK-B", "SOFI"}
def fin(sym):
    """Two years of figures (latest, prior) for one company. F is built to be a cheap, improving 9-point F-score stock."""
    r = random.Random("fin" + sym); _, px = info(sym)
    if sym == "F":
        sh = 4.0e9; return {"Revenues": (185e9, 176e9), "GrossProfit": (30e9, 26e9), "OperatingIncomeLoss": (11e9, 8e9), "NetIncomeLoss": (8e9, 5e9),
            "NetCashProvidedByUsedInOperatingActivities": (15e9, 9e9), "EarningsPerShareDiluted": (2.0, 1.25), "WeightedAverageNumberOfDilutedSharesOutstanding": (sh, sh * 1.01),
            "Assets": (250e9, 255e9), "AssetsCurrent": (110e9, 100e9), "LiabilitiesCurrent": (90e9, 95e9), "Liabilities": (190e9, 205e9),
            "StockholdersEquity": (60e9, 50e9), "LongTermDebtNoncurrent": (95e9, 105e9), "PropertyPlantAndEquipmentNet": (40e9, 41e9), "CashAndCashEquivalentsAtCarryingValue": (25e9, 22e9)}
    sh = (r.uniform(1, 15) * 1e9)
    cap = px * sh; g = r.uniform(-.1, .4)
    rev0 = cap * r.uniform(.08, .6); rev1 = rev0 / (1 + g)
    gm0 = r.uniform(.2, .7); gm1 = gm0 * r.uniform(.9, 1.1); om0 = gm0 * r.uniform(.2, .6); om1 = gm1 * r.uniform(.2, .6)
    ni0 = rev0 * om0 * .78; ni1 = rev1 * om1 * .78
    as0 = rev0 * r.uniform(.6, 2.5); as1 = as0 / (1 + g * .5)
    eq0 = as0 * r.uniform(.15, .6); eq1 = eq0 * r.uniform(.85, 1.05)
    d = {"GrossProfit": (rev0 * gm0, rev1 * gm1), "OperatingIncomeLoss": (rev0 * om0, rev1 * om1), "NetIncomeLoss": (ni0, ni1),
         "NetCashProvidedByUsedInOperatingActivities": (ni0 * r.uniform(.8, 1.5), ni1 * r.uniform(.8, 1.5)),
         "EarningsPerShareDiluted": (round(ni0 / sh, 2), round(ni1 / (sh * r.uniform(.97, 1.03)), 2)), "WeightedAverageNumberOfDilutedSharesOutstanding": (sh, sh * r.uniform(.97, 1.03)),
         "Assets": (as0, as1), "AssetsCurrent": (as0 * .35, as1 * .35), "LiabilitiesCurrent": (as0 * r.uniform(.15, .35), as1 * r.uniform(.15, .35)),
         "Liabilities": (as0 - eq0, as1 - eq1), "StockholdersEquity": (eq0, eq1), "LongTermDebtNoncurrent": (as0 * r.uniform(.05, .35), as1 * r.uniform(.05, .35)),
         "PropertyPlantAndEquipmentNet": (as0 * r.uniform(.1, .4), as1 * r.uniform(.1, .4)), "CashAndCashEquivalentsAtCarryingValue": (as0 * .08, as1 * .08)}
    # KO files revenue only under the newer tag; banks report no gross profit
    d["RevenueFromContractWithCustomerExcludingAssessedTax" if sym == "KO" else "Revenues"] = (rev0, rev1)
    if sym in FIN: del d["GrossProfit"]
    return d
def cik(sym): return 100000 + SEC_SYMS.index(sym) * 7
def sec_tickers():
    out = {}; i = 0
    for s in SEC_SYMS:
        out[str(i)] = {"cik_str": cik(s), "ticker": s, "title": s + " Corp"}; i += 1
        if s == "GOOGL": out[str(i)] = {"cik_str": cik(s), "ticker": "GOOG", "title": s + " Corp"}; i += 1   # second share class, same company
    return out
SEC_YEAR = 2025
def frame(tag, unit, period):
    inst = period.endswith("Q4I"); y = int(period[2:6]); k = SEC_YEAR - y
    if k not in (0, 1): return None
    data = []
    for s in SEC_SYMS:
        v = fin(s).get(tag)
        if v is None: continue
        data.append({"accn": "0000%06d-%d-000001" % (cik(s), y + 1), "cik": cik(s), "entityName": s.upper() + " CORP", "loc": "US-CA", **({} if inst else {"start": "%d-01-01" % y}), "end": "%d-12-31" % y, "val": v[k]})
    data.append({"accn": "x", "cik": 999999999, "entityName": "NO TICKER LLC", "loc": "US-DE", "end": "%d-12-31" % y, "val": 1})
    return {"taxonomy": "us-gaap", "tag": tag, "ccp": period, "uom": unit, "label": tag, "description": "", "pts": len(data), "data": data}
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urlparse(self.path); LOG.append(u.path); ua = self.headers.get("User-Agent", "")
        if u.path == "/files/company_tickers.json" or u.path.startswith("/api/xbrl/frames/"):
            if "@" not in ua: return self.send(403, {"error": "SEC fair access: declare a contact in the User-Agent"})
            if u.path == "/files/company_tickers.json": return self.send(200, sec_tickers())
            parts = u.path.split("/")   # /api/xbrl/frames/us-gaap/{tag}/{unit}/{period}.json
            f = frame(parts[5], parts[6], parts[7].replace(".json", ""))
            return self.send(200, f) if f else self.send(404, {"error": "not found"})
        if not ua.startswith("Mozilla"): return self.send(403, {"error": "bad agent"})
        if u.path == "/api/screener/stocks":
            return self.send(200, screener(parse_qs(u.query).get("exchange", ["nasdaq"])[0]))
        if u.path.startswith("/dynamic/SymDir/"):
            body = LISTS.get(u.path.split("/")[-1])
            if body is None: return self.send(404, {"error": "no such file"})
            b = body.encode(); self.send_response(200); self.send_header("Content-Type", "text/plain"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b); return
        if u.path.startswith("/v8/finance/chart/"):
            sym = unquote(u.path.split("/")[-1])
            if sym in ("ZZZZ", "NOPE"): return self.send(404, {"chart": {"result": None, "error": {"code": "Not Found", "description": "No data found, symbol may be delisted"}}})
            q = parse_qs(u.query)
            if q.get("interval", ["1d"])[0] != "1d": return self.send(200, intraday(sym, q))
            return self.send(200, chart(sym, q))
        if u.path == "/v1/finance/search":
            q = parse_qs(u.query)["q"][0].lower()
            quotes = [{"symbol": s, "shortname": n[:20], "longname": n, "quoteType": "ETF" if s in ("VTI","VXUS","BND") else "EQUITY", "typeDisp": "ETF" if s in ("VTI","VXUS","BND") else "Equity", "exchDisp": "NASDAQ"}
                      for s, (n, _) in KNOWN.items() if q in s.lower() or q in n.lower()]
            quotes.append({"symbol": "MSFT.MX", "quoteType": "OPTION"})
            return self.send(200, {"quotes": quotes, "news": []})
        self.send(404, {})
    def send(self, code, obj):
        b = json.dumps(obj).encode(); self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
HTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
