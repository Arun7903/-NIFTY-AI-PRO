import os
import json
import gzip
import logging
import math
import time
import sys
import hashlib
from datetime import datetime, timezone, timedelta
from zoneinfo import ZoneInfo
from urllib.parse import quote
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError
from typing import List, Optional

import psycopg
from fastapi import FastAPI, HTTPException, Query, Header
from pydantic import BaseModel, Field

# NIFTY AI PRO 10.1.0
# Educational PAPER_ANALYSIS only. No order placement is implemented.

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("nifty-ai-pro")
IST = ZoneInfo("Asia/Kolkata")

app = FastAPI(
    title="NIFTY AI PRO",
    description="Index, equity and commodity market data with educational paper-analysis",
    version="10.1.0"
)

TIMEFRAMES = {"5 MIN": "5", "15 MIN": "15", "30 MIN": "30", "1 HOUR": "60"}

INDEX_INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}

DEFAULT_TOP10 = [
    "RELIANCE", "HDFCBANK", "ICICIBANK", "BHARTIARTL", "INFY",
    "TCS", "ITC", "LT", "SBIN", "AXISBANK"
]
TOP10_EQUITIES = [
    s.strip().upper()
    for s in os.getenv("TOP10_EQUITIES", ",".join(DEFAULT_TOP10)).split(",")
    if s.strip()
]

DEFAULT_NIFTY50_WATCHLIST = [
    "ADANIENT", "ADANIPORTS", "APOLLOHOSP", "ASIANPAINT", "AXISBANK",
    "BAJAJ-AUTO", "BAJFINANCE", "BAJAJFINSV", "BEL", "BHARTIARTL",
    "CIPLA", "COALINDIA", "DRREDDY", "EICHERMOT", "ETERNAL",
    "GRASIM", "HCLTECH", "HDFCBANK", "HDFCLIFE", "HEROMOTOCO",
    "HINDALCO", "HINDUNILVR", "ICICIBANK", "INDUSINDBK", "INFY",
    "ITC", "JIOFIN", "JSWSTEEL", "KOTAKBANK", "LT",
    "M&M", "MARUTI", "NESTLEIND", "NTPC", "ONGC",
    "POWERGRID", "RELIANCE", "SBILIFE", "SBIN", "SHRIRAMFIN",
    "SUNPHARMA", "TATACONSUM", "TATAMOTORS", "TATASTEEL", "TCS",
    "TECHM", "TITAN", "TRENT", "ULTRACEMCO", "WIPRO"
]
NIFTY50_WATCHLIST = [
    s.strip().upper()
    for s in os.getenv("NIFTY50_WATCHLIST", ",".join(DEFAULT_NIFTY50_WATCHLIST)).split(",")
    if s.strip()
]

COMMODITY_UNDERLYINGS = {
    "GOLD": ["GOLD"],
    "SILVER": ["SILVER"],
    "CRUDE OIL": ["CRUDEOIL", "CRUDE OIL"],
    "NATURAL GAS": ["NATURALGAS", "NATURAL GAS"]
}

INSTRUMENT_MASTER_URL = (
    "https://assets.upstox.com/market-quote/instruments/exchange/complete.json.gz"
)
INSTRUMENT_CACHE_SECONDS = 6 * 60 * 60
_instrument_cache = {"loaded_at": 0.0, "rows": None}
_resolved_cache = {}


# ---------------- DATABASE ----------------

def get_db_connection():
    database_url = os.getenv("DATABASE_URL", "").strip()
    if not database_url:
        raise HTTPException(status_code=503, detail="DATABASE_URL is missing in Render.")
    if database_url.startswith("postgres://"):
        database_url = "postgresql://" + database_url[len("postgres://"):]
    return psycopg.connect(database_url, connect_timeout=10)


def initialize_database():
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_signal_history (
                        id BIGSERIAL PRIMARY KEY,
                        market VARCHAR(80) NOT NULL,
                        timeframe VARCHAR(10) NOT NULL,
                        signal_type VARCHAR(10) NOT NULL,
                        entry_price DOUBLE PRECISION,
                        target_1 DOUBLE PRECISION,
                        target_2 DOUBLE PRECISION,
                        stop_loss DOUBLE PRECISION,
                        current_price DOUBLE PRECISION,
                        created_at TIMESTAMPTZ DEFAULT NOW(),
                        source VARCHAR(30) DEFAULT 'AI'
                    )
                """)
                cur.execute("""
                    ALTER TABLE ai_signal_history
                    ALTER COLUMN market TYPE VARCHAR(80)
                """)
                cur.execute("""
                    ALTER TABLE ai_signal_history
                    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
                    ADD COLUMN IF NOT EXISTS outcome VARCHAR(30),
                    ADD COLUMN IF NOT EXISTS target_1_hit_at TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS target_2_hit_at TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS stop_loss_hit_at TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS last_checked_at TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS candle_timestamp TIMESTAMPTZ,
                    ADD COLUMN IF NOT EXISTS outcome_recorded_at TIMESTAMPTZ
                """)
                cur.execute("""
                    CREATE INDEX IF NOT EXISTS idx_ai_signal_active
                    ON ai_signal_history (market, timeframe, status, created_at)
                """)
                cur.execute("""
                    CREATE INDEX IF NOT EXISTS idx_ai_signal_candle
                    ON ai_signal_history (market, timeframe, candle_timestamp)
                """)
                # Keep the oldest row for each candle. Mark historical duplicates,
                # rather than deleting audit/history records.
                cur.execute("""
                    WITH ranked AS (
                        SELECT id,
                               ROW_NUMBER() OVER (
                                   PARTITION BY market, timeframe, candle_timestamp
                                   ORDER BY created_at, id
                               ) AS rn
                        FROM ai_signal_history
                        WHERE candle_timestamp IS NOT NULL
                    )
                    UPDATE ai_signal_history h
                    SET status='SUPERSEDED', outcome='SUPERSEDED',
                        closed_at=COALESCE(h.closed_at, NOW()),
                        last_checked_at=NOW()
                    FROM ranked r
                    WHERE h.id=r.id AND r.rn > 1
                      AND h.status <> 'SUPERSEDED'
                """)
                cur.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS uq_ai_signal_market_tf_candle
                    ON ai_signal_history (market, timeframe, candle_timestamp)
                    WHERE candle_timestamp IS NOT NULL
                """)
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_signal_outcome_archive (
                        id BIGSERIAL PRIMARY KEY,
                        original_signal_id BIGINT UNIQUE NOT NULL,
                        market VARCHAR(80) NOT NULL,
                        timeframe VARCHAR(10) NOT NULL,
                        signal_type VARCHAR(10) NOT NULL,
                        outcome VARCHAR(30) NOT NULL,
                        created_at TIMESTAMPTZ,
                        outcome_recorded_at TIMESTAMPTZ NOT NULL,
                        target_1_hit_at TIMESTAMPTZ,
                        target_2_hit_at TIMESTAMPTZ,
                        stop_loss_hit_at TIMESTAMPTZ,
                        closed_at TIMESTAMPTZ
                    )
                """)
                cur.execute("""
                    CREATE INDEX IF NOT EXISTS idx_signal_archive_outcome_time
                    ON ai_signal_outcome_archive (outcome_recorded_at)
                """)
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_user_settings (
                        client_id VARCHAR(128) PRIMARY KEY,
                        selected_timeframe VARCHAR(10),
                        updated_at TIMESTAMPTZ DEFAULT NOW()
                    )
                """)
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_user_profiles (
                        uid VARCHAR(128) PRIMARY KEY,
                        full_name VARCHAR(160) NOT NULL,
                        phone_number VARCHAR(20) NOT NULL,
                        updated_at TIMESTAMPTZ DEFAULT NOW()
                    )
                """)
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_payment_orders (
                        order_id VARCHAR(80) PRIMARY KEY,
                        uid VARCHAR(128) NOT NULL,
                        plan_code VARCHAR(20) NOT NULL,
                        amount_paise INTEGER NOT NULL,
                        payment_id VARCHAR(80) UNIQUE,
                        status VARCHAR(20) NOT NULL DEFAULT 'CREATED',
                        created_at TIMESTAMPTZ DEFAULT NOW(),
                        paid_at TIMESTAMPTZ
                    )
                """)
                cur.execute("""
                    CREATE INDEX IF NOT EXISTS idx_ai_payment_orders_uid
                    ON ai_payment_orders (uid, created_at DESC)
                """)
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_subscriptions (
                        uid VARCHAR(128) PRIMARY KEY,
                        trial_started_at TIMESTAMPTZ NOT NULL,
                        trial_ends_at TIMESTAMPTZ NOT NULL,
                        plan_code VARCHAR(20),
                        paid_until TIMESTAMPTZ,
                        status VARCHAR(20) NOT NULL DEFAULT 'TRIAL',
                        payment_reference VARCHAR(160),
                        updated_at TIMESTAMPTZ DEFAULT NOW()
                    )
                """)
                cur.execute("""
                    CREATE INDEX IF NOT EXISTS idx_ai_subscriptions_status
                    ON ai_subscriptions (status, trial_ends_at, paid_until)
                """)
        logger.info("Database initialized.")
    except Exception:
        logger.exception("Database initialization failed. API can still serve market data.")


@app.on_event("startup")
def startup_event():
    initialize_database()
    try:
        cleanup_expired_history()
    except Exception:
        logger.exception("Startup retention cleanup failed.")


# ---------------- COMMON ----------------

def clean_text(value):
    import unicodedata
    value = unicodedata.normalize("NFKC", str(value))
    return "".join(c for c in value if unicodedata.category(c) != "Cf").strip()


def normalize_market(value):
    market = clean_text(value).upper().replace("_", " ").replace("-", " ")
    aliases = {
        "NIFTY": "NIFTY 50",
        "NIFTY50": "NIFTY 50",
        "BANKNIFTY": "BANK NIFTY",
        "BANK NIFTY": "BANK NIFTY",
        "CRUDEOIL": "CRUDE OIL",
        "NATURALGAS": "NATURAL GAS",
        "RELIANCE INDUSTRIES": "RELIANCE"
    }
    return aliases.get(market, market)


def validate_timeframe(timeframe):
    tf = clean_text(timeframe).upper()
    if tf not in TIMEFRAMES:
        raise HTTPException(status_code=400, detail="Use 5 MIN, 15 MIN, 30 MIN or 1 HOUR.")
    return tf


def _candle_dt(value):
    try:
        d = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
        if d.tzinfo is None:
            d = d.replace(tzinfo=IST)
        return d.astimezone(timezone.utc)
    except (ValueError, TypeError):
        return None


def _advisory_lock_key(market, timeframe):
    raw = f"{market}|{timeframe}".encode("utf-8")
    # Stable signed 64-bit key for PostgreSQL advisory transaction locks.
    return int.from_bytes(hashlib.sha256(raw).digest()[:8], "big", signed=True)


def daily_signal_limit():
    try:
        return max(0, int(os.getenv("DAILY_SIGNAL_LIMIT", "3")))
    except ValueError:
        logger.warning("Invalid DAILY_SIGNAL_LIMIT; using 3.")
        return 3


# ---------------- UPSTOX HTTP ----------------

def upstox_headers():
    token = os.getenv("UPSTOX_ACCESS_TOKEN", "").strip()
    if not token:
        raise HTTPException(status_code=503, detail="UPSTOX_ACCESS_TOKEN is missing in Render.")
    return {
        "Accept": "application/json",
        "Authorization": "Bearer " + token,
        "User-Agent": "NIFTY-AI-PRO/10.1.0 (market-data client)"
    }


def http_get_bytes(url, headers=None, timeout=35):
    request = Request(url, headers=headers or {
        "Accept": "*/*",
        "User-Agent": "NIFTY-AI-PRO/10.0.0 (instrument-master client)"
    }, method="GET")
    try:
        with urlopen(request, timeout=timeout) as response:
            return response.read()
    except HTTPError as error:
        body = error.read().decode("utf-8", errors="replace")
        logger.error("HTTP %s from upstream: %s", error.code, body[:500])
        raise HTTPException(
            status_code=502,
            detail={"message": "Upstream request failed.", "upstream_status": error.code}
        )
    except (URLError, TimeoutError, OSError) as error:
        raise HTTPException(
            status_code=502,
            detail={"message": "Could not connect to upstream service.",
                    "error_type": type(error).__name__}
        )


def upstox_get(api_url):
    raw = http_get_bytes(api_url, upstox_headers())
    try:
        return json.loads(raw.decode("utf-8"))
    except (json.JSONDecodeError, UnicodeDecodeError):
        raise HTTPException(status_code=502, detail="Invalid JSON response from Upstox.")


# ---------------- UPSTOX INSTRUMENT MASTER ----------------

def get_instrument_master(force=False):
    now = time.time()
    if (not force and _instrument_cache["rows"] is not None
            and now - _instrument_cache["loaded_at"] < INSTRUMENT_CACHE_SECONDS):
        return _instrument_cache["rows"]

    raw = http_get_bytes(INSTRUMENT_MASTER_URL, timeout=60)
    try:
        try:
            decoded = gzip.decompress(raw)
        except OSError:
            decoded = raw
        rows = json.loads(decoded.decode("utf-8"))
        if not isinstance(rows, list):
            raise ValueError("Instrument master is not a JSON list.")
    except Exception as error:
        logger.exception("Could not parse Upstox instrument master.")
        raise HTTPException(
            status_code=502,
            detail={"message": "Could not read Upstox instrument master.",
                    "error_type": type(error).__name__}
        )

    _instrument_cache["rows"] = rows
    _instrument_cache["loaded_at"] = now
    _resolved_cache.clear()
    logger.info("Loaded %s instruments from Upstox master.", len(rows))
    return rows


def find_equity_instrument(symbol):
    symbol = clean_text(symbol).upper()
    cache_key = "EQ:" + symbol
    if cache_key in _resolved_cache:
        return _resolved_cache[cache_key]

    rows = get_instrument_master()
    matches = [
        row for row in rows
        if row.get("segment") == "NSE_EQ"
        and row.get("exchange") == "NSE"
        and row.get("instrument_type") == "EQ"
        and clean_text(row.get("trading_symbol", "")).upper() == symbol
    ]
    if not matches:
        raise HTTPException(
            status_code=404,
            detail=f"Equity instrument {symbol} was not found in Upstox instrument master."
        )
    item = matches[0]
    result = {
        "name": item.get("name") or symbol,
        "symbol": symbol,
        "instrument_key": item["instrument_key"],
        "segment": item.get("segment"),
        "exchange": "NSE",
        "instrument_type": "EQ"
    }
    _resolved_cache[cache_key] = result
    return result


def find_commodity_instrument(name):
    name = normalize_market(name)
    if name not in COMMODITY_UNDERLYINGS:
        raise HTTPException(status_code=400, detail="Unknown commodity. Use Gold, Silver, Crude Oil or Natural Gas.")

    cache_key = "MCX:" + name
    if cache_key in _resolved_cache:
        return _resolved_cache[cache_key]

    accepted = set(COMMODITY_UNDERLYINGS[name])
    rows = get_instrument_master()
    today_ms = int(datetime.now(timezone.utc).timestamp() * 1000)
    matches = []
    for row in rows:
        if row.get("segment") != "MCX_FO" or row.get("exchange") != "MCX":
            continue
        if row.get("instrument_type") != "FUT":
            continue
        if clean_text(row.get("underlying_symbol", "")).upper() not in accepted:
            continue
        try:
            expiry_ms = int(row.get("expiry") or 0)
        except (ValueError, TypeError):
            expiry_ms = 0
        if expiry_ms and expiry_ms >= today_ms:
            matches.append((expiry_ms, row))

    if not matches:
        raise HTTPException(
            status_code=404,
            detail=f"No current MCX futures contract found for {name} in Upstox instrument master."
        )

    matches.sort(key=lambda pair: pair[0])
    row = matches[0][1]
    result = {
        "name": name,
        "symbol": row.get("trading_symbol") or name,
        "instrument_key": row["instrument_key"],
        "segment": row.get("segment"),
        "exchange": "MCX",
        "instrument_type": "FUT",
        "expiry": row.get("expiry"),
        "underlying_symbol": row.get("underlying_symbol")
    }
    _resolved_cache[cache_key] = result
    return result


def resolve_instrument(market):
    market = normalize_market(market)
    if market in INDEX_INSTRUMENTS:
        return {
            "name": market, "symbol": market,
            "instrument_key": INDEX_INSTRUMENTS[market],
            "segment": "NSE_INDEX", "exchange": "NSE",
            "instrument_type": "INDEX", "category": "INDEX"
        }
    if market in COMMODITY_UNDERLYINGS:
        result = find_commodity_instrument(market)
        result["category"] = "COMMODITY"
        return result
    if market in NIFTY50_WATCHLIST or market in TOP10_EQUITIES:
        result = find_equity_instrument(market)
        result["category"] = "EQUITY"
        return result
    raise HTTPException(status_code=400, detail="Unsupported instrument. Check /universe for available markets.")


# ---------------- QUOTES + CANDLES ----------------

def quotes_for_instruments(instruments):
    if not instruments:
        return {}
    if len(instruments) > 500:
        raise HTTPException(status_code=400, detail="Maximum 500 instruments per quote request.")
    keys = [item["instrument_key"] for item in instruments]
    api_url = (
        "https://api.upstox.com/v3/market-quote/quotes?instrument_key="
        + quote(",".join(keys), safe=",")
    )
    result = upstox_get(api_url)
    raw_data = result.get("data") or {}
    output = {}
    for instrument in instruments:
        key = instrument["instrument_key"]
        item = raw_data.get(key.replace("|", ":"))
        if not item:
            item = next((v for v in raw_data.values()
                         if v.get("instrument_token") == key), None)
        if not item and len(instruments) == 1 and len(raw_data) == 1:
            item = next(iter(raw_data.values()))
        if not item:
            continue
        ohlc = item.get("ohlc") or {}
        output[key] = {
            "market": instrument["name"], "symbol": instrument["symbol"],
            "instrument_key": key, "last_price": item.get("last_price"),
            "open": ohlc.get("open"), "high": ohlc.get("high"),
            "low": ohlc.get("low"), "close": ohlc.get("close"),
            "previous_close": item.get("prev_close_price"),
            "volume": item.get("volume"), "net_change": item.get("net_change"),
            "timestamp": item.get("timestamp"), "live_data": True,
            "exchange": instrument.get("exchange"),
            "category": instrument.get("category")
        }
    return output


def quote_for_instrument(instrument):
    key = instrument["instrument_key"]
    data = quotes_for_instruments([instrument])
    if key not in data:
        raise HTTPException(status_code=502, detail=f"Quote not found for {instrument['name']}.")
    return data[key]


def fetch_candles(instrument, timeframe):
    tf = validate_timeframe(timeframe)
    interval = TIMEFRAMES[tf]
    today = datetime.now(IST).date()

    # SMA 200 on 1-hour candles needs a wider history window.
    lookback_days = 120 if interval == "60" else 28
    from_date = today - timedelta(days=lookback_days)

    key = quote(instrument["instrument_key"], safe="")
    historical_url = (
        "https://api.upstox.com/v3/historical-candle/"
        + key + "/minutes/" + interval + "/"
        + today.isoformat() + "/" + from_date.isoformat()
    )
    intraday_url = (
        "https://api.upstox.com/v3/historical-candle/intraday/"
        + key + "/minutes/" + interval
    )

    merged = {}
    for url in (historical_url, intraday_url):
        result = upstox_get(url)
        rows = (result.get("data") or {}).get("candles") or []
        for row in rows:
            if not isinstance(row, list) or len(row) < 6:
                continue
            try:
                values = [float(row[i]) for i in range(1, 6)]
                op, high, low, close_price, volume = values
                if (not all(math.isfinite(v) for v in values)
                        or high < low or high < max(op, close_price)
                        or low > min(op, close_price) or volume < 0):
                    continue
                timestamp = str(row[0])
                if _candle_dt(timestamp) is None:
                    continue
                merged[timestamp] = {
                    "timestamp": timestamp, "open": op, "high": high,
                    "low": low, "close": close_price, "volume": volume
                }
            except (ValueError, TypeError, IndexError):
                continue

    return sorted(
        merged.values(),
        key=lambda candle: _candle_dt(candle["timestamp"])
    )


# ---------------- INDICATORS: NINE GROUPS, NO VWAP ----------------

def sma(values, period):
    return sum(values[-period:]) / period if len(values) >= period else None


def ema_series(values, period):
    if len(values) < period:
        return []
    multiplier = 2 / (period + 1)
    current = sum(values[:period]) / period
    output = [None] * (period - 1) + [current]
    for value in values[period:]:
        current = (value - current) * multiplier + current
        output.append(current)
    return output


def rsi(values, period=14):
    if len(values) <= period:
        return None
    changes = [values[i] - values[i - 1] for i in range(1, len(values))]
    gains = [max(x, 0) for x in changes]
    losses = [abs(min(x, 0)) for x in changes]
    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period
    for i in range(period, len(changes)):
        avg_gain = ((avg_gain * (period - 1)) + gains[i]) / period
        avg_loss = ((avg_loss * (period - 1)) + losses[i]) / period
    if avg_loss == 0:
        return 100.0 if avg_gain > 0 else 50.0
    rs = avg_gain / avg_loss
    return 100 - (100 / (1 + rs))


def macd(values, fast_period=12, slow_period=26, signal_period=9):
    if len(values) < slow_period + signal_period:
        return None
    fast = ema_series(values, fast_period)
    slow = ema_series(values, slow_period)
    line = [fast[i] - slow[i] for i in range(len(values))
            if fast[i] is not None and slow[i] is not None]
    signal = ema_series(line, signal_period)
    if not signal or signal[-1] is None:
        return None
    return {"macd": line[-1], "signal": signal[-1],
            "histogram": line[-1] - signal[-1]}


def bollinger_bands(values, period=20, deviations=2):
    if len(values) < period:
        return None
    recent = values[-period:]
    middle = sum(recent) / period
    variance = sum((x - middle) ** 2 for x in recent) / period
    std = math.sqrt(variance)
    return {"upper": middle + deviations * std,
            "middle": middle, "lower": middle - deviations * std}


def atr_value(candles, period=14):
    if len(candles) <= period:
        return None
    ranges = []
    for i in range(1, len(candles)):
        c, p = candles[i], candles[i - 1]
        ranges.append(max(c["high"] - c["low"],
                          abs(c["high"] - p["close"]),
                          abs(c["low"] - p["close"])))
    return sum(ranges[-period:]) / period


def support_resistance(candles, lookback=20):
    if len(candles) < lookback + 1:
        return None
    recent = candles[-lookback-1:-1]
    return {"support": min(c["low"] for c in recent),
            "resistance": max(c["high"] for c in recent)}


def candlestick_patterns(candles):
    if not candles:
        return []
    current = candles[-1]
    body = abs(current["close"] - current["open"])
    candle_range = current["high"] - current["low"]
    if candle_range <= 0:
        return []
    patterns = []
    if body <= candle_range * 0.10:
        patterns.append("DOJI")
    lower = min(current["open"], current["close"]) - current["low"]
    upper = current["high"] - max(current["open"], current["close"])
    if (lower >= max(body * 2, candle_range * 0.25)
            and upper <= max(body, candle_range * 0.10)
            and current["close"] > current["open"]):
        patterns.append("HAMMER")
    if len(candles) >= 2:
        previous = candles[-2]
        if (previous["close"] < previous["open"]
                and current["close"] > current["open"]
                and current["open"] <= previous["close"]
                and current["close"] >= previous["open"]):
            patterns.append("BULLISH_ENGULFING")
        if (previous["close"] > previous["open"]
                and current["close"] < current["open"]
                and current["open"] >= previous["close"]
                and current["close"] <= previous["open"]):
            patterns.append("BEARISH_ENGULFING")
    return patterns


def breakout_breakdown(candles, lookback=20):
    if len(candles) <= lookback:
        return {"status": "INSUFFICIENT_CANDLES",
                "breakout": False, "breakdown": False}
    previous = candles[-lookback-1:-1]
    high = max(c["high"] for c in previous)
    low = min(c["low"] for c in previous)
    close_price = candles[-1]["close"]
    return {
        "previous_resistance": high, "previous_support": low,
        "breakout": close_price > high, "breakdown": close_price < low,
        "status": "CALCULATED"
    }


def calculate_all_indicators(candles):
    if not candles:
        raise ValueError("No candle data supplied.")
    closes = [c["close"] for c in candles]
    emas = {}
    for period in (9, 21, 50, 200):
        values = ema_series(closes, period)
        emas[str(period)] = values[-1] if values else None
    return {
        "candle_count": len(candles), "current_close": closes[-1],
        "SMA": {str(p): sma(closes, p) for p in (20, 50, 200)},
        "EMA": emas, "RSI_14": rsi(closes, 14), "MACD": macd(closes),
        "BOLLINGER_BANDS": bollinger_bands(closes),
        "ATR_14": atr_value(candles, 14),
        "SUPPORT_RESISTANCE": support_resistance(candles),
        "CANDLESTICK_PATTERNS": candlestick_patterns(candles),
        "BREAKOUT_BREAKDOWN": breakout_breakdown(candles)
    }


def calculate_signal(indicators, candles, current_price):
    sma_values = indicators.get("SMA") or {}
    ema_values = indicators.get("EMA") or {}
    rsi_value = indicators.get("RSI_14")
    macd_value = indicators.get("MACD")
    bands = indicators.get("BOLLINGER_BANDS")
    atr = indicators.get("ATR_14")
    levels = indicators.get("SUPPORT_RESISTANCE")
    breakout = indicators.get("BREAKOUT_BREAKDOWN") or {}
    patterns = indicators.get("CANDLESTICK_PATTERNS") or []

    required = [
        sma_values.get("20"), sma_values.get("50"), sma_values.get("200"),
        ema_values.get("9"), ema_values.get("21"), rsi_value,
        macd_value, bands, atr, levels
    ]
    if any(v is None for v in required) or atr <= 0:
        return {
            "signal": "HOLD", "score": 0, "confidence_percent": 0,
            "indicator_groups_used": 9,
            "reasons": ["Waiting for complete data from the 9 indicator groups"],
            "entry_price": None, "target_1": None, "target_2": None,
            "stop_loss": None, "status": "WAITING_FOR_COMPLETE_INDICATOR_DATA",
            "signal_type": "RULE_BASED_NOT_AI_PREDICTION"
        }

    score, reasons, votes = 0, [], {}
    sma_score = (1 if sma_values["20"] > sma_values["50"] else
                 -1 if sma_values["20"] < sma_values["50"] else 0)
    sma_score += (1 if sma_values["50"] > sma_values["200"] else
                  -1 if sma_values["50"] < sma_values["200"] else 0)
    vote = 1 if sma_score > 0 else -1 if sma_score < 0 else 0
    votes["SMA"] = vote
    score += vote
    if vote:
        reasons.append("SMA trend bullish" if vote > 0 else "SMA trend bearish")

    vote = 1 if ema_values["9"] > ema_values["21"] else (
        -1 if ema_values["9"] < ema_values["21"] else 0)
    votes["EMA"] = vote
    score += vote
    if vote:
        reasons.append("EMA 9/21 bullish bias" if vote > 0 else "EMA 9/21 bearish bias")

    vote = 1 if 55 <= rsi_value < 70 else (
        -1 if 30 < rsi_value <= 45 else 0)
    votes["RSI"] = vote
    score += vote
    if vote:
        reasons.append("RSI bullish momentum" if vote > 0 else "RSI bearish momentum")
    elif rsi_value >= 70 or rsi_value <= 30:
        reasons.append("RSI extreme-zone caution")

    vote = 1 if macd_value["histogram"] > 0 and macd_value["macd"] > macd_value["signal"] else (
        -1 if macd_value["histogram"] < 0 and macd_value["macd"] < macd_value["signal"] else 0)
    votes["MACD"] = vote
    score += vote
    if vote:
        reasons.append("MACD bullish" if vote > 0 else "MACD bearish")

    vote = 1 if current_price > bands["middle"] else (
        -1 if current_price < bands["middle"] else 0)
    if current_price >= bands["upper"] or current_price <= bands["lower"]:
        vote = 0
        reasons.append("Bollinger outer-band caution")
    votes["BOLLINGER_BANDS"] = vote
    score += vote

    votes["ATR"] = "RISK_SIZING_ONLY"
    reasons.append("ATR used for paper-analysis risk levels only")

    support, resistance = levels["support"], levels["resistance"]
    proximity = max(atr * 0.25, 0.01)
    vote = 1 if current_price <= support + proximity else (
        -1 if current_price >= resistance - proximity else 0)
    votes["SUPPORT_RESISTANCE"] = vote
    score += vote
    if vote:
        reasons.append("Price near support" if vote > 0 else "Price near resistance")

    vote = 0
    if "BULLISH_ENGULFING" in patterns or "HAMMER" in patterns:
        vote += 1
    if "BEARISH_ENGULFING" in patterns:
        vote -= 1
    vote = max(-1, min(1, vote))
    votes["CANDLESTICK_PATTERNS"] = vote
    score += vote
    if vote:
        reasons.append("Bullish candle pattern" if vote > 0 else "Bearish candle pattern")

    vote = 1 if breakout.get("breakout") else (
        -1 if breakout.get("breakdown") else 0)
    votes["BREAKOUT_BREAKDOWN"] = vote
    score += vote
    if vote:
        reasons.append("Breakout detected" if vote > 0 else "Breakdown detected")

    signal = "BUY" if score >= 4 else "SELL" if score <= -4 else "HOLD"
    entry = float(current_price)
    target_1 = target_2 = stop_loss = None
    if signal == "BUY":
        stop_loss, target_1, target_2 = entry - atr, entry + 1.5 * atr, entry + 2 * atr
    elif signal == "SELL":
        stop_loss, target_1, target_2 = entry + atr, entry - 1.5 * atr, entry - 2 * atr

    return {
        "signal": signal, "score": score,
        "confidence_percent": min(100, int(abs(score) / 8 * 100)),
        "indicator_groups_used": 9, "group_votes": votes,
        "reasons": reasons,
        "entry_price": entry if signal != "HOLD" else None,
        "target_1": target_1, "target_2": target_2, "stop_loss": stop_loss,
        "atr_14": atr, "status": "PAPER_ANALYSIS_ONLY",
        "signal_type": "RULE_BASED_NOT_AI_PREDICTION",
        "note": "Confidence is a rule-score strength, not a statistical probability."
    }


# ---------------- SIGNAL SAVE / DEDUPLICATION ----------------

def _price_close(a, b):
    if a is None or b is None:
        return a is b
    return abs(float(a) - float(b)) <= max(abs(float(a)) * 0.0005, 0.01)


def save_ai_signal(market, timeframe, analysis, current_price, candle_timestamp=None):
    """
    Atomic signal save:
    - PostgreSQL advisory lock serializes writes for this market/timeframe.
    - Unique index prevents a second row for the same closed candle.
    - Daily cap is enforced inside the same transaction.
    - Old active signal is superseded only after the new signal is accepted.
    """
    direction = analysis.get("signal")
    if direction not in ("BUY", "SELL"):
        return None

    entry, t1, t2, sl = (
        analysis.get(k) for k in ("entry_price", "target_1", "target_2", "stop_loss")
    )
    if any(v is None for v in (entry, t1, t2, sl)):
        return None

    market = normalize_market(market)
    timeframe = validate_timeframe(timeframe)
    candle_dt = _candle_dt(candle_timestamp) if candle_timestamp else None
    if candle_timestamp and candle_dt is None:
        logger.warning("Invalid candle timestamp; signal not saved.")
        return None

    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT pg_advisory_xact_lock(%s)", (_advisory_lock_key(market, timeframe),))

            if candle_dt:
                cur.execute("""
                    SELECT id FROM ai_signal_history
                    WHERE market=%s AND timeframe=%s AND candle_timestamp=%s
                    LIMIT 1
                """, (market, timeframe, candle_dt))
                existing = cur.fetchone()
                if existing:
                    return existing[0]

            cap = daily_signal_limit()
            if cap == 0:
                logger.info("Daily signal limit is zero; signal skipped.")
                return None

            cur.execute("""
                SELECT COUNT(*) FROM ai_signal_history
                WHERE market=%s AND timeframe=%s
                  AND created_at >= date_trunc('day', NOW() AT TIME ZONE 'Asia/Kolkata')
                                      AT TIME ZONE 'Asia/Kolkata'
                  AND signal_type IN ('BUY','SELL')
            """, (market, timeframe))
            count = cur.fetchone()[0]
            if count >= cap:
                logger.info("Daily signal cap reached for %s %s (%s/%s).",
                            market, timeframe, count, cap)
                return None

            cur.execute("""
                SELECT id, signal_type, entry_price, target_1, target_2, stop_loss
                FROM ai_signal_history
                WHERE market=%s AND timeframe=%s
                  AND status IN ('ACTIVE','TARGET_1_HIT')
                ORDER BY created_at DESC LIMIT 1 FOR UPDATE
            """, (market, timeframe))
            old = cur.fetchone()

            if old:
                same = (
                    old[1] == direction
                    and all(_price_close(x, y) for x, y in
                            zip(old[2:], (entry, t1, t2, sl)))
                )
                if same:
                    return old[0]

            cur.execute("""
                INSERT INTO ai_signal_history
                    (market,timeframe,signal_type,entry_price,target_1,target_2,
                     stop_loss,current_price,source,status,candle_timestamp)
                VALUES (%s,%s,%s,%s,%s,%s,%s,%s,'AI','ACTIVE',%s)
                ON CONFLICT (market,timeframe,candle_timestamp)
                    WHERE candle_timestamp IS NOT NULL
                DO NOTHING
                RETURNING id
            """, (market, timeframe, direction, entry, t1, t2, sl,
                  current_price, candle_dt))
            inserted = cur.fetchone()

            if not inserted:
                if candle_dt:
                    cur.execute("""
                        SELECT id FROM ai_signal_history
                        WHERE market=%s AND timeframe=%s AND candle_timestamp=%s
                        LIMIT 1
                    """, (market, timeframe, candle_dt))
                    existing = cur.fetchone()
                    return existing[0] if existing else None
                return None

            new_id = inserted[0]
            if old:
                cur.execute("""
                    UPDATE ai_signal_history
                    SET status='SUPERSEDED', outcome='SUPERSEDED',
                        closed_at=NOW(), last_checked_at=NOW()
                    WHERE id=%s AND status IN ('ACTIVE','TARGET_1_HIT')
                """, (old[0],))
            return new_id


# ---------------- OUTCOME EVALUATION ----------------

def update_signal_outcomes(market, timeframe, candles, current_price=None):
    now = datetime.now(timezone.utc)
    market = normalize_market(market)
    timeframe = validate_timeframe(timeframe)

    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("""
                SELECT id,signal_type,target_1,target_2,stop_loss,
                       created_at,target_1_hit_at
                FROM ai_signal_history
                WHERE market=%s AND timeframe=%s
                  AND status IN ('ACTIVE','TARGET_1_HIT')
                ORDER BY created_at FOR UPDATE
            """, (market, timeframe))

            for row in cur.fetchall():
                sid, direction, t1, t2, sl, created, t1_at = row
                created = (created.astimezone(timezone.utc) if created.tzinfo
                           else created.replace(tzinfo=timezone.utc))
                status = "TARGET_1_HIT" if t1_at else "ACTIVE"
                outcome = None
                t1_new = None
                t2_new = None
                sl_new = None
                closed = None

                for candle in candles:
                    candle_time = _candle_dt(candle.get("timestamp"))
                    if candle_time is None or candle_time <= created:
                        continue

                    high = float(candle["high"])
                    low = float(candle["low"])
                    if direction == "BUY":
                        hit_t1 = high >= float(t1)
                        hit_t2 = high >= float(t2)
                        hit_sl = low <= float(sl)
                    else:
                        hit_t1 = low <= float(t1)
                        hit_t2 = low <= float(t2)
                        hit_sl = high >= float(sl)

                    # OHLC alone cannot tell which level was hit first in the
                    # same candle, so classify that candle as ambiguous.
                    if hit_sl and (hit_t1 or hit_t2):
                        status, outcome, closed = "AMBIGUOUS", "AMBIGUOUS", candle_time
                        break

                    if hit_t2:
                        t1_new = t1_new or candle_time
                        t2_new = candle_time
                        status, outcome, closed = "TARGET_2_HIT", "WIN", candle_time
                        break

                    if hit_t1 and not (t1_at or t1_new):
                        t1_new = candle_time
                        status = "TARGET_1_HIT"

                    if hit_sl:
                        sl_new = candle_time
                        if t1_at or t1_new:
                            status, outcome = "STOP_AFTER_TARGET_1", "WIN_T1"
                        else:
                            status, outcome = "STOP_LOSS_HIT", "LOSS"
                        closed = candle_time
                        break

                cur.execute("""
                    UPDATE ai_signal_history
                    SET status=%s,
                        outcome=COALESCE(%s,outcome),
                        target_1_hit_at=COALESCE(target_1_hit_at,%s),
                        target_2_hit_at=COALESCE(target_2_hit_at,%s),
                        stop_loss_hit_at=COALESCE(stop_loss_hit_at,%s),
                        current_price=COALESCE(%s,current_price),
                        last_checked_at=%s,
                        closed_at=COALESCE(closed_at,%s),
                        outcome_recorded_at=CASE
                            WHEN COALESCE(%s,outcome) IN ('WIN','WIN_T1','LOSS')
                            THEN COALESCE(outcome_recorded_at,%s)
                            ELSE outcome_recorded_at
                        END
                    WHERE id=%s
                """, (status, outcome, t1_new, t2_new, sl_new,
                      current_price, now, closed, outcome, closed or now, sid))


# ---------------- MARKET BUNDLE ----------------

def get_market_bundle(market, timeframe):
    instrument = resolve_instrument(market)
    tf = validate_timeframe(timeframe)
    candles = fetch_candles(instrument, tf)
    interval_minutes = int(TIMEFRAMES[tf])
    now_utc = datetime.now(timezone.utc)

    # Do not analyse a candle until its full interval has elapsed.
    completed = []
    for candle in candles:
        candle_start = _candle_dt(candle.get("timestamp"))
        if candle_start and candle_start + timedelta(minutes=interval_minutes) <= now_utc:
            completed.append(candle)
    candles = completed

    if len(candles) < 200:
        return instrument, candles, None, None, {
            "signal": "HOLD", "score": 0, "confidence_percent": 0,
            "indicator_groups_used": 9,
            "reasons": ["At least 200 completed candles are required for SMA 200 analysis."],
            "entry_price": None, "target_1": None, "target_2": None,
            "stop_loss": None, "status": "WAITING_FOR_CANDLE_DATA",
            "signal_type": "RULE_BASED_NOT_AI_PREDICTION"
        }

    indicators = calculate_all_indicators(candles)
    quote_data = quote_for_instrument(instrument)
    # The signal's reference price is the last completed candle close. The
    # live quote is returned separately and used to update open paper records.
    analysis_price = candles[-1]["close"]
    analysis = calculate_signal(indicators, candles, analysis_price)
    return instrument, candles, indicators, quote_data, analysis


# ---------------- RETENTION + USER TIMEFRAME SETTINGS ----------------

class TimeframePreferenceRequest(BaseModel):
    client_id: str = Field(..., min_length=8, max_length=128)
    timeframe: str


def validate_client_id(client_id: str):
    value = clean_text(client_id)
    if not 8 <= len(value) <= 128 or not all(
        ch.isalnum() or ch in "-_" for ch in value
    ):
        raise HTTPException(
            status_code=400,
            detail="client_id must be 8-128 characters using letters, numbers, - or _."
        )
    return value


def get_saved_timeframe(client_id: str):
    client_id = validate_client_id(client_id)
    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT selected_timeframe FROM ai_user_settings WHERE client_id=%s",
                (client_id,)
            )
            row = cur.fetchone()
    return row[0] if row else None


def cleanup_expired_history():
    """Keep signal details for 24h; retain resolved WIN/LOSS outcomes for 48h
    from the time the outcome was declared. All steps run in one DB transaction.
    """
    with get_db_connection() as conn:
        with conn.cursor() as cur:
            # Backfill timestamp for resolved rows created by the previous version.
            cur.execute("""
                UPDATE ai_signal_history
                SET outcome_recorded_at = COALESCE(closed_at, created_at, NOW())
                WHERE outcome IN ('WIN','WIN_T1','LOSS')
                  AND outcome_recorded_at IS NULL
            """)

            # Archive resolved results before removing their detailed signal rows.
            cur.execute("""
                INSERT INTO ai_signal_outcome_archive (
                    original_signal_id, market, timeframe, signal_type, outcome,
                    created_at, outcome_recorded_at, target_1_hit_at,
                    target_2_hit_at, stop_loss_hit_at, closed_at
                )
                SELECT id, market, timeframe, signal_type, outcome,
                       created_at, outcome_recorded_at, target_1_hit_at,
                       target_2_hit_at, stop_loss_hit_at, closed_at
                FROM ai_signal_history
                WHERE created_at < NOW() - INTERVAL '24 hours'
                  AND outcome IN ('WIN','WIN_T1','LOSS')
                  AND outcome_recorded_at IS NOT NULL
                ON CONFLICT (original_signal_id) DO NOTHING
            """)

            # All signal detail categories expire after 24h.
            cur.execute("""
                DELETE FROM ai_signal_history
                WHERE created_at < NOW() - INTERVAL '24 hours'
            """)

            # Accuracy archive expires 48h after the result was declared.
            cur.execute("""
                DELETE FROM ai_signal_outcome_archive
                WHERE outcome_recorded_at < NOW() - INTERVAL '48 hours'
            """)
        conn.commit()


@app.get("/user-settings/timeframe/{client_id}")
def read_timeframe_preference(client_id: str):
    selected = get_saved_timeframe(client_id)
    return {
        "status": "success",
        "client_id": client_id,
        "selected_timeframe": selected,
        "available_timeframes": list(TIMEFRAMES.keys()),
        "note": "This is an installation-level preference, not an authenticated user account."
    }


@app.put("/user-settings/timeframe")
def write_timeframe_preference(request: TimeframePreferenceRequest):
    client_id = validate_client_id(request.client_id)
    timeframe = validate_timeframe(request.timeframe)
    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("""
                INSERT INTO ai_user_settings (client_id, selected_timeframe, updated_at)
                VALUES (%s, %s, NOW())
                ON CONFLICT (client_id) DO UPDATE SET
                    selected_timeframe=EXCLUDED.selected_timeframe,
                    updated_at=NOW()
            """, (client_id, timeframe))
        conn.commit()
    return {
        "status": "success",
        "client_id": client_id,
        "selected_timeframe": timeframe,
        "note": "Saved for this app installation."
    }


# ---------------- SUBSCRIPTIONS ----------------

SUBSCRIPTION_PLANS = {
    "MONTHLY": {"name": "Monthly", "duration_months": 1, "price_inr": 399},
    "QUARTERLY": {"name": "Quarterly", "duration_months": 3, "price_inr": 999},
    "YEARLY": {"name": "Yearly", "duration_months": 12, "price_inr": 3999},
}
FREE_TRIAL_DAYS = 20


def _verified_user(authorization: Optional[str]):
    from firebase_admin import auth
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Sign in required.")
    _firebase_admin_app()
    try:
        decoded = auth.verify_id_token(
            authorization.split(" ", 1)[1].strip(), check_revoked=True
        )
    except Exception:
        raise HTTPException(status_code=401, detail="Session expired. Please sign in again.")
    if decoded.get("email_verified") is not True:
        raise HTTPException(status_code=403, detail="Please verify your email first.")
    uid = str(decoded.get("uid") or "").strip()
    if not uid:
        raise HTTPException(status_code=401, detail="Invalid account.")
    return uid


@app.get("/subscription/plans")
def subscription_plans():
    return {
        "status": "success",
        "currency": "INR",
        "free_trial_days": FREE_TRIAL_DAYS,
        "plans": [
            {"code": code, **plan} for code, plan in SUBSCRIPTION_PLANS.items()
        ],
        "payment_status": (
            "CONFIGURED" if os.getenv("RAZORPAY_KEY_ID", "").strip()
            and os.getenv("RAZORPAY_KEY_SECRET", "").strip()
            else "NOT_CONFIGURED"
        ),
        "payment_provider": "DIRECT_UPI_MANUAL_REVIEW",
        "note": "UPI checkout is available after Razorpay API credentials are configured. Paid access requires server-side captured-payment verification."
    }


class SubscriptionOrderRequest(BaseModel):
    plan_code: str


class SubscriptionPaymentVerifyRequest(BaseModel):
    order_id: str
    payment_id: str


def _razorpay_credentials():
    key_id = os.getenv("RAZORPAY_KEY_ID", "").strip()
    key_secret = os.getenv("RAZORPAY_KEY_SECRET", "").strip()
    if not key_id or not key_secret:
        raise HTTPException(
            status_code=503,
            detail="UPI payment is not configured yet. Please try again later."
        )
    return key_id, key_secret


def _razorpay_request(path, method="GET", payload=None):
    key_id, key_secret = _razorpay_credentials()
    raw = json.dumps(payload).encode("utf-8") if payload is not None else None
    token = __import__("base64").b64encode(
        f"{key_id}:{key_secret}".encode("utf-8")
    ).decode("ascii")
    request = Request(
        "https://api.razorpay.com/v1" + path,
        data=raw,
        headers={
            "Authorization": "Basic " + token,
            "Content-Type": "application/json",
            "Accept": "application/json"
        },
        method=method
    )
    try:
        with urlopen(request, timeout=25) as response:
            return json.loads(response.read().decode("utf-8"))
    except HTTPError as error:
        detail = error.read().decode("utf-8", errors="replace")
        logger.error("Razorpay API returned HTTP %s: %s", error.code, detail[:500])
        raise HTTPException(status_code=502, detail="Payment provider could not process the request.")
    except (URLError, TimeoutError, OSError, json.JSONDecodeError):
        logger.exception("Razorpay API request failed.")
        raise HTTPException(status_code=502, detail="Could not connect to payment provider.")


@app.post("/subscription/legacy-payment/order")
def create_subscription_payment_order(
    request: SubscriptionOrderRequest,
    authorization: Optional[str] = Header(default=None)
):
    uid = _verified_user(authorization)
    plan_code = clean_text(request.plan_code).upper()
    plan = SUBSCRIPTION_PLANS.get(plan_code)
    if not plan:
        raise HTTPException(status_code=400, detail="Select a valid subscription plan.")

    amount_paise = int(plan["price_inr"]) * 100
    import uuid
    receipt = "nifty-" + uuid.uuid4().hex[:24]
    order = _razorpay_request("/orders", "POST", {
        "amount": amount_paise,
        "currency": "INR",
        "receipt": receipt,
        "notes": {"uid": uid, "plan_code": plan_code, "product": "NIFTY AI PRO"}
    })
    order_id = str(order.get("id") or "")
    if not order_id or order.get("amount") != amount_paise or order.get("currency") != "INR":
        raise HTTPException(status_code=502, detail="Payment provider returned an invalid order.")

    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    INSERT INTO ai_payment_orders
                        (order_id, uid, plan_code, amount_paise, status)
                    VALUES (%s, %s, %s, %s, 'CREATED')
                """, (order_id, uid, plan_code, amount_paise))
            conn.commit()
    except Exception:
        logger.exception("Could not save subscription payment order.")
        raise HTTPException(status_code=503, detail="Could not save payment order. Please retry.")

    key_id, _ = _razorpay_credentials()
    return {
        "status": "success",
        "key_id": key_id,
        "order_id": order_id,
        "amount": amount_paise,
        "currency": "INR",
        "plan_code": plan_code,
        "plan_name": plan["name"],
        "description": "NIFTY AI PRO " + plan["name"] + " subscription"
    }


@app.post("/subscription/legacy-payment/verify")
def verify_subscription_payment(
    request: SubscriptionPaymentVerifyRequest,
    authorization: Optional[str] = Header(default=None)
):
    uid = _verified_user(authorization)
    order_id = clean_text(request.order_id)
    payment_id = clean_text(request.payment_id)
    if not order_id or not payment_id:
        raise HTTPException(status_code=400, detail="Payment reference is incomplete.")

    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    SELECT plan_code, amount_paise, status, payment_id
                    FROM ai_payment_orders
                    WHERE order_id=%s AND uid=%s
                    FOR UPDATE
                """, (order_id, uid))
                order_row = cur.fetchone()
                if not order_row:
                    raise HTTPException(status_code=404, detail="Payment order not found.")
                plan_code, expected_amount, local_status, saved_payment_id = order_row
                if local_status == "PAID" and saved_payment_id == payment_id:
                    cur.execute("""
                        SELECT paid_until FROM ai_subscriptions WHERE uid=%s
                    """, (uid,))
                    paid = cur.fetchone()
                    return {
                        "status": "success", "entitlement": "ACTIVE",
                        "paid_until": paid[0].isoformat() if paid and paid[0] else None,
                        "plan_code": plan_code
                    }

        payment = _razorpay_request("/payments/" + quote(payment_id, safe=""))
        if (
            payment.get("id") != payment_id
            or payment.get("order_id") != order_id
            or payment.get("amount") != expected_amount
            or payment.get("currency") != "INR"
            or payment.get("status") != "captured"
        ):
            raise HTTPException(
                status_code=402,
                detail="Payment is not captured yet. Subscription has not been activated."
            )

        months = int(SUBSCRIPTION_PLANS[plan_code]["duration_months"])
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    UPDATE ai_payment_orders
                    SET status='PAID', payment_id=%s, paid_at=NOW()
                    WHERE order_id=%s AND uid=%s AND status='CREATED'
                """, (payment_id, order_id, uid))
                if cur.rowcount != 1:
                    cur.execute("""
                        SELECT status, payment_id FROM ai_payment_orders
                        WHERE order_id=%s AND uid=%s
                    """, (order_id, uid))
                    existing = cur.fetchone()
                    if not existing or existing[0] != "PAID" or existing[1] != payment_id:
                        raise HTTPException(status_code=409, detail="Payment order has already been processed.")
                cur.execute("""
                    UPDATE ai_subscriptions
                    SET plan_code=%s,
                        paid_until=(CASE
                            WHEN status='ACTIVE' AND paid_until > NOW() THEN paid_until
                            ELSE NOW()
                        END) + (%s * INTERVAL '1 month'),
                        status='ACTIVE',
                        payment_reference=%s,
                        updated_at=NOW()
                    WHERE uid=%s
                    RETURNING paid_until
                """, (plan_code, months, payment_id, uid))
                activated = cur.fetchone()
            conn.commit()
        if not activated:
            raise HTTPException(status_code=503, detail="Could not activate subscription.")
        return {
            "status": "success", "entitlement": "ACTIVE",
            "plan_code": plan_code, "paid_until": activated[0].isoformat()
        }
    except HTTPException:
        raise
    except Exception:
        logger.exception("Subscription payment verification failed.")
        raise HTTPException(status_code=503, detail="Could not verify payment. Please contact support.")



class ManualPaymentSubmitRequest(BaseModel):
    order_id: str
    utr: str = Field(min_length=8, max_length=40)


def _manual_upi_id():
    upi_id = clean_text(os.getenv("NIFTY_UPI_ID", ""))
    if not upi_id or "@" not in upi_id:
        raise HTTPException(status_code=503, detail="UPI payment is not configured yet.")
    return upi_id


@app.post("/subscription/payment/order")
def create_manual_upi_order(request: SubscriptionOrderRequest, authorization: Optional[str] = Header(default=None)):
    uid = _verified_user(authorization)
    plan_code = clean_text(request.plan_code).upper()
    plan = SUBSCRIPTION_PLANS.get(plan_code)
    if not plan:
        raise HTTPException(status_code=400, detail="Select a valid subscription plan.")
    upi_id = _manual_upi_id()
    import uuid
    order_id = "NIFTY" + uuid.uuid4().hex[:20].upper()
    amount_paise = int(plan["price_inr"]) * 100
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""INSERT INTO ai_payment_orders
                    (order_id, uid, plan_code, amount_paise, status)
                    VALUES (%s, %s, %s, %s, 'CREATED')""",
                    (order_id, uid, plan_code, amount_paise))
            conn.commit()
    except Exception:
        logger.exception("Could not create manual UPI order.")
        raise HTTPException(status_code=503, detail="Could not create payment request.")
    return {
        "status": "success", "order_id": order_id, "amount": plan["price_inr"],
        "amount_paise": amount_paise, "currency": "INR", "plan_code": plan_code,
        "plan_name": plan["name"], "upi_id": upi_id,
        "payee_name": os.getenv("NIFTY_UPI_PAYEE_NAME", "NIFTY AI PRO")
    }


@app.post("/subscription/payment/submit")
def submit_manual_upi_utr(request: ManualPaymentSubmitRequest, authorization: Optional[str] = Header(default=None)):
    uid = _verified_user(authorization)
    order_id = clean_text(request.order_id).upper()
    utr = clean_text(request.utr).upper().replace(" ", "")
    if not utr.isalnum() or len(utr) < 8:
        raise HTTPException(status_code=400, detail="Enter a valid UPI UTR / transaction reference.")
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT status FROM ai_payment_orders WHERE order_id=%s AND uid=%s FOR UPDATE", (order_id, uid))
                row = cur.fetchone()
                if not row:
                    raise HTTPException(status_code=404, detail="Payment request not found.")
                if row[0] != "CREATED":
                    raise HTTPException(status_code=409, detail="This payment request was already submitted or processed.")
                cur.execute("""UPDATE ai_payment_orders SET status='PENDING', payment_id=%s
                    WHERE order_id=%s AND uid=%s AND status='CREATED'""", (utr, order_id, uid))
            conn.commit()
        return {"status": "success", "payment_status": "PENDING",
                "message": "UTR submitted. Subscription activates only after admin verifies bank credit."}
    except HTTPException:
        raise
    except Exception:
        logger.exception("Manual UPI UTR submission failed.")
        raise HTTPException(status_code=503, detail="Could not submit UTR. Please retry.")


def _require_payment_admin(token: Optional[str]):
    expected = os.getenv("PAYMENT_ADMIN_TOKEN", "").strip()
    if not expected:
        raise HTTPException(status_code=503, detail="PAYMENT_ADMIN_TOKEN is not configured.")
    if not token or not __import__("hmac").compare_digest(token, expected):
        raise HTTPException(status_code=401, detail="Payment admin authorization required.")


@app.get("/admin/payments/pending")
def list_pending_manual_payments(x_payment_admin_token: Optional[str] = Header(default=None)):
    _require_payment_admin(x_payment_admin_token)
    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("""SELECT order_id, uid, plan_code, amount_paise, payment_id, created_at
                FROM ai_payment_orders WHERE status='PENDING' ORDER BY created_at ASC""")
            rows = cur.fetchall()
    return {"status": "success", "payments": [
        {"order_id": r[0], "uid": r[1], "plan_code": r[2],
         "amount_inr": r[3] / 100, "utr": r[4],
         "submitted_at": r[5].isoformat() if r[5] else None} for r in rows
    ]}


class ManualPaymentReviewRequest(BaseModel):
    order_id: str
    decision: str


@app.post("/admin/payments/review")
def review_manual_payment(request: ManualPaymentReviewRequest, x_payment_admin_token: Optional[str] = Header(default=None)):
    _require_payment_admin(x_payment_admin_token)
    order_id = clean_text(request.order_id).upper()
    decision = clean_text(request.decision).upper()
    if decision not in ("APPROVE", "REJECT"):
        raise HTTPException(status_code=400, detail="Decision must be APPROVE or REJECT.")
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""SELECT uid, plan_code, payment_id, status
                    FROM ai_payment_orders WHERE order_id=%s FOR UPDATE""", (order_id,))
                row = cur.fetchone()
                if not row:
                    raise HTTPException(status_code=404, detail="Payment request not found.")
                uid, plan_code, utr, current_status = row
                if current_status != "PENDING":
                    raise HTTPException(status_code=409, detail="Payment is not awaiting review.")
                if decision == "REJECT":
                    cur.execute("UPDATE ai_payment_orders SET status='REJECTED' WHERE order_id=%s", (order_id,))
                    conn.commit()
                    return {"status": "success", "payment_status": "REJECTED"}
                months = int(SUBSCRIPTION_PLANS[plan_code]["duration_months"])
                cur.execute("UPDATE ai_payment_orders SET status='PAID', paid_at=NOW() WHERE order_id=%s AND status='PENDING'", (order_id,))
                if cur.rowcount != 1:
                    raise HTTPException(status_code=409, detail="Payment review already completed.")
                cur.execute("""UPDATE ai_subscriptions SET plan_code=%s,
                    paid_until=(CASE WHEN status='ACTIVE' AND paid_until > NOW() THEN paid_until ELSE NOW() END)
                    + (%s * INTERVAL '1 month'), status='ACTIVE', payment_reference=%s, updated_at=NOW()
                    WHERE uid=%s RETURNING paid_until""", (plan_code, months, utr, uid))
                activated = cur.fetchone()
                if not activated:
                    raise HTTPException(status_code=409, detail="User subscription is not initialized.")
            conn.commit()
        return {"status": "success", "payment_status": "PAID", "entitlement": "ACTIVE",
                "plan_code": plan_code, "paid_until": activated[0].isoformat()}
    except HTTPException:
        raise
    except Exception:
        logger.exception("Manual UPI payment approval failed.")
        raise HTTPException(status_code=503, detail="Could not approve payment.")


@app.post("/subscription/trial/start")
def start_free_trial(authorization: Optional[str] = Header(default=None)):
    uid = _verified_user(authorization)
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    INSERT INTO ai_subscriptions
                        (uid, trial_started_at, trial_ends_at, status, updated_at)
                    VALUES (%s, NOW(), NOW() + (%s * INTERVAL '1 day'), 'TRIAL', NOW())
                    ON CONFLICT (uid) DO NOTHING
                """, (uid, FREE_TRIAL_DAYS))
                cur.execute("""
                    SELECT trial_started_at, trial_ends_at, paid_until, status
                    FROM ai_subscriptions WHERE uid=%s
                """, (uid,))
                row = cur.fetchone()
            conn.commit()
        if not row:
            raise HTTPException(status_code=503, detail="Could not start free trial.")
        trial_started, trial_ends, paid_until, stored_status = row
        now = datetime.now(timezone.utc)
        if stored_status == "ACTIVE" and paid_until and paid_until > now:
            return {"status": "success", "entitlement": "ACTIVE", "message": "Paid subscription is active."}
        if stored_status == "TRIAL" and trial_ends and trial_ends > now:
            return {
                "status": "success", "entitlement": "TRIAL",
                "trial_started_at": trial_started.isoformat(),
                "trial_ends_at": trial_ends.isoformat()
            }
        raise HTTPException(
            status_code=403,
            detail="Your free trial has already been used or expired. Please subscribe."
        )
    except HTTPException:
        raise
    except Exception:
        logger.exception("Could not start free trial for uid %s.", uid)
        raise HTTPException(status_code=503, detail="Free trial service unavailable. Please retry.")


@app.get("/subscription/status")
def subscription_status(authorization: Optional[str] = Header(default=None)):
    uid = _verified_user(authorization)
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    SELECT trial_started_at, trial_ends_at, plan_code,
                           paid_until, status
                    FROM ai_subscriptions WHERE uid=%s
                """, (uid,))
                row = cur.fetchone()
            conn.commit()
        if not row:
            return {
                "status": "success", "entitlement": "NOT_STARTED",
                "trial_started_at": None, "trial_ends_at": None,
                "plan_code": None, "paid_until": None,
                "plans": [{ "code": code, **plan } for code, plan in SUBSCRIPTION_PLANS.items()]
            }
        trial_started, trial_ends, plan_code, paid_until, stored_status = row
        now = datetime.now(timezone.utc)
        paid_active = bool(paid_until and paid_until > now and stored_status == "ACTIVE")
        trial_active = bool(trial_ends and trial_ends > now and stored_status == "TRIAL")
        status = "ACTIVE" if paid_active else ("TRIAL" if trial_active else "EXPIRED")
        return {
            "status": "success",
            "entitlement": status,
            "trial_started_at": trial_started.isoformat() if trial_started else None,
            "trial_ends_at": trial_ends.isoformat() if trial_ends else None,
            "plan_code": plan_code,
            "paid_until": paid_until.isoformat() if paid_until else None,
            "plans": [
                {"code": code, **plan} for code, plan in SUBSCRIPTION_PLANS.items()
            ],
            "payment_activation": "PENDING_ADMIN_VERIFICATION"
        }
    except HTTPException:
        raise
    except Exception:
        logger.exception("Could not retrieve subscription status for uid %s.", uid)
        raise HTTPException(status_code=503, detail="Subscription service unavailable.")


# ---------------- SUBSCRIPTION ACCESS ENFORCEMENT ----------------

SUBSCRIPTION_PROTECTED_PATHS = (
    "/universe", "/signals", "/market-data/", "/candles/",
    "/market-analysis/", "/equity/", "/commodity/",
    "/signal-history", "/signal-accuracy", "/indicators"
)


def _requires_paid_entitlement(path: str) -> bool:
    return any(
        path == prefix or path.startswith(prefix)
        for prefix in SUBSCRIPTION_PROTECTED_PATHS
    )


@app.middleware("http")
async def enforce_subscription_entitlement(request, call_next):
    """Require a verified account with an active trial or paid plan for market APIs."""
    if not _requires_paid_entitlement(request.url.path):
        return await call_next(request)

    try:
        uid = _verified_user(request.headers.get("authorization"))
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    SELECT trial_ends_at, paid_until, status
                    FROM ai_subscriptions
                    WHERE uid=%s
                """, (uid,))
                row = cur.fetchone()

        if not row:
            return JSONResponse(
                status_code=403,
                content={
                    "detail": "Subscription has not been initialized. Open the app again.",
                    "code": "SUBSCRIPTION_REQUIRED"
                }
            )

        trial_ends_at, paid_until, stored_status = row
        now = datetime.now(timezone.utc)
        trial_active = (
            stored_status == "TRIAL"
            and trial_ends_at is not None
            and trial_ends_at > now
        )
        paid_active = (
            stored_status == "ACTIVE"
            and paid_until is not None
            and paid_until > now
        )
        if not (trial_active or paid_active):
            return JSONResponse(
                status_code=403,
                content={
                    "detail": "Your free trial or subscription has expired. Choose a plan to continue.",
                    "code": "SUBSCRIPTION_EXPIRED",
                    "entitlement": "EXPIRED"
                }
            )
    except HTTPException as error:
        return JSONResponse(
            status_code=error.status_code,
            content={"detail": error.detail}
        )
    except Exception:
        logger.exception("Subscription entitlement check failed.")
        return JSONResponse(
            status_code=503,
            content={"detail": "Subscription access could not be verified. Please retry."}
        )

    return await call_next(request)


# ---------------- BASIC ENDPOINTS ----------------

@app.get("/")
def home():
    return {"app": "NIFTY AI PRO", "version": "10.1.0",
            "status": "running", "mode": "PAPER_ANALYSIS_ONLY"}


@app.get("/health")
def health():
    return {"status": "healthy", "version": "10.1.0",
            "timestamp": datetime.now(timezone.utc).isoformat()}


@app.get("/db-health")
def db_health():
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT 1")
                result = cur.fetchone()
        return {"database": "connected", "status": "healthy", "test": result[0]}
    except Exception as error:
        logger.exception("Database health check failed.")
        raise HTTPException(status_code=503, detail={
            "database": "not_connected", "error_type": type(error).__name__})


@app.get("/universe")
def universe():
    return {
        "status": "success",
        "categories": {
            "INDEX": list(INDEX_INSTRUMENTS.keys()),
            "EQUITY_TOP_10_CONFIGURED": TOP10_EQUITIES,
            "EQUITY_DAY_GAINERS_UNIVERSE": NIFTY50_WATCHLIST,
            "COMMODITY": list(COMMODITY_UNDERLYINGS.keys())
        },
        "timeframes": list(TIMEFRAMES.keys()),
        "notes": {
            "top_10": "Configured starter list; not a live market-cap ranking.",
            "day_gainers": "Calculated only among the configured NIFTY 50 watchlist.",
            "commodity": "Uses the nearest available non-expired MCX futures contract."
        }
    }


@app.get("/signals")
def signals():
    return {
        "markets": list(INDEX_INSTRUMENTS.keys()),
        "timeframes": list(TIMEFRAMES.keys()),
        "mode": "PAPER_ANALYSIS",
        "live_data": True,
        "engine": "MULTI_INDICATOR_RULE_BASED",
        "indicator_groups_used": 9,
        "indicators": [
            "SMA", "EMA", "RSI", "MACD", "BOLLINGER_BANDS", "ATR",
            "SUPPORT_RESISTANCE", "CANDLESTICK_PATTERNS", "BREAKOUT_BREAKDOWN"
        ],
        "daily_signal_limit_per_market_timeframe": daily_signal_limit(),
        "message": "See /universe for Index, Equity and Commodity instruments.",
        "timeframe_preference_get": "/user-settings/timeframe/{client_id}",
        "timeframe_preference_put": "/user-settings/timeframe"
    }


@app.get("/market-data/{market}")
def market_data(market: str):
    instrument = resolve_instrument(market)
    return {"app": "NIFTY AI PRO", "version": "10.1.0",
            "status": "success", "data": quote_for_instrument(instrument)}


@app.get("/candles/{market}/{timeframe}")
def market_candles(market: str, timeframe: str):
    instrument = resolve_instrument(market)
    tf = validate_timeframe(timeframe)
    candles = fetch_candles(instrument, tf)
    return {
        "app": "NIFTY AI PRO", "version": "10.1.0",
        "status": "success", "market": instrument["name"],
        "symbol": instrument["symbol"], "timeframe": tf,
        "data_source": "UPSTOX_HISTORICAL_V3",
        "candle_count": len(candles), "candles": candles,
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


def _market_analysis_response(market, timeframe):
    instrument, candles, indicators, quote_data, analysis = get_market_bundle(market, timeframe)
    if len(candles) < 200:
        raise HTTPException(status_code=422, detail={
            "message": "Not enough completed candles for SMA 200 analysis.",
            "available_candles": len(candles), "minimum_required": 200
        })

    live_price = quote_data.get("last_price") if quote_data else None
    saved_id = None
    save_status = "NO_NEW_SIGNAL"
    if analysis.get("signal") in ("BUY", "SELL"):
        try:
            saved_id = save_ai_signal(
                instrument["name"], timeframe, analysis,
                analysis.get("entry_price"), candles[-1].get("timestamp")
            )
            save_status = "SIGNAL_RECORDED" if saved_id else "DUPLICATE_OR_DAILY_LIMIT"
        except Exception:
            logger.exception("Could not save paper-analysis signal history.")
            save_status = "SAVE_ERROR"

    try:
        update_signal_outcomes(instrument["name"], timeframe, candles, live_price)
    except Exception:
        logger.exception("Could not update signal outcomes.")

    return {
        "app": "NIFTY AI PRO", "version": "10.1.0", "status": "success",
        "market": instrument["name"], "symbol": instrument["symbol"],
        "category": instrument.get("category"), "timeframe": timeframe,
        "mode": "PAPER_ANALYSIS", "data_source": "UPSTOX_HISTORICAL_V3",
        "live_data": True, "candle_count": len(candles),
        "latest_candle": candles[-1], "quote": quote_data,
        "indicators": indicators, "analysis": analysis,
        "signal_history_id": saved_id, "signal_save_status": save_status,
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/market-analysis/{market}/{timeframe}")
def market_analysis(market: str, timeframe: str):
    return _market_analysis_response(market, validate_timeframe(timeframe))


@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):
    instrument, candles, indicators, quote_data, analysis = get_market_bundle(market, timeframe)
    tf = validate_timeframe(timeframe)
    live_price = quote_data.get("last_price") if quote_data else None
    saved_id = None
    save_status = "NO_NEW_SIGNAL"

    if analysis.get("signal") in ("BUY", "SELL") and candles:
        try:
            saved_id = save_ai_signal(
                instrument["name"], tf, analysis,
                analysis.get("entry_price"), candles[-1].get("timestamp")
            )
            save_status = "SIGNAL_RECORDED" if saved_id else "DUPLICATE_OR_DAILY_LIMIT"
        except Exception:
            logger.exception("Could not save paper-analysis signal history.")
            save_status = "SAVE_ERROR"

    try:
        update_signal_outcomes(instrument["name"], tf, candles, live_price)
    except Exception:
        logger.exception("Could not update signal outcomes.")

    return {
        "app": "NIFTY AI PRO", "version": "10.1.0",
        "status": "success" if len(candles) >= 200 else "waiting",
        "market": instrument["name"], "symbol": instrument["symbol"],
        "category": instrument.get("category"), "timeframe": tf,
        "mode": "PAPER_ANALYSIS", "live_data": True,
        "last_price": live_price,
        "completed_candle_close": candles[-1]["close"] if candles else None,
        "candle_count": len(candles), "indicators": indicators,
        "analysis": analysis, "signal": analysis["signal"],
        "entry_price": analysis.get("entry_price"),
        "target_1": analysis.get("target_1"),
        "target_2": analysis.get("target_2"),
        "stop_loss": analysis.get("stop_loss"),
        "signal_history_id": saved_id, "signal_save_status": save_status,
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


# ---------------- EQUITY LISTS ----------------

@app.get("/equity/top10")
def equity_top10():
    instruments, errors = [], []
    for symbol in TOP10_EQUITIES:
        try:
            item = find_equity_instrument(symbol)
            item["category"] = "EQUITY"
            instruments.append(item)
        except HTTPException as error:
            errors.append({"symbol": symbol, "detail": error.detail})

    quotes_by_key = quotes_for_instruments(instruments) if instruments else {}
    output = []
    for item in instruments:
        q = quotes_by_key.get(item["instrument_key"])
        if not q:
            errors.append({"symbol": item["symbol"], "detail": "Quote not returned by Upstox."})
            continue
        output.append({
            "symbol": item["symbol"], "name": item["name"],
            "instrument_key": item["instrument_key"],
            "last_price": q.get("last_price"), "net_change": q.get("net_change"),
            "previous_close": q.get("previous_close"), "live_data": True
        })
    return {
        "status": "success", "count": len(output), "stocks": output,
        "errors": errors,
        "note": "Configured list only; order is not a verified live market-cap ranking."
    }


@app.get("/equity/day-gainers")
def equity_day_gainers(limit: int = Query(default=10, ge=1, le=50)):
    instruments, errors = [], []
    for symbol in NIFTY50_WATCHLIST:
        try:
            item = find_equity_instrument(symbol)
            item["category"] = "EQUITY"
            instruments.append(item)
        except HTTPException as error:
            errors.append({"symbol": symbol, "detail": error.detail})

    quotes_by_key = quotes_for_instruments(instruments) if instruments else {}
    output = []
    for item in instruments:
        q = quotes_by_key.get(item["instrument_key"])
        if not q:
            continue
        ltp, previous = q.get("last_price"), q.get("previous_close")
        if ltp is None or previous in (None, 0):
            continue
        change_pct = ((float(ltp) - float(previous)) / float(previous)) * 100
        output.append({
            "symbol": item["symbol"], "name": item["name"],
            "last_price": ltp, "previous_close": previous,
            "net_change": q.get("net_change"),
            "change_percent": round(change_pct, 2), "volume": q.get("volume")
        })
    output.sort(key=lambda item: item["change_percent"], reverse=True)
    return {
        "status": "success", "universe": "CONFIGURED_NIFTY50_WATCHLIST",
        "count": min(limit, len(output)), "gainers": output[:limit],
        "errors": errors,
        "note": "Ranked by percentage change among configured symbols only; not all NSE stocks."
    }


# ---------------- COMMODITY LIST ----------------

@app.get("/commodity/list")
def commodity_list():
    instruments, errors = [], []
    for name in COMMODITY_UNDERLYINGS:
        try:
            item = find_commodity_instrument(name)
            item["category"] = "COMMODITY"
            instruments.append(item)
        except HTTPException as error:
            errors.append({"name": name, "detail": error.detail})

    quotes_by_key = quotes_for_instruments(instruments) if instruments else {}
    items = []
    for instrument in instruments:
        q = quotes_by_key.get(instrument["instrument_key"])
        if not q:
            errors.append({"name": instrument["name"], "detail": "Quote not returned by Upstox."})
            continue
        items.append({
            "name": instrument["name"], "symbol": instrument["symbol"],
            "instrument_key": instrument["instrument_key"],
            "expiry": instrument.get("expiry"),
            "last_price": q.get("last_price"), "net_change": q.get("net_change"),
            "live_data": True
        })
    return {
        "status": "success", "count": len(items), "commodities": items,
        "errors": errors,
        "note": "MCX futures quotes; nearest available non-expired contract."
    }


# ---------------- SIGNAL HISTORY + ACCURACY ----------------

@app.get("/signal-history")
def signal_history(
    market: Optional[str] = Query(default=None),
    timeframe: Optional[str] = Query(default=None),
    client_id: Optional[str] = Query(default=None),
    category: Optional[str] = Query(default=None),
    limit: int = Query(default=50, ge=1, le=200)
):
    try:
        cleanup_expired_history()
        if timeframe:
            timeframe = validate_timeframe(timeframe)
        elif client_id:
            timeframe = get_saved_timeframe(client_id)

        category_value = clean_text(category).upper() if category else None
        status_map = {
            "ACTIVE": ("ACTIVE", "TARGET_1_HIT"),
            "COMPLETED": ("TARGET_2_HIT", "STOP_LOSS_HIT", "STOP_AFTER_TARGET_1", "AMBIGUOUS"),
            "SUPERSEDED": ("SUPERSEDED",),
            "CANCELLED": ("CANCELLED",)
        }
        if category_value and category_value not in status_map:
            raise HTTPException(
                status_code=400,
                detail="category must be ACTIVE, COMPLETED, SUPERSEDED or CANCELLED."
            )

        query = """\
            SELECT id,market,timeframe,signal_type,entry_price,target_1,
                   target_2,stop_loss,current_price,created_at,status,outcome,
                   target_1_hit_at,target_2_hit_at,stop_loss_hit_at,
                   last_checked_at,closed_at,candle_timestamp
            FROM ai_signal_history
            WHERE signal_type IN ('BUY','SELL')
              AND created_at >= NOW() - INTERVAL '24 hours'
        """
        args = []
        if market:
            query += " AND market=%s"
            args.append(normalize_market(market))
        if timeframe:
            query += " AND timeframe=%s"
            args.append(timeframe)
        if category_value:
            statuses = status_map[category_value]
            query += " AND status = ANY(%s)"
            args.append(list(statuses))
        query += " ORDER BY created_at DESC LIMIT %s"
        args.append(limit)

        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute(query, tuple(args))
                rows = cur.fetchall()

        keys = (
            "id", "market", "timeframe", "signal", "entry_price",
            "target_1", "target_2", "stop_loss", "current_price"
        )
        result = []
        for row in rows:
            item = dict(zip(keys, row[:9]))
            item["timestamp"] = row[9].isoformat() if row[9] else None
            for key, value in zip(
                ("status", "outcome", "target_1_hit_at", "target_2_hit_at",
                 "stop_loss_hit_at", "last_checked_at", "closed_at",
                 "candle_timestamp"),
                row[10:]
            ):
                item[key] = value.isoformat() if hasattr(value, "isoformat") else value
            result.append(item)
        return {
            "status": "success", "count": len(result), "history": result,
            "retention_hours": 24, "category": category_value,
            "timeframe_filter": timeframe
        }
    except HTTPException:
        raise
    except Exception as error:
        logger.exception("Signal history request failed.")
        raise HTTPException(status_code=503, detail={
            "message": "Could not read signal history.",
            "error_type": type(error).__name__
        })


@app.post("/signal-history/{signal_id}/cancel")
def cancel_signal(signal_id: int):
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    UPDATE ai_signal_history
                    SET status='CANCELLED', outcome='CANCELLED',
                        closed_at=NOW(), last_checked_at=NOW()
                    WHERE id=%s AND status IN ('ACTIVE','TARGET_1_HIT')
                    RETURNING id, market, timeframe, signal_type, status, closed_at
                """, (signal_id,))
                row = cur.fetchone()
            conn.commit()
        if not row:
            raise HTTPException(
                status_code=404,
                detail="Signal not found or it is no longer active."
            )
        return {
            "status": "success", "signal_id": row[0], "market": row[1],
            "timeframe": row[2], "signal": row[3], "signal_status": row[4],
            "cancelled_at": row[5].isoformat() if row[5] else None,
            "note": "Cancelled signals are excluded from win/loss accuracy."
        }
    except HTTPException:
        raise
    except Exception as error:
        logger.exception("Signal cancellation failed.")
        raise HTTPException(status_code=503, detail={
            "message": "Could not cancel signal.",
            "error_type": type(error).__name__
        })


def _accuracy_window(cur, market, timeframe, hours):
    filters = ["outcome IN ('WIN','WIN_T1','LOSS')",
               "outcome_recorded_at >= NOW() - (%s * INTERVAL '1 hour')"]
    args = [hours]
    if market:
        filters.append("market=%s")
        args.append(normalize_market(market))
    if timeframe:
        filters.append("timeframe=%s")
        args.append(validate_timeframe(timeframe))
    where = " AND ".join(filters)

    cur.execute(f"""
        SELECT signal_type, outcome, COUNT(*)
        FROM (
            SELECT signal_type, outcome, outcome_recorded_at, market, timeframe
            FROM ai_signal_history
            UNION ALL
            SELECT signal_type, outcome, outcome_recorded_at, market, timeframe
            FROM ai_signal_outcome_archive
        ) resolved
        WHERE {where}
        GROUP BY signal_type, outcome
    """, tuple(args))
    rows = cur.fetchall()

    report = {}
    for direction in ("BUY", "SELL"):
        group = [r for r in rows if r[0] == direction]
        wins = sum(r[2] for r in group if r[1] in ("WIN", "WIN_T1"))
        losses = sum(r[2] for r in group if r[1] == "LOSS")
        resolved = wins + losses
        report[direction] = {
            "wins": wins,
            "losses": losses,
            "resolved_signals": resolved,
            "accuracy_percent": round(wins * 100 / resolved, 2) if resolved else None
        }
    return report


@app.get("/signal-accuracy")
def signal_accuracy(
    market: Optional[str] = Query(default=None),
    timeframe: Optional[str] = Query(default=None),
    client_id: Optional[str] = Query(default=None)
):
    try:
        cleanup_expired_history()
        if timeframe:
            timeframe = validate_timeframe(timeframe)
        elif client_id:
            timeframe = get_saved_timeframe(client_id)

        with get_db_connection() as conn:
            with conn.cursor() as cur:
                report_24h = _accuracy_window(cur, market, timeframe, 24)
                report_48h = _accuracy_window(cur, market, timeframe, 48)

        return {
            "status": "success",
            "accuracy_24h": report_24h,
            "accuracy_48h": report_48h,
            "accuracy": report_48h,
            "filters": {"market": market, "timeframe": timeframe},
            "accuracy_basis": "WIN and WIN_T1 count as wins; LOSS counts as loss. ACTIVE, TARGET_1_HIT, AMBIGUOUS, SUPERSEDED and CANCELLED are excluded.",
            "retention": {
                "signal_details_hours": 24,
                "resolved_outcome_hours": 48,
                "48h_clock_starts": "when the result is declared"
            },
            "note": "Historical paper-analysis statistics only; not a prediction of future results. HOLD excluded."
        }
    except HTTPException:
        raise
    except Exception as error:
        logger.exception("Signal accuracy request failed.")
        raise HTTPException(status_code=503, detail={
            "message": "Could not calculate signal accuracy.",
            "error_type": type(error).__name__
        })


# ---------------- INDICATORS API ----------------

@app.get("/indicators")
def indicators():
    return {
        "engine": "MULTI_INDICATOR_RULE_BASED",
        "indicator_groups_used": 9,
        "indicators": [
            "SMA", "EMA", "RSI", "MACD", "BOLLINGER_BANDS", "ATR",
            "SUPPORT_RESISTANCE", "CANDLESTICK_PATTERNS", "BREAKOUT_BREAKDOWN"
        ],
        "timeframes": list(TIMEFRAMES.keys()),
        "calculation_endpoint": "/indicators/calculate",
        "live_candle_endpoint": "/candles/{market}/{timeframe}",
        "market_analysis_endpoint": "/market-analysis/{market}/{timeframe}",
        "signal_endpoint": "/signals/{market}/{timeframe}",
        "status": "READY_FOR_CANDLE_DATA",
        "note": "VWAP is not included. Analysis is rule-based and paper-only."
    }


class Candle(BaseModel):
    timestamp: Optional[str] = None
    open: float
    high: float
    low: float
    close: float
    volume: float = 0


class CandleRequest(BaseModel):
    market: str
    timeframe: str
    candles: List[Candle] = Field(default_factory=list)


@app.post("/indicators/calculate")
def indicator_calculation(request: CandleRequest):
    market = normalize_market(request.market)
    timeframe = validate_timeframe(request.timeframe)
    candles = [c.model_dump() for c in request.candles]
    if len(candles) < 2:
        raise HTTPException(status_code=400, detail="At least 2 candles are required.")
    for candle in candles:
        values = [candle[k] for k in ("open", "high", "low", "close", "volume")]
        if (candle["high"] < candle["low"]
                or candle["high"] < max(candle["open"], candle["close"])
                or candle["low"] > min(candle["open"], candle["close"])
                or candle["volume"] < 0
                or not all(math.isfinite(float(v)) for v in values)):
            raise HTTPException(status_code=400, detail="Invalid OHLCV candle values.")
    result = calculate_all_indicators(candles)
    analysis = calculate_signal(result, candles, candles[-1]["close"])
    return {
        "status": "success", "market": market, "timeframe": timeframe,
        "mode": "PAPER_ANALYSIS", "data_source": "REQUEST_CANDLE_DATA",
        "indicators": result, "analysis": analysis,
        "note": "Calculated only from candles supplied in this request.",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


# ---------------- BACKGROUND PAPER MONITOR ----------------

def configured_monitor_markets():
    raw = os.getenv("MONITOR_MARKETS", "NIFTY 50,BANK NIFTY").split(",")
    markets = []
    for value in raw:
        market = normalize_market(value)
        if market and market not in markets:
            markets.append(market)
    return markets


def run_monitor_cycle():
    """Run one scheduled paper-analysis scan; intended for GitHub Actions."""
    initialize_database()
    try:
        cleanup_expired_history()
    except Exception:
        logger.exception("Scheduled retention cleanup failed.")

    results = []
    for market in configured_monitor_markets():
        for timeframe in TIMEFRAMES:
            try:
                instrument, candles, indicators, quote_data, analysis = get_market_bundle(
                    market, timeframe
                )
                if not candles:
                    results.append({
                        "market": market, "timeframe": timeframe,
                        "status": "NO_COMPLETED_CANDLES"
                    })
                    continue

                if len(candles) < 200:
                    results.append({
                        "market": market, "timeframe": timeframe,
                        "status": "WAITING_FOR_200_CANDLES",
                        "completed_candles": len(candles),
                        "minimum_required": 200
                    })
                    continue

                live_price = (quote_data or {}).get("last_price")
                update_signal_outcomes(
                    instrument["name"], timeframe, candles, live_price
                )

                saved_id = None
                save_status = "HOLD_NOT_STORED"
                if analysis.get("signal") in ("BUY", "SELL"):
                    saved_id = save_ai_signal(
                        instrument["name"], timeframe, analysis,
                        analysis.get("entry_price"), candles[-1].get("timestamp")
                    )
                    save_status = (
                        "SIGNAL_RECORDED" if saved_id
                        else "DUPLICATE_OR_DAILY_LIMIT"
                    )

                results.append({
                    "market": market, "timeframe": timeframe,
                    "status": save_status, "signal": analysis.get("signal"),
                    "signal_id": saved_id,
                    "completed_candles": len(candles)
                })
            except Exception as error:
                logger.exception("Monitor failed for %s %s", market, timeframe)
                results.append({
                    "market": market, "timeframe": timeframe,
                    "status": "ERROR", "error_type": type(error).__name__
                })
    return results


def run_background_worker():
    """Continuous worker process; deploy separately on Render."""
    logger.info("NIFTY AI PRO worker started. Markets=%s", configured_monitor_markets())
    while True:
        started = time.monotonic()
        try:
            results = run_monitor_cycle()
            logger.info("Monitor cycle complete: %s", json.dumps(results, default=str))
        except Exception:
            logger.exception("Monitor cycle failed")
        elapsed = time.monotonic() - started
        time.sleep(max(15, 60 - elapsed))


if __name__ == "__main__":
    if "--worker" in sys.argv:
        run_background_worker()
    else:
        import uvicorn
        uvicorn.run("main:app", host="0.0.0.0",
                    port=int(os.getenv("PORT", "8000")))


# ---------------- MASTER ADMIN USER PANEL ----------------
from fastapi.responses import HTMLResponse, JSONResponse


def _firebase_admin_app():
    import firebase_admin
    from firebase_admin import credentials
    try:
        return firebase_admin.get_app()
    except ValueError:
        raw = os.getenv("FIREBASE_SERVICE_ACCOUNT_JSON", "").strip()
        if not raw:
            raise HTTPException(status_code=503, detail="Firebase Admin is not configured in Render.")
        try:
            return firebase_admin.initialize_app(credentials.Certificate(json.loads(raw)))
        except Exception:
            logger.exception("Firebase Admin initialization failed.")
            raise HTTPException(status_code=503, detail="Firebase Admin configuration is invalid.")


def _require_master_admin(authorization: Optional[str]):
    from firebase_admin import auth
    expected_email = os.getenv("MASTER_ADMIN_EMAIL", "").strip().casefold()
    if not expected_email:
        raise HTTPException(status_code=503, detail="MASTER_ADMIN_EMAIL is not configured in Render.")
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Please sign in as Master Admin.")
    _firebase_admin_app()
    try:
        decoded = auth.verify_id_token(authorization.split(" ", 1)[1].strip(), check_revoked=True)
    except Exception:
        raise HTTPException(status_code=401, detail="Session expired. Please sign in again.")
    if str(decoded.get("email") or "").casefold() != expected_email or decoded.get("email_verified") is not True:
        raise HTTPException(status_code=403, detail="Master Admin access denied.")
    return decoded


@app.get("/admin", response_class=HTMLResponse)
def master_admin_page():
    config = {
        "apiKey": os.getenv("FIREBASE_WEB_API_KEY", ""),
        "authDomain": os.getenv("FIREBASE_AUTH_DOMAIN", ""),
        "projectId": os.getenv("FIREBASE_PROJECT_ID", ""),
        "appId": os.getenv("FIREBASE_APP_ID", "")
    }
    config_json = json.dumps(config).replace("</", "<\\/")
    html = r"""
<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>NIFTY AI PRO Master Admin</title><style>
:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;background:#08111f;color:#e8eef8;font:15px system-ui,Arial}
main{max-width:1100px;margin:28px auto;padding:16px}.panel{background:#111e30;border:1px solid #263750;border-radius:16px;padding:18px;margin:14px 0}
h1{font-size:24px;margin:0 0 6px}.muted{color:#9fb0c7}input,button{font:inherit;border-radius:9px;padding:12px;border:1px solid #344963}
input{background:#091525;color:white;width:100%;margin:7px 0}button{background:#1677e8;color:white;border:0;font-weight:650;cursor:pointer;margin:6px 6px 6px 0}
button.secondary{background:#263750}.row{display:flex;gap:10px;flex-wrap:wrap}.row>*{flex:1;min-width:180px}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:10px}.stat{background:#0a1728;padding:14px;border-radius:12px}
.stat b{font-size:23px;display:block}.tablewrap{overflow:auto}table{border-collapse:collapse;width:100%;min-width:750px}th,td{text-align:left;padding:11px;border-bottom:1px solid #293b52}th{color:#9fb0c7}
#app{display:none}.status{margin:8px 0;color:#ffcf70}.good{color:#63d99a}
</style></head><body><main><h1>NIFTY AI PRO — Master Admin</h1><div class="muted">Private user account dashboard</div>
<section class="panel" id="login"><h3>Master Admin Login</h3><input id="email" type="email" placeholder="Admin email" autocomplete="username">
<input id="password" type="password" placeholder="Password" autocomplete="current-password"><button id="loginBtn">Sign in</button><div id="loginMsg" class="status"></div></section>
<section id="app"><div class="panel row"><div><b id="adminEmail"></b><div class="muted">Signed in as Master Admin</div></div><div style="text-align:right"><button class="secondary" id="refresh">Refresh users</button><button class="secondary" id="logout">Sign out</button></div></div>
<div class="stats"><div class="stat"><span class="muted">Total users loaded</span><b id="total">0</b></div><div class="stat"><span class="muted">Email verified</span><b id="verified">0</b></div><div class="stat"><span class="muted">Email pending</span><b id="pending">0</b></div><div class="stat"><span class="muted">Disabled accounts</span><b id="disabled">0</b></div></div>
<div class="panel"><input id="search" placeholder="Search name, email, phone or User ID"><div class="tablewrap"><table><thead><tr><th>Name</th><th>Email</th><th>Phone</th><th>User ID</th><th>Email status</th><th>Account</th><th>Created</th><th>Last sign-in</th></tr></thead><tbody id="users"></tbody></table></div><div id="dataMsg" class="muted"></div></div></section></main>
<script type="module">
const el=id=>document.getElementById(id);
function msg(id,t,ok=false){const n=el(id);if(n){n.textContent=t;n.className=ok?"status good":"status"}}
let auth=null,allUsers=[];
el("loginBtn").addEventListener("click",async()=>{
  const email=el("email").value.trim(),password=el("password").value;
  if(!email||!password){msg("loginMsg","Please enter admin email and password.");return}
  msg("loginMsg","Connecting to Firebase...");
  try{
    const [{initializeApp},{getAuth,signInWithEmailAndPassword,onAuthStateChanged,signOut}] =
      await Promise.all([
        import("https://www.gstatic.com/firebasejs/10.12.5/firebase-app.js"),
        import("https://www.gstatic.com/firebasejs/10.12.5/firebase-auth.js")
      ]);
    if(!auth){
      const app=initializeApp(__FIREBASE_CONFIG__);
      auth=getAuth(app);
      onAuthStateChanged(auth,async u=>{
        if(u){
          el("login").style.display="none";el("app").style.display="block";
          el("adminEmail").textContent=u.email||"";await load();
        }else{
          el("login").style.display="block";el("app").style.display="none";
        }
      });
      el("refresh").onclick=load;
      el("logout").onclick=()=>signOut(auth);
      el("search").oninput=render;
    }
    msg("loginMsg","Signing in...");
    await signInWithEmailAndPassword(auth,email,password);
    el("password").value="";
  }catch(e){
    const code=e&&e.code?e.code:"";
    const messages={
      "auth/invalid-credential":"Email or password is incorrect.",
      "auth/wrong-password":"Wrong password.",
      "auth/user-not-found":"Admin account not found in this Firebase project.",
      "auth/invalid-email":"Please enter a valid email address.",
      "auth/too-many-requests":"Too many attempts. Try again later.",
      "auth/network-request-failed":"Network error. Check internet and reload the page.",
      "auth/operation-not-allowed":"Email/password sign-in is disabled in Firebase Authentication."
    };
    msg("loginMsg",messages[code]||("Sign-in failed: "+(e.message||code||"Unknown error")));
  }
});
async function load(){
 if(!auth||!auth.currentUser)return;
 msg("dataMsg","Loading users...");
 try{
  const token=await auth.currentUser.getIdToken(true);
  const r=await fetch("/admin/api/users",{headers:{Authorization:"Bearer "+token}});
  const d=await r.json();if(!r.ok)throw Error(d.detail||"Could not load users");
  allUsers=d.users||[];
  el("total").textContent=allUsers.length;
  el("verified").textContent=allUsers.filter(x=>x.email_verified).length;
  el("pending").textContent=allUsers.filter(x=>!x.email_verified).length;
  el("disabled").textContent=allUsers.filter(x=>x.disabled).length;
  render();msg("dataMsg","Loaded "+allUsers.length+" accounts.",true);
 }catch(e){msg("dataMsg",e.message||"Could not load user accounts.")}
}
function safe(v){return String(v).replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]))}
function dt(v){return v?new Date(v).toLocaleString():"—"}
function render(){
 const q=el("search").value.trim().toLowerCase();
 const rows=allUsers.filter(u=>[u.display_name,u.email,u.phone_number,u.uid].some(v=>(v||"").toLowerCase().includes(q)));
 el("users").innerHTML=rows.map(u=>"<tr><td>"+safe(u.display_name||"—")+"</td><td>"+safe(u.email||"—")+"</td><td>"+safe(u.phone_number||"—")+"</td><td>"+safe(u.uid)+"</td><td>"+(u.email_verified?"Verified":"Pending")+"</td><td>"+(u.disabled?"Disabled":"Active")+"</td><td>"+safe(dt(u.created_at))+"</td><td>"+safe(dt(u.last_sign_in))+"</td></tr>").join("");
}
</script></body></html>"""
    return HTMLResponse(html.replace("__FIREBASE_CONFIG__", config_json))


@app.post("/user/profile")
def save_user_profile(payload: dict, authorization: Optional[str] = Header(default=None)):
    from firebase_admin import auth
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Sign in required.")
    _firebase_admin_app()
    try:
        decoded = auth.verify_id_token(authorization.split(" ", 1)[1].strip(), check_revoked=True)
    except Exception:
        raise HTTPException(status_code=401, detail="Session expired. Please sign in again.")
    uid = str(decoded.get("uid") or "").strip()
    full_name = clean_text(payload.get("full_name", ""))[:160]
    phone_number = clean_text(payload.get("phone_number", ""))
    if len(full_name) < 2:
        raise HTTPException(status_code=400, detail="Enter your full name.")
    if not __import__("re").fullmatch(r"[6-9][0-9]{9}", phone_number):
        raise HTTPException(status_code=400, detail="Enter a valid 10-digit Indian mobile number.")
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    INSERT INTO ai_user_profiles (uid, full_name, phone_number, updated_at)
                    VALUES (%s, %s, %s, NOW())
                    ON CONFLICT (uid) DO UPDATE SET
                        full_name=EXCLUDED.full_name,
                        phone_number=EXCLUDED.phone_number,
                        updated_at=NOW()
                """, (uid, full_name, phone_number))
        return {"status": "success", "message": "Profile saved."}
    except Exception as error:
        logger.exception("Could not save user profile.")
        raise HTTPException(status_code=503, detail="Could not save profile details.")

@app.get("/admin/api/users")
def master_admin_users(authorization: Optional[str] = Header(default=None)):
    _require_master_admin(authorization)
    from firebase_admin import auth
    try:
        users = []
        page = auth.list_users()
        while page:
            for user in page.users:
                users.append({
                    "uid": user.uid, "display_name": user.display_name,
                    "email": user.email, "phone_number": user.phone_number,
                    "email_verified": bool(user.email_verified), "disabled": bool(user.disabled),
                    "created_at": user.user_metadata.creation_timestamp if user.user_metadata else None,
                    "last_sign_in": user.user_metadata.last_sign_in_timestamp if user.user_metadata else None
                })
                if len(users) >= 1000: break
            if len(users) >= 1000 or not page.next_page_token: break
            page = auth.list_users(page_token=page.next_page_token)
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute("SELECT uid, full_name, phone_number FROM ai_user_profiles")
                    profiles = {row[0]: {"display_name": row[1], "phone_number": row[2]}
                                for row in cur.fetchall()}
            for item in users:
                profile = profiles.get(item["uid"], {})
                item["display_name"] = item.get("display_name") or profile.get("display_name")
                item["phone_number"] = item.get("phone_number") or profile.get("phone_number")
        except Exception:
            logger.exception("Could not enrich admin users with saved profile details.")
        return {"status":"success","count":len(users),"users":users,"limit":1000,
                "note":"Passwords, OTPs and authentication tokens are never displayed."}
    except HTTPException:
        raise
    except Exception:
        logger.exception("Master Admin could not list Firebase users.")
        raise HTTPException(status_code=503, detail="Could not retrieve Firebase user accounts.")

@app.delete("/admin/api/users/{uid}")
def master_admin_delete_user(uid: str, authorization: Optional[str] = Header(default=None)):
    admin = _require_master_admin(authorization)
    from firebase_admin import auth
    target_uid = str(uid or "").strip()
    if not target_uid or len(target_uid) > 128:
        raise HTTPException(status_code=400, detail="Invalid user ID.")
    if target_uid == str(admin.get("uid") or ""):
        raise HTTPException(status_code=400, detail="Master Admin account cannot be deleted here.")
    try:
        auth.delete_user(target_uid)
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute("DELETE FROM ai_user_profiles WHERE uid = %s", (target_uid,))
        except Exception:
            logger.exception("Firebase user deleted but profile cleanup failed for uid %s.", target_uid)
        return {"status": "success", "message": "User account deleted.", "uid": target_uid}
    except auth.UserNotFoundError:
        raise HTTPException(status_code=404, detail="User account not found.")
    except HTTPException:
        raise
    except Exception:
        logger.exception("Master Admin could not delete Firebase user %s.", target_uid)
        raise HTTPException(status_code=503, detail="Could not delete user account. Please retry.")

