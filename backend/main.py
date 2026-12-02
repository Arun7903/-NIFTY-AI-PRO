
import os
import json
from datetime import datetime, timezone
from urllib.parse import quote
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

from fastapi import FastAPI, HTTPException

app = FastAPI(
    title="NIFTY AI PRO",
    description="Read-only AI Market Data Assistant",
    version="6.0.0"
)

INSTRUMENTS = {
    "NIFTY 50": "NSE_INDEX|Nifty 50",
    "BANK NIFTY": "NSE_INDEX|Nifty Bank"
}

TIMEFRAMES = ["5 MIN", "15 MIN"]


def fetch_upstox_quote(market):
    token = os.getenv("UPSTOX_ACCESS_TOKEN")

    if not token:
        raise HTTPException(
            status_code=503,
            detail="UPSTOX_ACCESS_TOKEN is missing in Render Environment Variables"
        )

    market_name = market.strip().upper()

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
            "Content-Type": "application/json",
            "Authorization": "Bearer " + token
        },
        method="GET"
    )

    try:
        with urlopen(request, timeout=15) as response:
            result = json.loads(response.read().decode("utf-8"))

    except HTTPError as error:
        if error.code == 401:
            message = "Upstox returned 401. Access token is invalid or expired."
        elif error.code == 403:
            message = "Upstox returned 403. Check API permissions."
        elif error.code == 429:
            message = "Upstox rate limit reached. Try again later."
        else:
            message = "Upstox API returned HTTP " + str(error.code)

        raise HTTPException(
            status_code=error.code,
            detail=message
        )

    except URLError:
        raise HTTPException(
            status_code=502,
            detail="Could not connect to Upstox API."
        )

    except Exception:
        raise HTTPException(
            status_code=502,
            detail="Could not read Upstox response."
        )

    data = result.get("data", {})
    response_key = instrument_key.replace("|", ":")

    quote_data = data.get(response_key)

    if not quote_data:
        raise HTTPException(
            status_code=502,
            detail="Upstox did not return the requested instrument."
        )

    ohlc = quote_data.get("ohlc") or {}

    return {
        "market": market_name,
        "instrument_key": instrument_key,
        "last_price": quote_data.get("last_price"),
        "open": ohlc.get("open"),
        "high": ohlc.get("high"),
        "low": ohlc.get("low"),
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
        "version": "6.0.0",
        "status": "running"
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "version": "6.0.0",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/signals")
def signals():
    return {
        "markets": list(INSTRUMENTS.keys()),
        "timeframes": TIMEFRAMES,
        "available_signals": ["BUY", "SELL", "HOLD"],
        "mode": "PAPER_TRADING",
        "live_data": False,
        "engine": "RSI_EMA_ANALYSIS",
        "message": "Backend ready. Check market-data endpoint for live quotes."
    }


@app.get("/market-data/{market}")
def market_data(market: str):
    quote_result = fetch_upstox_quote(market)

    return {
        "app": "NIFTY AI PRO",
        "version": "6.0.0",
        "status": "success",
        "data": quote_result
    }


@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):
    market_name = market.strip().upper()
    timeframe_name = timeframe.strip().upper()

    if timeframe_name not in TIMEFRAMES:
        raise HTTPException(
            status_code=400,
            detail="Use 5 MIN or 15 MIN timeframe."
        )

    quote_result = fetch_upstox_quote(market_name)

    return {
        "market": market_name,
        "timeframe": timeframe_name,
        "signal": "HOLD",
        "mode": "PAPER_TRADING",
        "live_data": True,
        "last_price": quote_result["last_price"],
        "message": (
            "Live quote received. A verified candle-history "
            "calculation is still required for RSI and EMA signals."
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
        "message": "Indicators require verified historical candle data."
    }
