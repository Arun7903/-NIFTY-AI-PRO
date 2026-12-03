
import os
import json
import logging
import unicodedata
from datetime import datetime, timezone
from urllib.parse import quote
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

import psycopg
from fastapi import FastAPI, HTTPException, Query

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("nifty-ai-pro")

app = FastAPI(
    title="NIFTY AI PRO",
    description="AI Market Data and Paper Analysis Assistant",
    version="7.0.0"
)

INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}

TIMEFRAMES = ["5 MIN", "15 MIN"]


# ---------------- DATABASE CONNECTION ----------------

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
        logger.info("PostgreSQL database initialized successfully.")

    except Exception:
        logger.exception("PostgreSQL initialization failed.")


@app.on_event("startup")
def startup_event():
    initialize_database()


# ---------------- COMMON FUNCTIONS ----------------

def clean_text(value):
    value = unicodedata.normalize("NFKC", str(value))
    return "".join(
        char for char in value
        if unicodedata.category(char) != "Cf"
    ).strip()


# ---------------- SAVE AI SIGNAL ----------------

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
    market = clean_text(market).upper()
    timeframe = clean_text(timeframe).upper()
    signal_type = clean_text(signal_type).upper()

    if market not in INSTRUMENTS:
        raise ValueError("Unsupported market.")

    if timeframe not in TIMEFRAMES:
        raise ValueError("Unsupported timeframe.")

    if signal_type not in ["BUY", "SELL", "HOLD"]:
        raise ValueError("Invalid signal type.")

    with get_db_connection() as conn:
        with conn.cursor() as cur:
            cur.execute("""
                INSERT INTO ai_signal_history (
                    market,
                    timeframe,
                    signal_type,
                    entry_price,
                    target_1,
                    target_2,
                    stop_loss,
                    current_price,
                    source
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

            result = cur.fetchone()
            return result[0]


# ---------------- UPSTOX LIVE QUOTE ----------------

def fetch_upstox_quote(market):

    token = os.getenv("UPSTOX_ACCESS_TOKEN", "").strip()

    if not token:
        raise HTTPException(
            status_code=503,
            detail="UPSTOX_ACCESS_TOKEN is missing in Render."
        )

    market_name = clean_text(market).upper()

    if market_name not in INSTRUMENTS:
        raise HTTPException(
            status_code=400,
            detail="Unsupported market. Use NIFTY 50 or BANK NIFTY."
        )

    instrument_key = INSTRUMENTS[market_name]

    api_url = (
        "https://api.upstox.com/v3/market-quote/quotes"
        "?instrument_key=" + quote(instrument_key, safe="")
    )

    request = Request(
        api_url,
        headers={
            "Accept": "application/json",
            "Authorization": "Bearer " + token
        },
        method="GET"
    )

    try:
        with urlopen(request, timeout=20) as response:
            response_text = response.read().decode("utf-8")
            result = json.loads(response_text)

    except HTTPError as error:
        error_body = error.read().decode(
            "utf-8", errors="replace"
        )

        try:
            upstream_error = json.loads(error_body)
        except Exception:
            upstream_error = error_body[:1200]

        if error.code == 401:
            message = "Authentication failed. Check access token."
        elif error.code == 403:
            message = "Upstox or its security provider denied access."
        elif error.code == 429:
            message = "Upstox rate limit reached."
        else:
            message = "Upstox API returned an HTTP error."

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

    data = result.get("data") or {}
    response_key = instrument_key.replace("|", ":")
    quote_data = data.get(response_key)

    if not quote_data and len(data) == 1:
        quote_data = next(iter(data.values()))

    if not quote_data:
        raise HTTPException(
            status_code=502,
            detail="Quote not found in Upstox response."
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


# ---------------- BASIC ENDPOINTS ----------------

@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "version": "7.0.0",
        "status": "running"
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "version": "7.0.0",
        "timestamp": datetime.now(timezone.utc).isoformat()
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


# ---------------- MARKET AND SIGNAL ENDPOINTS ----------------

@app.get("/signals")
def signals():
    return {
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "mode": "PAPER_ANALYSIS",
        "live_data": False,
        "engine": "RSI_EMA_ANALYSIS",
        "message": "Backend ready. Check market-data for live quotes."
    }


@app.get("/market-data/{market}")
def market_data(market: str):
    result = fetch_upstox_quote(market)

    return {
        "app": "NIFTY AI PRO",
        "version": "7.0.0",
        "status": "success",
        "data": result
    }


@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):

    market_name = clean_text(market).upper()
    timeframe_name = clean_text(timeframe).upper()

    if timeframe_name not in TIMEFRAMES:
        raise HTTPException(
            status_code=400,
            detail="Use 5 MIN or 15 MIN timeframe."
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
            "Live quote received. Historical candles and "
            "indicator confirmation are required for AI analysis."
        ),
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


# ---------------- AI SIGNAL HISTORY ----------------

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


# ---------------- INDICATORS ----------------

@app.get("/indicators")
def indicators():
    return {
        "engine": "RSI_EMA_ANALYSIS",
        "rsi_period": 14,
        "ema_periods": [9, 21],
        "status": "WAITING_FOR_CANDLE_DATA",
        "message": (
            "Historical candle data is required "
            "for indicator calculations."
        )
    }
