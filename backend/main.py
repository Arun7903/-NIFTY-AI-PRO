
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


app = FastAPI(
    title="NIFTY AI PRO",
    description="AI Market Data, Historical Candles and Paper Analysis Assistant",
    version="8.1.0"
)


INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}

TIMEFRAMES = ["5 MIN", "15 MIN"]


INDICATOR_CONFIG = {
    "SMA": [20, 50],
    "EMA": [9, 21, 50, 200],
    "RSI": 14,
    "MACD": {
        "fast": 12,
        "slow": 26,
        "signal": 9
    },
    "BOLLINGER_BANDS": {
        "period": 20,
        "standard_deviations": 2
    },
    "VWAP": True,
    "SUPPORT_RESISTANCE": {"lookback": 20},
    "CANDLESTICK_PATTERNS": [
        "DOJI",
        "HAMMER",
        "BULLISH_ENGULFING",
        "BEARISH_ENGULFING"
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

    return psycopg.connect(
        database_url,
        connect_timeout=10
    )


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
        raise HTTPException(
            status_code=400,
            detail="Use NIFTY 50 or BANK NIFTY."
        )

    if timeframe not in TIMEFRAMES:
        raise HTTPException(
            status_code=400,
            detail="Use 5 MIN or 15 MIN."
        )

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
    market,
    timeframe,
    signal_type,
    entry_price=None,
    target_1=None,
    target_2=None,
    stop_loss=None,
    current_price=None
):

    market, timeframe = validate_market_timeframe(
        market, timeframe
    )

    signal_type = clean_text(signal_type).upper()

    if signal_type not in ["BUY", "SELL", "HOLD"]:
        raise ValueError("Invalid signal type.")

    with get_db_connection() as conn:
        with conn.cursor() as cur:

            cur.execute("""
                INSERT INTO ai_signal_history (
                    market, timeframe, signal_type,
                    entry_price, target_1, target_2,
                    stop_loss, current_price, source
                )
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, 'AI')
                RETURNING id
            """, (
                market,
                timeframe,
                signal_type,
                entry_price,
                target_1,
                target_2,
                stop_loss,
                current_price
            ))

            return cur.fetchone()[0]


# ---------------- UPSTOX API HEADERS ----------------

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
        "User-Agent": "NIFTY-AI-PRO/8.1.0"
    }


# ---------------- COMMON UPSTOX REQUEST ----------------

def upstox_get(api_url):

    request = Request(
        api_url,
        headers=upstox_headers(),
        method="GET"
    )

    try:

        with urlopen(request, timeout=25) as response:

            return json.loads(
                response.read().decode("utf-8")
            )

    except HTTPError as error:

        error_body = error.read().decode(
            "utf-8",
            errors="replace"
        )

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

        raise HTTPException(
            status_code=502,
            detail="Invalid JSON response from Upstox."
        )


# ---------------- UPSTOX LIVE QUOTE ----------------

def fetch_upstox_quote(market):

    market_name = clean_text(market).upper()

    if market_name not in INSTRUMENTS:
        raise HTTPException(
            status_code=400,
            detail="Unsupported market."
        )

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
        raise HTTPException(
            status_code=502,
            detail="Quote not found."
        )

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


# ---------------- UPSTOX HISTORICAL CANDLES V3 ----------------

def fetch_upstox_candles(market, timeframe):

    market, timeframe = validate_market_timeframe(
        market,
        timeframe
    )

    instrument_key = INSTRUMENTS[market]

    interval = "5" if timeframe == "5 MIN" else "15"

    today = datetime.now(
        ZoneInfo("Asia/Kolkata")
    ).date()

    from_date = today - timedelta(days=29)
    to_date = today

    encoded_key = quote(instrument_key, safe="")

    historical_url = (
        "https://api.upstox.com/v3/historical-candle/"
        + encoded_key
        + "/minutes/"
        + interval
        + "/"
        + to_date.isoformat()
        + "/"
        + from_date.isoformat()
    )

    intraday_url = (
        "https://api.upstox.com/v3/historical-candle/intraday/"
        + encoded_key
        + "/minutes/"
        + interval
    )

    historical_result = upstox_get(historical_url)

    intraday_result = upstox_get(intraday_url)

    merged = {}

    for response_data in [
        historical_result,
        intraday_result
    ]:

        candle_rows = (
            response_data.get("data", {}).get("candles", [])
        )

        for row in candle_rows:

            if not isinstance(row, list) or len(row) < 6:
                continue

            try:

                timestamp = str(row[0])

                candle = Candle(
                    timestamp=timestamp,
                    open=float(row[1]),
                    high=float(row[2]),
                    low=float(row[3]),
                    close=float(row[4]),
                    volume=float(row[5] or 0)
                )

                if (
                    candle.high < candle.low
                    or candle.high < max(
                        candle.open,
                        candle.close
                    )
                    or candle.low > min(
                        candle.open,
                        candle.close
                    )
                    or candle.volume < 0
                ):
                    continue

                merged[timestamp] = candle

            except (ValueError, TypeError, IndexError):
                continue

    candles = [
        merged[key]
        for key in sorted(merged)
    ]

    return candles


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

        current = (
            (value - current) * multiplier
        ) + current

        output.append(current)

    return output


def rsi(values, period=14):

    if len(values) <= period:
        return None

    changes = [
        values[i] - values[i - 1]
        for i in range(1, len(values))
    ]

    recent = changes[-period:]

    gains = [max(x, 0) for x in recent]
    losses = [abs(min(x, 0)) for x in recent]

    avg_gain = sum(gains) / period
    avg_loss = sum(losses) / period

    if avg_loss == 0:
        return 100.0 if avg_gain > 0 else 50.0

    rs = avg_gain / avg_loss

    return 100 - (100 / (1 + rs))


def macd(values):

    fast = ema_series(values, 12)
    slow = ema_series(values, 26)

    if not fast or not slow:
        return None

    macd_values = []

    for f, s in zip(fast, slow):

        if f is not None and s is not None:
            macd_values.append(f - s)

    signal_values = ema_series(macd_values, 9)

    if not macd_values or not signal_values:
        return None

    return {
        "macd": macd_values[-1],
        "signal": signal_values[-1],
        "histogram": (
            macd_values[-1] - signal_values[-1]
        )
    }


def bollinger_bands(values, period=20, deviations=2):

    if len(values) < period:
        return None

    recent = values[-period:]

    middle = sum(recent) / period

    variance = sum(
        (value - middle) ** 2
        for value in recent
    ) / period

    standard_deviation = math.sqrt(variance)

    return {
        "upper": middle + deviations * standard_deviation,
        "middle": middle,
        "lower": middle - deviations * standard_deviation
    }


def calculate_vwap(candles):

    total_volume = sum(c.volume for c in candles)

    if total_volume <= 0:
        return None

    weighted_total = sum(
        (
            (c.high + c.low + c.close) / 3
        ) * c.volume
        for c in candles
    )

    return weighted_total / total_volume


def support_resistance(candles, lookback=20):

    if len(candles) < lookback:
        return None

    recent = candles[-lookback:]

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

    patterns = []

    if candle_range <= 0:
        return patterns

    if body <= candle_range * 0.10:
        patterns.append("DOJI")

    lower_shadow = (
        min(current.open, current.close) - current.low
    )

    upper_shadow = (
        current.high - max(current.open, current.close)
    )

    if (
        lower_shadow >= body * 2
        and upper_shadow <= body
        and current.close > current.open
    ):
        patterns.append("HAMMER")

    if len(candles) >= 2:

        previous = candles[-2]

        previous_bearish = previous.close < previous.open
        previous_bullish = previous.close > previous.open

        current_bullish = current.close > current.open
        current_bearish = current.close < current.open

        if (
            previous_bearish
            and current_bullish
            and current.open <= previous.close
            and current.close >= previous.open
        ):
            patterns.append("BULLISH_ENGULFING")

        if (
            previous_bullish
            and current_bearish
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

    previous = candles[-lookback - 1:-1]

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

    closes = [c.close for c in candles]

    if not candles:
        raise ValueError("No candle data supplied.")

    result = {
        "candle_count": len(candles),
        "current_close": closes[-1],
        "SMA": {},
        "EMA": {},
        "RSI_14": rsi(closes, 14),
        "MACD": macd(closes),
        "BOLLINGER_BANDS": bollinger_bands(closes),
        "VWAP": calculate_vwap(candles),
        "SUPPORT_RESISTANCE": support_resistance(candles),
        "CANDLESTICK_PATTERNS": candlestick_patterns(candles),
        "BREAKOUT_BREAKDOWN": breakout_breakdown(candles)
    }

    for period in [20, 50]:

        result["SMA"][str(period)] = sma(
            closes,
            period
        )

    for period in [9, 21, 50, 200]:

        values = ema_series(closes, period)

        result["EMA"][str(period)] = (
            values[-1] if values else None
        )

    return result


# ---------------- BASIC ENDPOINTS ----------------

@app.get("/")
def home():

    return {
        "app": "NIFTY AI PRO",
        "version": "8.1.0",
        "status": "running"
    }


@app.get("/health")
def health():

    return {
        "status": "healthy",
        "version": "8.1.0",
        "timestamp": datetime.now(
            timezone.utc
        ).isoformat()
    }


@app.get("/db-health")
def db_health():

    try:

        with get_db_connection() as conn:

            with conn.cursor() as cur:

                cur.execute("SELECT 1")

                result = cur.fetchone()

        return {
            "database": "connected",
            "status": "healthy",
            "test": result[0]
        }

    except Exception as error:

        logger.exception("Database health check failed.")

        raise HTTPException(
            status_code=503,
            detail={
                "database": "not_connected",
                "error_type": type(error).__name__
            }
        )


# ---------------- MARKET AND SIGNALS ----------------

@app.get("/signals")
def signals():

    return {
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "mode": "PAPER_ANALYSIS",
        "live_data": True,
        "engine": "MULTI_INDICATOR_ANALYSIS",
        "indicators": list(INDICATOR_CONFIG.keys()),
        "message": "Live quote and candle APIs available."
    }


@app.get("/market-data/{market}")
def market_data(market: str):

    result = fetch_upstox_quote(market)

    return {
        "app": "NIFTY AI PRO",
        "version": "8.1.0",
        "status": "success",
        "data": result
    }


# ---------------- LIVE CANDLE API ----------------

@app.get("/candles/{market}/{timeframe}")
def market_candles(market: str, timeframe: str):

    market_name, timeframe_name = validate_market_timeframe(
        market,
        timeframe
    )

    candles = fetch_upstox_candles(
        market_name,
        timeframe_name
    )

    return {
        "app": "NIFTY AI PRO",
        "version": "8.1.0",
        "status": "success",
        "market": market_name,
        "timeframe": timeframe_name,
        "data_source": "UPSTOX_HISTORICAL_V3",
        "candle_count": len(candles),
        "candles": [
            candle.model_dump()
            for candle in candles
        ],
        "timestamp": datetime.now(
            timezone.utc
        ).isoformat()
    }


# ---------------- LIVE MARKET ANALYSIS ----------------

@app.get("/market-analysis/{market}/{timeframe}")
def market_analysis(market: str, timeframe: str):

    market_name, timeframe_name = validate_market_timeframe(
        market,
        timeframe
    )

    candles = fetch_upstox_candles(
        market_name,
        timeframe_name
    )

    if len(candles) < 35:

        raise HTTPException(
            status_code=422,
            detail={
                "message": "Not enough candles for full analysis.",
                "available_candles": len(candles),
                "minimum_required": 35
            }
        )

    result = calculate_all_indicators(candles)

    return {
        "app": "NIFTY AI PRO",
        "version": "8.1.0",
        "status": "success",
        "market": market_name,
        "timeframe": timeframe_name,
        "mode": "PAPER_ANALYSIS",
        "data_source": "UPSTOX_HISTORICAL_V3",
        "live_data": True,
        "candle_count": len(candles),
        "latest_candle": candles[-1].model_dump(),
        "indicators": result,
        "timestamp": datetime.now(
            timezone.utc
        ).isoformat()
    }


# ---------------- SIGNAL ENDPOINT ----------------

@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):

    market_name, timeframe_name = validate_market_timeframe(
        market,
        timeframe
    )

    quote_result = fetch_upstox_quote(market_name)

    return {
        "market": market_name,
        "timeframe": timeframe_name,
        "mode": "PAPER_ANALYSIS",
        "live_data": True,
        "last_price": quote_result["last_price"],
        "analysis_status": "WAITING_FOR_CANDLE_DATA",
        "signal": "HOLD",
        "message": (
            "Use market-analysis endpoint for candle-based "
            "indicator calculations. No automatic trading "
            "signal is generated by this endpoint."
        ),
        "timestamp": datetime.now(
            timezone.utc
        ).isoformat()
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

                        raise HTTPException(
                            status_code=400,
                            detail="Unsupported market."
                        )

                    cur.execute("""
                        SELECT id, market, timeframe, signal_type,
                               entry_price, target_1, target_2,
                               stop_loss, current_price, created_at
                        FROM ai_signal_history
                        WHERE market = %s
                        ORDER BY created_at DESC
                        LIMIT %s
                    """, (
                        market_name,
                        limit
                    ))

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
                "timestamp": (
                    row[9].isoformat() if row[9] else None
                )
            })

        return {
            "status": "success",
            "count": len(history),
            "history": history
        }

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
        "engine": "MULTI_INDICATOR_ANALYSIS",
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "indicators": INDICATOR_CONFIG,
        "calculation_endpoint": "/indicators/calculate",
        "live_candle_endpoint": "/candles/{market}/{timeframe}",
        "market_analysis_endpoint": "/market-analysis/{market}/{timeframe}",
        "status": "READY_FOR_LIVE_CANDLE_DATA",
        "message": (
            "Historical candle and indicator calculation "
            "endpoints are available."
        )
    }


# ---------------- MANUAL CANDLE INDICATOR CALCULATION ----------------

@app.post("/indicators/calculate")
def indicator_calculation(request: CandleRequest):

    market, timeframe = validate_market_timeframe(
        request.market,
        request.timeframe
    )

    candles = request.candles

    if len(candles) < 2:

        raise HTTPException(
            status_code=400,
            detail="At least 2 candles are required."
        )

    for candle in candles:

        if (
            candle.high < candle.low
            or candle.high < max(
                candle.open,
                candle.close
            )
            or candle.low > min(
                candle.open,
                candle.close
            )
            or candle.volume < 0
        ):

            raise HTTPException(
                status_code=400,
                detail="Invalid OHLCV candle values."
            )

    try:

        result = calculate_all_indicators(candles)

        return {
            "status": "success",
            "market": market,
            "timeframe": timeframe,
            "mode": "PAPER_ANALYSIS",
            "data_source": "REQUEST_CANDLE_DATA",
            "indicators": result,
            "note": (
                "Values are calculated only from the candles "
                "provided in this request."
            ),
            "timestamp": datetime.now(
                timezone.utc
            ).isoformat()
        }

    except ValueError as error:

        raise HTTPException(
            status_code=400,
            detail=str(error)
        )

    except Exception:

        logger.exception("Indicator calculation failed.")

        raise HTTPException(
            status_code=500,
            detail="Indicator calculation failed."
        )
