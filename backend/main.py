

from fastapi import FastAPI, Query, HTTPException
from datetime import datetime, timezone

app = FastAPI(
    title="NIFTY AI PRO",
    description="Technical Analysis Engine",
    version="4.0.0"
)

MARKETS = ["NIFTY 50", "BANK NIFTY"]
TIMEFRAMES = ["5 MIN", "15 MIN"]


def calculate_ema(values, period):
    if len(values) < period:
        raise ValueError("Not enough data")

    ema = sum(values[:period]) / period

    multiplier = 2 / (period + 1)

    for price in values[period:]:
        ema = (price - ema) * multiplier + ema

    return ema


def calculate_rsi(values, period=14):
    if len(values) <= period:
        raise ValueError("Not enough data for RSI")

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
        return 100.0

    rs = avg_gain / avg_loss

    return 100 - (100 / (1 + rs))


@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "status": "running",
        "version": "4.0.0"
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }


@app.get("/signals")
def signals():
    return {
        "markets": MARKETS,
        "timeframes": TIMEFRAMES,
        "available_signals": ["BUY", "SELL", "HOLD"],
        "mode": "PAPER_TRADING",
        "live_data": False,
        "engine": "RSI_EMA_ANALYSIS"
    }


@app.get("/indicators")
def indicators(closes: str = Query(...)):
    try:
        values = [
            float(x.strip())
            for x in closes.split(",")
        ]

        if len(values) < 21:
            raise ValueError("At least 21 closing prices required")

        if any(x <= 0 for x in values):
            raise ValueError("Prices must be positive")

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
            "timestamp": datetime.now(timezone.utc).isoformat()
        }

    except ValueError as error:
        raise HTTPException(status_code=400, detail=str(error))
