import os
import json
import logging
import unicodedata
import math

from datetime import datetime, timezone, timedelta
from zoneinfo import ZoneInfo
from urllib.parse import quote
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError
from typing import List, Optional

import psycopg

from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel, Field


logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("nifty-ai-pro")

IST = ZoneInfo("Asia/Kolkata")

app = FastAPI(
    title="NIFTY AI PRO",
    description="Live market data, historical candles, indicators and paper-analysis signals",
    version="8.3.0"
)

INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}
TIMEFRAMES = ["5 MIN", "15 MIN"]

INDICATOR_CONFIG = {
    "SMA": [20, 50, 200],
    "EMA": [9, 21, 50, 200],
    "RSI": 14,
    "MACD": {"fast": 12, "slow": 26, "signal": 9},
    "BOLLINGER_BANDS": {"period": 20, "standard_deviations": 2},
    "ATR": 14,
    "SUPPORT_RESISTANCE": {"lookback": 20},
    "CANDLESTICK_PATTERNS": [
        "DOJI", "HAMMER", "BULLISH_ENGULFING", "BEARISH_ENGULFING"
    ],
    "BREAKOUT_BREAKDOWN": {"lookback": 20}
}


# ---------------- DATABASE ----------------

def get_db_connection():
    database_url = os.getenv("DATABASE_URL", "").strip()
    if not database_url:
        raise HTTPException(
            status_code=503,
            detail="DATABASE_URL is missing in Render."
        )
    return psycopg.connect(database_url, connect_timeout=10)


def initialize_database():
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    CREATE TABLE IF NOT EXISTS ai_signal_history (
                        id BIGSERIAL PRIMARY KEY,
                        market VARCHAR(30) NOT NULL,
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
        logger.info("Database initialized.")
    except Exception:
        logger.exception("Database initialization failed.")


@app.on_event("startup")
def startup_event():
    initialize_database()


# ---------------- COMMON ----------------

def clean_text(value):
    value = unicodedata.normalize("NFKC", str(value))
    return "".join(
        char for char in value
        if unicodedata.category(char) != "Cf"
    ).strip()


def validate_market_timeframe(market, timeframe):
    market = clean_text(market).upper()
    timeframe = clean_text(timeframe).upper()
    if market not in INSTRUMENTS:
        raise HTTPException(status_code=400, detail="Use NIFTY 50 or BANK NIFTY.")
    if timeframe not in TIMEFRAMES:
        raise HTTPException(status_code=400, detail="Use 5 MIN or 15 MIN.")
    return market, timeframe


# ---------------- CANDLE MODELS ----------------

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


# ---------------- SAVE SIGNAL ----------------

def save_ai_signal(
    market, timeframe, signal_type, entry_price=None,
    target_1=None, target_2=None, stop_loss=None, current_price=None
):
    market, timeframe = validate_market_timeframe(market, timeframe)
    signal_type = clean_text(signal_type).upper()
    if signal_type not in ["BUY", "SELL", "HOLD"]:
        raise ValueError("Invalid signal type.")

    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("""
                INSERT INTO ai_signal_history (
                    market, timeframe, signal_type, entry_price,
                    target_1, target_2, stop_loss, current_price, source
                )
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, 'AI')
                RETURNING id
            """, (
                market, timeframe, signal_type, entry_price,
                target_1, target_2, stop_loss, current_price
            ))
            return cur.fetchone()[0]


# ---------------- UPSTOX API ----------------

def upstox_headers():
    token = os.getenv("UPSTOX_ACCESS_TOKEN", "").strip()
    if not token:
        raise HTTPException(
            status_code=503,
            detail="UPSTOX_ACCESS_TOKEN is missing in Render."
        )
    return {
        "Accept": "application/json",
        "Authorization": "Bearer " + token,
        "User-Agent": "NIFTY-AI-PRO/8.3.0"
    }


def upstox_get(api_url):
    request = Request(api_url, headers=upstox_headers(), method="GET")
    try:
        with urlopen(request, timeout=25) as response:
            return json.loads(response.read().decode("utf-8"))
    except HTTPError as error:
        error_body = error.read().decode("utf-8", errors="replace")
        try:
            upstream_error = json.loads(error_body)
        except Exception:
            upstream_error = error_body[:1200]

        if error.code == 401:
            message = "Upstox authentication failed. Check access token."
        elif error.code == 403:
            message = "Upstox security provider denied access."
        elif error.code == 429:
            message = "Upstox rate limit reached."
        else:
            message = "Upstox API returned an error."

        raise HTTPException(
            status_code=502,
            detail={
                "message": message,
                "upstream_status": error.code,
                "upstream_response": upstream_error
            }
        )
    except (URLError, TimeoutError, OSError) as error:
        raise HTTPException(
            status_code=502,
            detail={
                "message": "Could not connect to Upstox.",
                "error_type": type(error).__name__
            }
        )
    except (json.JSONDecodeError, ValueError):
        raise HTTPException(status_code=502, detail="Invalid JSON response from Upstox.")


def fetch_upstox_quote(market):
    market_name = clean_text(market).upper()
    if market_name not in INSTRUMENTS:
        raise HTTPException(status_code=400, detail="Unsupported market.")

    instrument_key = INSTRUMENTS[market_name]
    api_url = (
        "https://api.upstox.com/v3/market-quote/quotes"
        "?instrument_key=" + quote(instrument_key, safe="")
    )
    result = upstox_get(api_url)
    data = result.get("data") or {}
    response_key = instrument_key.replace("|", ":")
    quote_data = data.get(response_key)

    if not quote_data and len(data) == 1:
        quote_data = next(iter(data.values()))
    if not quote_data:
        raise HTTPException(status_code=502, detail="Quote not found.")

    ohlc = quote_data.get("ohlc") or {}
    return {
        "market": market_name,
        "instrument_key": instrument_key,
        "last_price": quote_data.get("last_price"),
        "open": ohlc.get("open"),
        "high": ohlc.get("high"),
        "low": ohlc.get("low"),
        "close": ohlc.get("close"),
        "previous_close": quote_data.get("prev_close_price"),
        "volume": quote_data.get("volume"),
        "net_change": quote_data.get("net_change"),
        "timestamp": quote_data.get("timestamp"),
        "live_data": True
    }


# ---------------- HISTORICAL + INTRADAY CANDLES ----------------

def fetch_upstox_candles(market, timeframe):
    market, timeframe = validate_market_timeframe(market, timeframe)
    instrument_key = INSTRUMENTS[market]
    interval = "5" if timeframe == "5 MIN" else "15"

    today = datetime.now(IST).date()
    from_date = today - timedelta(days=28)
    to_date = today
    encoded_key = quote(instrument_key, safe="")

    historical_url = (
        "https://api.upstox.com/v3/historical-candle/"
        + encoded_key + "/minutes/" + interval + "/"
        + to_date.isoformat() + "/" + from_date.isoformat()
    )
    intraday_url = (
        "https://api.upstox.com/v3/historical-candle/intraday/"
        + encoded_key + "/minutes/" + interval
    )

    historical_result = upstox_get(historical_url)
    intraday_result = upstox_get(intraday_url)

    merged = {}
    for response_data in [historical_result, intraday_result]:
        candle_rows = response_data.get("data", {}).get("candles", [])
        for row in candle_rows:
            if not isinstance(row, list) or len(row) < 6:
                continue
            try:
                candle = Candle(
                    timestamp=str(row[0]),
                    open=float(row[1]),
                    high=float(row[2]),
                    low=float(row[3]),
                    close=float(row[4]),
                    volume=float(row[5] or 0)
                )
                if (
                    candle.high < candle.low
                    or candle.high < max(candle.open, candle.close)
                    or candle.low > min(candle.open, candle.close)
                    or candle.volume < 0
                    or not all(math.isfinite(v) for v in [
                        candle.open, candle.high, candle.low,
                        candle.close, candle.volume
                    ])
                ):
                    continue
                merged[candle.timestamp] = candle
            except (ValueError, TypeError, IndexError):
                continue

    return [merged[key] for key in sorted(merged)]


# ---------------- INDICATOR CALCULATIONS ----------------

def sma(values, period):
    if len(values) < period:
        return None
    return sum(values[-period:]) / period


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
    gains = [max(change, 0) for change in changes]
    losses = [abs(min(change, 0)) for change in changes]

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

    # Align both EMA series by their original candle index.
    macd_line = []
    for index in range(len(values)):
        if fast[index] is not None and slow[index] is not None:
            macd_line.append(fast[index] - slow[index])

    signal_line = ema_series(macd_line, signal_period)
    if not signal_line or signal_line[-1] is None:
        return None

    latest_macd = macd_line[-1]
    latest_signal = signal_line[-1]
    return {
        "macd": latest_macd,
        "signal": latest_signal,
        "histogram": latest_macd - latest_signal
    }


def bollinger_bands(values, period=20, deviations=2):
    if len(values) < period:
        return None
    recent = values[-period:]
    middle = sum(recent) / period
    variance = sum((value - middle) ** 2 for value in recent) / period
    std_dev = math.sqrt(variance)
    return {
        "upper": middle + deviations * std_dev,
        "middle": middle,
        "lower": middle - deviations * std_dev
    }


def atr_value(candles, period=14):
    if len(candles) <= period:
        return None
    true_ranges = []
    for i in range(1, len(candles)):
        current = candles[i]
        previous = candles[i - 1]
        true_ranges.append(max(
            current.high - current.low,
            abs(current.high - previous.close),
            abs(current.low - previous.close)
        ))
    return sum(true_ranges[-period:]) / period


def support_resistance(candles, lookback=20):
    if len(candles) < lookback + 1:
        return None
    # Exclude the current candle so the levels are not based on itself.
    recent = candles[-lookback-1:-1]
    return {
        "support": min(c.low for c in recent),
        "resistance": max(c.high for c in recent)
    }


def candlestick_patterns(candles):
    if not candles:
        return []
    current = candles[-1]
    body = abs(current.close - current.open)
    candle_range = current.high - current.low
    if candle_range <= 0:
        return []

    patterns = []
    if body <= candle_range * 0.10:
        patterns.append("DOJI")

    lower_shadow = min(current.open, current.close) - current.low
    upper_shadow = current.high - max(current.open, current.close)

    if (
        lower_shadow >= max(body * 2, candle_range * 0.25)
        and upper_shadow <= max(body, candle_range * 0.10)
        and current.close > current.open
    ):
        patterns.append("HAMMER")

    if len(candles) >= 2:
        previous = candles[-2]
        if (
            previous.close < previous.open
            and current.close > current.open
            and current.open <= previous.close
            and current.close >= previous.open
        ):
            patterns.append("BULLISH_ENGULFING")
        if (
            previous.close > previous.open
            and current.close < current.open
            and current.open >= previous.close
            and current.close <= previous.open
        ):
            patterns.append("BEARISH_ENGULFING")
    return patterns


def breakout_breakdown(candles, lookback=20):
    if len(candles) <= lookback:
        return {
            "status": "INSUFFICIENT_CANDLES",
            "breakout": False,
            "breakdown": False
        }
    previous = candles[-lookback-1:-1]
    current_close = candles[-1].close
    previous_high = max(c.high for c in previous)
    previous_low = min(c.low for c in previous)
    return {
        "previous_resistance": previous_high,
        "previous_support": previous_low,
        "breakout": current_close > previous_high,
        "breakdown": current_close < previous_low,
        "status": "CALCULATED"
    }


def calculate_all_indicators(candles):
    if not candles:
        raise ValueError("No candle data supplied.")

    closes = [c.close for c in candles]
    ema_values = {}
    for period in [9, 21, 50, 200]:
        values = ema_series(closes, period)
        ema_values[str(period)] = values[-1] if values else None

    return {
        "candle_count": len(candles),
        "current_close": closes[-1],
        "SMA": {str(p): sma(closes, p) for p in [20, 50, 200]},
        "EMA": ema_values,
        "RSI_14": rsi(closes, 14),
        "MACD": macd(closes),
        "BOLLINGER_BANDS": bollinger_bands(closes),
        "ATR_14": atr_value(candles, 14),
        "SUPPORT_RESISTANCE": support_resistance(candles),
        "CANDLESTICK_PATTERNS": candlestick_patterns(candles),
        "BREAKOUT_BREAKDOWN": breakout_breakdown(candles)
    }


# ---------------- RULE-BASED PAPER SIGNAL ----------------

def calculate_signal(indicators, candles, current_price):
    """
    Rule-based PAPER_ANALYSIS only.
    Nine groups: SMA, EMA, RSI, MACD, Bollinger Bands, ATR,
    Support/Resistance, Candlestick Patterns, Breakout/Breakdown.
    ATR is used for volatility/risk sizing, not as a directional vote.
    """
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
        ema_values.get("9"), ema_values.get("21"),
        rsi_value, macd_value, bands, atr, levels
    ]
    if any(value is None for value in required) or atr <= 0:
        return {
            "signal": "HOLD",
            "score": 0,
            "confidence_percent": 0,
            "indicator_groups_used": 9,
            "reasons": ["Waiting for complete data from the 9 indicator groups"],
            "entry_price": None,
            "target_1": None,
            "target_2": None,
            "stop_loss": None,
            "status": "WAITING_FOR_COMPLETE_INDICATOR_DATA",
            "signal_type": "RULE_BASED_NOT_AI_PREDICTION"
        }

    score = 0
    reasons = []
    group_results = {}

    # 1. SMA trend group
    sma_score = 0
    if sma_values["20"] > sma_values["50"]:
        sma_score += 1
    elif sma_values["20"] < sma_values["50"]:
        sma_score -= 1
    if sma_values["50"] > sma_values["200"]:
        sma_score += 1
    elif sma_values["50"] < sma_values["200"]:
        sma_score -= 1
    sma_vote = 1 if sma_score > 0 else (-1 if sma_score < 0 else 0)
    score += sma_vote
    group_results["SMA"] = sma_vote
    if sma_vote:
        reasons.append("SMA trend is bullish" if sma_vote > 0 else "SMA trend is bearish")

    # 2. EMA trend group
    ema_vote = 1 if ema_values["9"] > ema_values["21"] else (
        -1 if ema_values["9"] < ema_values["21"] else 0
    )
    score += ema_vote
    group_results["EMA"] = ema_vote
    if ema_vote:
        reasons.append("EMA 9/21 bullish crossover bias" if ema_vote > 0 else "EMA 9/21 bearish crossover bias")

    # 3. RSI momentum group
    rsi_vote = 1 if 55 <= rsi_value < 70 else (
        -1 if 30 < rsi_value <= 45 else 0
    )
    score += rsi_vote
    group_results["RSI"] = rsi_vote
    if rsi_vote:
        reasons.append("RSI bullish momentum" if rsi_vote > 0 else "RSI bearish momentum")
    elif rsi_value >= 70:
        reasons.append("RSI overbought caution")
    elif rsi_value <= 30:
        reasons.append("RSI oversold caution")

    # 4. MACD momentum group
    macd_vote = 1 if (
        macd_value["histogram"] > 0 and macd_value["macd"] > macd_value["signal"]
    ) else (-1 if (
        macd_value["histogram"] < 0 and macd_value["macd"] < macd_value["signal"]
    ) else 0)
    score += macd_vote
    group_results["MACD"] = macd_vote
    if macd_vote:
        reasons.append("MACD bullish" if macd_vote > 0 else "MACD bearish")

    # 5. Bollinger Bands group
    middle = bands["middle"]
    upper = bands["upper"]
    lower = bands["lower"]
    bb_vote = 1 if current_price > middle else (-1 if current_price < middle else 0)
    if current_price >= upper or current_price <= lower:
        bb_vote = 0  # Extreme band touches are caution, not an automatic trade vote.
        reasons.append("Price at/exceeding Bollinger outer band; caution")
    score += bb_vote
    group_results["BOLLINGER_BANDS"] = bb_vote
    if bb_vote:
        reasons.append("Price above Bollinger middle band" if bb_vote > 0 else "Price below Bollinger middle band")

    # 6. ATR volatility/risk group (non-directional; controls target/stop sizing)
    group_results["ATR"] = "RISK_SIZING_ONLY"
    reasons.append("ATR volatility used for paper target/stop sizing")

    # 7. Support/Resistance group
    support = levels["support"]
    resistance = levels["resistance"]
    proximity = max(atr * 0.25, 0.01)
    sr_vote = 0
    if current_price <= support + proximity:
        sr_vote = 1
        reasons.append("Price is near support")
    elif current_price >= resistance - proximity:
        sr_vote = -1
        reasons.append("Price is near resistance")
    score += sr_vote
    group_results["SUPPORT_RESISTANCE"] = sr_vote

    # 8. Candlestick pattern group
    candle_vote = 0
    if "BULLISH_ENGULFING" in patterns or "HAMMER" in patterns:
        candle_vote += 1
    if "BEARISH_ENGULFING" in patterns:
        candle_vote -= 1
    candle_vote = max(-1, min(1, candle_vote))
    score += candle_vote
    group_results["CANDLESTICK_PATTERNS"] = candle_vote
    if candle_vote:
        reasons.append("Bullish candlestick pattern" if candle_vote > 0 else "Bearish candlestick pattern")

    # 9. Breakout/Breakdown group
    breakout_vote = 1 if breakout.get("breakout") else (
        -1 if breakout.get("breakdown") else 0
    )
    score += breakout_vote
    group_results["BREAKOUT_BREAKDOWN"] = breakout_vote
    if breakout_vote:
        reasons.append("Price breakout detected" if breakout_vote > 0 else "Price breakdown detected")

    # Require agreement across several independent groups; otherwise HOLD.
    if score >= 4:
        signal = "BUY"
    elif score <= -4:
        signal = "SELL"
    else:
        signal = "HOLD"

    entry = float(current_price)
    target_1 = target_2 = stop_loss = None
    if signal == "BUY":
        stop_loss = entry - atr
        target_1 = entry + (1.5 * atr)
        target_2 = entry + (2.0 * atr)
    elif signal == "SELL":
        stop_loss = entry + atr
        target_1 = entry - (1.5 * atr)
        target_2 = entry - (2.0 * atr)

    confidence = min(100, int(abs(score) / 8 * 100))
    return {
        "signal": signal,
        "score": score,
        "confidence_percent": confidence,
        "indicator_groups_used": 9,
        "group_votes": group_results,
        "reasons": reasons,
        "entry_price": entry if signal != "HOLD" else None,
        "target_1": target_1,
        "target_2": target_2,
        "stop_loss": stop_loss,
        "atr_14": atr,
        "status": "PAPER_ANALYSIS_ONLY",
        "signal_type": "RULE_BASED_NOT_AI_PREDICTION",
        "note": "Confidence is a rule-score strength, not a statistical probability."
    }


# ---------------- BASIC ENDPOINTS ----------------

@app.get("/")
def home():
    return {"app": "NIFTY AI PRO", "version": "8.3.0", "status": "running"}


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "version": "8.3.0",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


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
        raise HTTPException(
            status_code=503,
            detail={"database": "not_connected", "error_type": type(error).__name__}
        )


# ---------------- MARKET DATA ----------------

@app.get("/signals")
def signals():
    return {
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "mode": "PAPER_ANALYSIS",
        "live_data": True,
        "engine": "MULTI_INDICATOR_RULE_BASED",
        "indicators": list(INDICATOR_CONFIG.keys()),
        "indicator_groups_used": 9,
        "message": "Live quote, candle and analysis endpoints available."
    }


@app.get("/market-data/{market}")
def market_data(market: str):
    return {
        "app": "NIFTY AI PRO",
        "version": "8.3.0",
        "status": "success",
        "data": fetch_upstox_quote(market)
    }


@app.get("/candles/{market}/{timeframe}")
def market_candles(market: str, timeframe: str):
    market_name, timeframe_name = validate_market_timeframe(market, timeframe)
    candles = fetch_upstox_candles(market_name, timeframe_name)
    return {
        "app": "NIFTY AI PRO",
        "version": "8.3.0",
        "status": "success",
        "market": market_name,
        "timeframe": timeframe_name,
        "data_source": "UPSTOX_HISTORICAL_V3",
        "candle_count": len(candles),
        "candles": [c.model_dump() for c in candles],
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/market-analysis/{market}/{timeframe}")
def market_analysis(market: str, timeframe: str):
    market_name, timeframe_name = validate_market_timeframe(market, timeframe)
    candles = fetch_upstox_candles(market_name, timeframe_name)

    if len(candles) < 200:
        raise HTTPException(
            status_code=422,
            detail={
                "message": "Not enough candles for SMA 200 analysis.",
                "available_candles": len(candles),
                "minimum_required": 200
            }
        )

    indicators = calculate_all_indicators(candles)
    quote_result = fetch_upstox_quote(market_name)
    current_price = quote_result.get("last_price") or candles[-1].close
    signal_result = calculate_signal(indicators, candles, current_price)

    return {
        "app": "NIFTY AI PRO",
        "version": "8.3.0",
        "status": "success",
        "market": market_name,
        "timeframe": timeframe_name,
        "mode": "PAPER_ANALYSIS",
        "data_source": "UPSTOX_HISTORICAL_V3",
        "live_data": True,
        "candle_count": len(candles),
        "latest_candle": candles[-1].model_dump(),
        "indicators": indicators,
        "analysis": signal_result,
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):
    market_name, timeframe_name = validate_market_timeframe(market, timeframe)
    candles = fetch_upstox_candles(market_name, timeframe_name)

    if len(candles) < 200:
        return {
            "app": "NIFTY AI PRO",
            "version": "8.3.0",
            "market": market_name,
            "timeframe": timeframe_name,
            "live_data": True,
            "signal": "HOLD",
            "analysis_status": "WAITING_FOR_CANDLE_DATA",
            "available_candles": len(candles),
            "required_candles": 200,
            "message": "More historical candles are required for SMA 200."
        }

    indicators = calculate_all_indicators(candles)
    quote_result = fetch_upstox_quote(market_name)
    current_price = quote_result.get("last_price") or candles[-1].close
    analysis = calculate_signal(indicators, candles, current_price)

    saved_id = None
    # Save only actionable signals; a database write failure must not break analysis.
    if analysis["signal"] in ["BUY", "SELL"]:
        try:
            saved_id = save_ai_signal(
                market_name, timeframe_name, analysis["signal"],
                analysis["entry_price"], analysis["target_1"],
                analysis["target_2"], analysis["stop_loss"], current_price
            )
        except Exception:
            logger.exception("Could not save AI signal history.")

    return {
        "app": "NIFTY AI PRO",
        "version": "8.3.0",
        "status": "success",
        "market": market_name,
        "timeframe": timeframe_name,
        "mode": "PAPER_ANALYSIS",
        "live_data": True,
        "last_price": current_price,
        "candle_count": len(candles),
        "indicators": indicators,
        "analysis": analysis,
        "signal": analysis["signal"],
        "entry_price": analysis["entry_price"],
        "target_1": analysis["target_1"],
        "target_2": analysis["target_2"],
        "stop_loss": analysis["stop_loss"],
        "signal_history_id": saved_id,
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


# ---------------- SIGNAL HISTORY ----------------

@app.get("/signal-history")
def signal_history(
    market: str = Query(default=None),
    limit: int = Query(default=50, ge=1, le=200)
):
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                if market:
                    market_name = clean_text(market).upper()
                    if market_name not in INSTRUMENTS:
                        raise HTTPException(status_code=400, detail="Unsupported market.")
                    cur.execute("""
                        SELECT id, market, timeframe, signal_type,
                               entry_price, target_1, target_2,
                               stop_loss, current_price, created_at
                        FROM ai_signal_history
                        WHERE market = %s
                        ORDER BY created_at DESC
                        LIMIT %s
                    """, (market_name, limit))
                else:
                    cur.execute("""
                        SELECT id, market, timeframe, signal_type,
                               entry_price, target_1, target_2,
                               stop_loss, current_price, created_at
                        FROM ai_signal_history
                        ORDER BY created_at DESC
                        LIMIT %s
                    """, (limit,))
                rows = cur.fetchall()

        history = []
        for row in rows:
            history.append({
                "id": row[0],
                "market": row[1],
                "timeframe": row[2],
                "signal": row[3],
                "entry_price": row[4],
                "target_1": row[5],
                "target_2": row[6],
                "stop_loss": row[7],
                "current_price": row[8],
                "timestamp": row[9].isoformat() if row[9] else None
            })
        return {"status": "success", "count": len(history), "history": history}
    except HTTPException:
        raise
    except Exception as error:
        logger.exception("Signal history request failed.")
        raise HTTPException(
            status_code=503,
            detail={
                "message": "Could not read signal history.",
                "error_type": type(error).__name__
            }
        )


# ---------------- INDICATOR CONFIGURATION ----------------

@app.get("/indicators")
def indicators():
    return {
        "engine": "MULTI_INDICATOR_RULE_BASED",
        "indicator_groups_used": 9,
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "indicators": INDICATOR_CONFIG,
        "calculation_endpoint": "/indicators/calculate",
        "live_candle_endpoint": "/candles/{market}/{timeframe}",
        "market_analysis_endpoint": "/market-analysis/{market}/{timeframe}",
        "signal_endpoint": "/signals/{market}/{timeframe}",
        "status": "READY_FOR_CANDLE_DATA"
    }


@app.post("/indicators/calculate")
def indicator_calculation(request: CandleRequest):
    market, timeframe = validate_market_timeframe(request.market, request.timeframe)
    candles = request.candles

    if len(candles) < 2:
        raise HTTPException(status_code=400, detail="At least 2 candles are required.")

    for candle in candles:
        if (
            candle.high < candle.low
            or candle.high < max(candle.open, candle.close)
            or candle.low > min(candle.open, candle.close)
            or candle.volume < 0
        ):
            raise HTTPException(status_code=400, detail="Invalid OHLCV candle values.")

    try:
        result = calculate_all_indicators(candles)
        signal_result = calculate_signal(result, candles, candles[-1].close)
        return {
            "status": "success",
            "market": market,
            "timeframe": timeframe,
            "mode": "PAPER_ANALYSIS",
            "data_source": "REQUEST_CANDLE_DATA",
            "indicators": result,
            "analysis": signal_result,
            "note": "Calculated only from the candles provided in this request.",
            "timestamp": datetime.now(timezone.utc).isoformat()
        }
    except ValueError as error:
        raise HTTPException(status_code=400, detail=str(error))
    except Exception:
        logger.exception("Indicator calculation failed.")
        raise HTTPException(status_code=500, detail="Indicator calculation failed.")
