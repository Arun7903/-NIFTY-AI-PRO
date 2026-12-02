
from fastapi import FastAPI, Query, HTTPException
from datetime import datetime, timezone
from typing import List

app = FastAPI(
    title="NIFTY AI PRO",
    description="Professional Technical Analysis Engine",
    version="5.0.0"
)

MARKETS = ["NIFTY 50", "BANK NIFTY"]
TIMEFRAMES = ["5 MIN", "15 MIN"]
SIGNALS = ["BUY", "SELL", "HOLD"]


def current_time():
    return datetime.now(timezone.utc).isoformat()


def calculate_ema(values: List[float], period: int):
    if len(values) < period:
        raise ValueError(
            f"At least {period} prices required for EMA"
        )

    ema = sum(values[:period]) / period
    multiplier = 2 / (period + 1)

    for price in values[period:]:
        ema = (price - ema) * multiplier + ema

    return ema


def calculate_rsi(values: List[float], period=14):
    if len(values) <= period:
        raise ValueError(
            f"At least {period + 1} prices required for RSI"
        )

    changes = [
        values[i] - values[i - 1]
        for i in range(1, len(values))
    ]

    gains = [max(change, 0) for change in changes]
    losses = [max(-change, 0) for change in changes]

    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period

    for i in range(period, len(changes)):
        avg_gain = (
            avg_gain * (period - 1) + gains[i]
        ) / period

        avg_loss = (
            avg_loss * (period - 1) + losses[i]
        ) / period

    if avg_loss == 0:
        return 100.0 if avg_gain > 0 else 50.0

    rs = avg_gain / avg_loss
    return 100 - (100 / (1 + rs))


@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "status": "running",
        "version": "5.0.0",
        "message": "Backend is operational"
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "timestamp": current_time()
    }


@app.get("/signals")
def signals():
    return {
        "markets": MARKETS,
        "timeframes": TIMEFRAMES,
        "available_signals": SIGNALS,
        "mode": "PAPER_TRADING",
        "live_data": False,
        "engine": "RSI_EMA_ANALYSIS",
        "message": "Signal engine ready for market data",
        "timestamp": current_time()
    }


@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):
    selected_market = market.upper().replace("_", " ")
    selected_timeframe = timeframe.upper().replace("_", " ")

    valid_markets = {
        "NIFTY 50": "NIFTY 50",
        "BANK NIFTY": "BANK NIFTY"
    }

    valid_timeframes = {
        "5 MIN": "5 MIN",
        "15 MIN": "15 MIN"
    }

    if selected_market not in valid_markets:
        raise HTTPException(
            status_code=404,
            detail="Unsupported market"
        )

    if selected_timeframe not in valid_timeframes:
        raise HTTPException(
            status_code=404,
            detail="Unsupported timeframe"
        )

    return {
        "market": valid_markets[selected_market],
        "timeframe": valid_timeframes[selected_timeframe],
        "signal": "HOLD",
        "mode": "PAPER_TRADING",
        "live_data": False,
        "message": "Waiting for verified market data",
        "timestamp": current_time()
    }


@app.get("/indicators")
def indicators(closes: str = Query(...)):
    try:
        values = [
            float(value.strip())
            for value in closes.split(",")
        ]

        if len(values) < 21:
            raise ValueError(
                "At least 21 closing prices required"
            )

        if any(value <= 0 for value in values):
            raise ValueError(
                "All prices must be positive"
            )

        ema9 = calculate_ema(values, 9)
        ema21 = calculate_ema(values, 21)
        rsi14 = calculate_rsi(values, 14)

        if ema9 > ema21:
            trend = "EMA9_ABOVE_EMA21"
        elif ema9 < ema21:
            trend = "EMA9_BELOW_EMA21"
        else:
            trend = "EMA9_EQUALS_EMA21"

        if rsi14 >= 70:
            rsi_zone = "UPPER_MOMENTUM_ZONE"
        elif rsi14 <= 30:
            rsi_zone = "LOWER_MOMENTUM_ZONE"
        else:
            rsi_zone = "MIDDLE_MOMENTUM_ZONE"

        return {
            "last_price": values[-1],
            "EMA_9": round(ema9, 2),
            "EMA_21": round(ema21, 2),
            "RSI_14": round(rsi14, 2),
            "trend": trend,
            "rsi_zone": rsi_zone,
            "mode": "EDUCATIONAL_PAPER_ANALYSIS",
            "live_data": False,
            "timestamp": current_time()
        }

    except ValueError as error:
        raise HTTPException(
            status_code=400,
            detail=str(error)
        )
