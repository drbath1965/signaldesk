# Signal Desk

An app for learning about investing and researching stocks, ETFs, mutual funds and crypto. Pick any symbol and its full price history downloads and charts automatically. Every symbol gets a transparent 0–100 score with the reasons behind it, a screener ranks whole lists, a practice portfolio lets you trade with pretend money at real prices, and short lessons with quizzes explain everything on screen.

Version 2.0 of the desktop app is about investing and learning only. The household budget, bills, debt, net worth and retirement sections of version 1 were removed; they remain in this repository's history (version 1.1.0 and earlier).

![Workspace in the Terminal theme](docs/workspace-terminal.png)

## Sections

- **Markets** (home): S&P 500, Nasdaq, Dow, Russell 2000 and Bitcoin; your watchlist with price, day, 1-month and 1-year change, score and today's call; the highest-scoring symbols you've looked at; and your practice and learning progress.
- **Workspace**: a one-screen trading desk. A ticker strip (S&P 500, Nasdaq, Dow, Bitcoin, Ether) with sparklines; a feed status panel; an instrument list with Instruments, Watchlist and Ranking tabs, search and watchlist stars; a chart at 1m, 5m, 15m, 30m, 1H, 4H, 1D or 1W with candles, OHLC or line, EMA 20/50/200 with live values, Bollinger Bands, volume, RSI and MACD, scroll-to-zoom and a pop-out window; a structural view (trend, swing structure, momentum, ATR volatility, ADX market state); plain-language observations; and a row of strategy bots.
- **Bots** (on Workspace): Trend Rider, Breakout, Opening Range, Swing Dip, Momentum, Snapback (mean reversion), Scalper, Trend Turn and My Strategy (your Research settings). Each shows Ready, In trade, Exit, Watching, Idle or Offline for the chart on screen, explains its rules, and backtests itself on those bars against buy-and-hold. Switch one on and it trades a symbol and timeframe in the practice portfolio automatically, once per finished bar, while the app is open. Bots are long-only and never touch a real account.
- **Research**: company financials from SEC filings for US stocks (revenue, net income, P/E, price-to-book, return on equity, debt to equity, margins, revenue and EPS growth, earnings yield and the Piotroski F-score); line, candlestick or OHLC charts over the full daily history with SMA, EMA 21, SMA 200, Bollinger Bands, volume, RSI and MACD; the Signal Desk score with its four parts and plain-language reasons; key statistics (returns from 1 month to 5 years, 52-week range, volatility, drawdown, beta against the S&P 500, average volume); and the buy/sell rules backtested over five years against buy-and-hold.
- **Picks**: rank 30 large US stocks, 15 ETFs, 12 mutual funds, 38 dividend payers (30 companies and 8 dividend ETFs), 10 cryptocurrencies or your watchlist. Sort by score, dividend yield, 1-year or 3-month return, volatility or drawdown.
- **Find stocks under $X** (on Picks): type a price and get the 60 largest US stocks at or under it, ranked by score, after leaving out penny-stock territory (under $300M market value or 500K shares a day) and non-US companies. Edit the screen to change any of that.
- **My screens** (on Picks): build and save your own screens. Look in the whole market (every NYSE, Nasdaq and NYSE American stock, filtered instantly by exchange, sector, price, market value, volume and US-only from today's market data, with the largest matches downloaded and ranked), or in chosen lists and extra tickers, which kinds to keep (stock, ETF, mutual fund, crypto), and any rules: minimum score, dividend yield, 1-year and 3-month return, maximum volatility and 1-year drop, price above its 200-day average, today's call. Starts from blank or from a template (Dividend income, Strong uptrends, Calm and steady funds), and shows how many symbols pass as you type.
- **Strategies**: nine published stock-picking strategies as ready-made screens: Momentum (12-1), Low volatility, Dogs of the Dow, Dividend growers, Value (low P/E and P/B), Quality, Greenblatt's Magic Formula, the Piotroski F-score and CAN SLIM (partial). Each explains the idea, lists its exact rules, names its source (Jegadeesh & Titman, Fama & French, Novy-Marx, Greenblatt, Piotroski, O'Neil and others), summarizes how it has done in published research and when it struggled, and picks today's stocks from the largest 100 or 300 US stocks, the Dow 30, the dividend list or your watchlist. The four price-based strategies also get a 10-year rebalanced backtest against the same stocks held in equal amounts, with the weakest stretch called out.
- **Crypto**: buy and sell signals for the 10 major coins (plus any crypto on your watchlist) from the Crypto Trend strategy, on 1H, 4H or 1D bars. A Bitcoin market filter banner (risk on or off); a signal board with price, 24h, 7-day and 30-day change, the current signal (Buy, Sell, Hold, Wait), when it fired, how many of the four buy conditions hold, the trailing stop and the backtest against holding; and for the selected coin a chart with buy/sell markers, EMA lines, open-trade shading and the trailing stop, a "signal now" card with the condition checklist, the signal history with each trade's result, a backtest after fees, adjustable settings, and a switch to let the Crypto Trend bot trade the coin in the practice portfolio.
- **Alerts**: get told when a price reaches a level, today's call changes, Crypto Trend gives a new buy or sell (on one coin or every coin), or a Workspace bot turns Ready or Exit. Alerts are checked about once a minute on any page while Signal Desk is open, even minimized, and announced with a desktop notification (where the computer supports it), a sound, a message in the window, a count on the sidebar and in the window title, and an inbox of the last 200. Set them on the Alerts page or with the Set alert, Alert and Notify me buttons on Research, Workspace and Crypto; price alerts show as dashed lines on the Workspace chart.
- **Directory**: every US-listed stock, ETF and mutual fund (Nasdaq, NYSE, NYSE American, NYSE Arca, Cboe BZX, IEX and Nasdaq's mutual fund list), downloaded from the official Nasdaq Trader symbol directory and refreshed weekly. Search by symbol or name; filter by exchange and type (stocks, ETFs, mutual funds, or warrants, rights, units and preferreds); see price and score for anything already downloaded; select up to 500 at a time to download prices, add to the watchlist, or rank as a custom screen on Picks.
- **Practice**: a paper-trading portfolio that starts with $100,000 of pretend money. Buy and sell in dollars or shares (fractions allowed) at the latest close, and compare your results with the S&P 500 over the same period.
- **Learn**: 15 lessons from "what you own when you buy a stock" to "backtests and their limits", each with a three-question quiz, plus a searchable glossary of 85 terms. Every statistic, score part and chart control has a **?** button that explains it and links to the glossary.
- **Backlog**: the project's own to-do board.

### How the score works
Each symbol is scored from its price history alone, so stocks, funds and crypto are judged the same way:

| Part | Weight | What it measures |
|---|---|---|
| Trend | 30% | Price against its 50- and 200-day averages, and whether the 200-day is rising |
| Momentum | 30% | 12-month return (60%) and 3-month return (40%) |
| Risk | 25% | Yearly volatility (60%) and the worst drop in the past year (40%); calmer scores higher |
| Timing | 15% | The buy/sell rules' current call; overbought RSI subtracts |

70 and up is Strong, 55–69 Positive, 40–54 Neutral, 25–39 Weak, below 25 Weakest. The score is a screen for research. It knows nothing about earnings, valuation or news, and it is not advice.

![Research](docs/research.png)

| Picks | Practice | Learn |
|---|---|---|
| ![Picks](docs/picks.png) | ![Practice](docs/practice.png) | ![Learn](docs/learn.png) |

| Markets | Workspace, light theme | Workspace, 5-minute bars |
|---|---|---|
| ![Markets](docs/markets.png) | ![Workspace light](docs/workspace-light.png) | ![Workspace 5m](docs/workspace-5m.png) |

| A custom screen | The screen editor |
|---|---|
| ![Custom screen](docs/picks-screen.png) | ![Screen editor](docs/screen-editor.png) |

### The Crypto Trend strategy
Long-only and built for coins that trade around the clock and swing hard. **Buy** when all four conditions hold (EMA 21 above EMA 50 with price above EMA 50; RSI between 50 and 75; Bitcoin above its own 50 EMA; price above EMA 21) and a trigger fires: EMA 21 crossing above EMA 50, a close above the prior 20-bar high, or a close back above EMA 21 after a dip. **Sell** on a close below the trailing stop (highest close since buying minus 3 × the 14-bar ATR, only ever raised) or when EMA 21 crosses below EMA 50. Backtests charge 0.1% per side. Every setting can be changed on the page.

![Crypto](docs/crypto.png)

### Whole-market data
Whole-market screens use Nasdaq's stock screener feed (the data behind nasdaq.com's screener page): one request per exchange gives price, day change, volume, market value, sector, industry and country for every listed stock. It's saved in `listings/market.json` and refreshed when more than a day old. Only the stocks that pass the market filters have their full price histories downloaded.

![Stocks under $20](docs/picks-under.png)

### Strategies and company financials
Company financials come from the SEC's public XBRL data (EDGAR "frames"): one request per line item downloads that figure for every US-listed company for a calendar year, so the whole market's annual revenue, profits, cash flow, assets, debt, equity and share counts arrive in about 40 requests. They're matched to tickers with the SEC's ticker list, saved in `listings/fundamentals.json` and refreshed weekly. No account or key is needed; requests identify the app as the SEC asks and stay well under its rate limit.

Price-based strategies are backtested over the last 10 years: momentum and low volatility rebalance monthly, Dogs of the Dow and dividend growers yearly, holding the top 10 in equal amounts against the whole universe in equal amounts, before costs and taxes. The universe is today's list of stocks, so companies that failed or were taken over are missing (survivorship bias); the page says so. Strategies built on company financials show their published results instead, since a fair test needs many past years of filings.

![Strategies](docs/strategies.png)

### Alerts
A price alert fires once when the price reaches its level (going up if the level was above the price when you set it, down if below) and then switches off; Re-arm turns it back on. Call, crypto and bot alerts keep running: the first check only records where things stand, and each change after that is announced once. Crypto signals count only on finished bars, because the newest bar is still forming. Alerts never trade.

![Alerts](docs/alerts.png)

### Themes
Light, Dark and Terminal (near-black with neon green accents, styled after trading terminals). Switch at the bottom of the sidebar.

### Intraday bars
Minute and hourly bars come from Yahoo's intraday service: 1-minute bars for the last 7 days, 5- to 30-minute bars for 60 days and hourly bars for about 2 years. They are saved in `prices/intraday/` and refreshed every minute while the Workspace is open. 4-hour bars are built from hourly ones and weekly bars from the daily history. The newest intraday bar may still be forming, so bots act on the last finished bar.

### Dividends
Dividend yield is worked out from the price history: Yahoo's adjusted close steps up on each ex-dividend day, and the size of the step gives the payout. Yield is the past 12 months' payouts divided by today's price, and Research also shows the amount paid and how it compares with the year before. For mutual funds the figure includes capital-gain distributions.

## Desktop app

Signal Desk is a desktop app only. The project backlog is tracked on a separate live page in claude.ai.

### Run
Double-click `SignalDesk-2.5.0.jar` (the number is the version), or:

```sh
java -jar SignalDesk-2.5.0.jar
```

Requires Java 17 or newer. There are no other dependencies. Opening a version 1 data file keeps a copy as `backups/studio-v1-<date>.json` and turns its investment symbols into your watchlist.

### Build
```sh
cd desktop
./build.sh        # produces desktop/SignalDesk-<version>.jar
```
The version lives in `desktop/VERSION`. Change it there and rebuild; the jar's name, its manifest and the version shown in the app all follow. Lesson, glossary and explanation text lives in `desktop/tools/learn_content.py`; run it to regenerate `desktop/res/content/learn.json`.

### Code layout
```
desktop/src/com/signaldesk/
  App.java          entry point: loads studio.json (or starts fresh) and opens the window
  json/             dependency-free JSON reader and writer
  model/            watchlist, practice portfolio, lesson progress, strategy settings, backlog
  signals/          price series, indicators, buy/sell engine, key statistics, the score, asset types
  store/            file storage, daily backups, saved prices, Yahoo Finance downloads and search, screener lists
  learn/            loads lessons, quizzes, glossary and explanations
  ui/               Swing window, theme (light and dark), widgets, charts, background price service
  ui/views/         one class per section
desktop/res/        bundled fonts (licenses included) and learning content
desktop/test/       AlertTest (each alert rule, saving, an alert going off in a running app), StrategyTest (every strategy picks by its rules; backtests), FundamentalsTest (SEC download, tag fallbacks, ratios, F-score), MarketTest (whole-market data and screens, the under-$X finder), ListingsTest (symbol directory download, parsing and classification), BotTest (timeframes, every bot, structure, the Crypto Trend strategy, a bot trading the practice portfolio), Roundtrip (save, reload, version 1 migration), Shots (renders each section),
                    AutoPrices + mock/yahoo_mock.py (end-to-end downloads against a local stand-in server),
                    HistoryTest (full download, saved file, incremental merge, re-download after a dividend),
                    ChartShots (renders the chart types)
```

### Prices
Type a ticker (MSFT, VOO, VFIAX, BTC-USD) or a name (Microsoft, Bitcoin) on the Research page and pick a match. The symbol's entire daily history (open, high, low, close, adjusted close and volume) downloads from Yahoo Finance's public chart service and is saved as `SignalDesk/prices/<SYMBOL>.csv` in the standard `Date,Open,High,Low,Close,Adj Close,Volume` layout, which opens in Excel. After the first download only the last month is fetched and merged in. If those days no longer match what's saved (a split or dividend changed past adjusted prices), the full history is downloaded again. While Research is open prices refresh every 5 minutes; the indexes, your watchlist and practice positions update when the app opens. Crypto trades every day, so its returns and volatility are annualized over 365 days rather than about 252. No account or API key is needed. If the service can't be reached, the last saved prices are shown. Yahoo's service is free but unofficial, so it can change without notice.

Charts show adjusted prices, so candles, the close line and every indicator stay on one consistent scale across splits and dividends. Chart type, range and indicators are remembered in `SignalDesk/settings.json`.

## Not financial advice
Signal Desk is an education and screening tool. Scores rank past price behavior, backtests describe the past, and nothing here is a recommendation to buy or sell. Consider your own goals, and a qualified professional, before investing real money.
