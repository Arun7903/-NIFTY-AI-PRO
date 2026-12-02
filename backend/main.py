
import os
import json
import unicodedata
from datetime import datetime, timezone
from urllib.parse import quote
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

from fastapi import FastAPI, HTTPException

app = FastAPI(
    title="NIFTY AI PRO",
    description="Read-only AI Market Data Assistant",
    version="6.0.2"
)

INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}

TIMEFRAMES = ["5 MIN", "15 MIN"]


def clean_text(value):
    value = unicodedata.normalize("NFKC", str(value))
    return "".join(
        char for char in value
        if unicodedata.category(char) != "Cf"
    ).strip()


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
            message = "Upstox permission denied."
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

    except Exception as error:
        raise HTTPException(
            status_code=502,
            detail={
                "message": "Unexpected Upstox response error.",
                "error_type": type(error).__name__
            }
        )

    data = result.get("data") or {}

    response_key = instrument_key.replace("|", ":")

    quote_data = data.get(response_key)

    if not quote_data and len(data) == 1:
        quote_data = next(iter(data.values()))

    if not quote_data:
        raise HTTPException(
            status_code=502,
            detail={
                "message": "Quote not found.",
                "upstox_response": result
            }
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


@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "version": "6.0.2",
        "status": "running"
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "version": "6.0.2",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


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
        "version": "6.0.2",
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
        "message": (
            "Live quote received. RSI and EMA analysis "
            "requires historical candle data."
        ),
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/indicators")
def indicators():
    return {
        "engine": "RSI_EMA_ANALYSIS",
        "rsi_period": 14,
        "ema_periods": [9, 21],
        "status": "WAITING_FOR_CANDLE_DATA",
        "message": "Historical candle data is required for indicator calculations."
    }
