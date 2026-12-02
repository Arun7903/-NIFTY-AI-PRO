
from fastapi import FastAPI
from datetime import datetime, timezone

app = FastAPI(
    title="NIFTY AI PRO",
    description="Professional AI Trading Signal Assistant",
    version="3.0.0"
)

MARKETS = ["NIFTY 50", "BANK NIFTY"]
TIMEFRAMES = ["5 MIN", "15 MIN"]

@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "status": "running",
        "version": "3.0.0"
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
        "engine": "TECHNICAL_SIGNAL_ENGINE",
        "message": "Signal engine ready"
    }

@app.get("/signals/{market}/{timeframe}")
def market_signal(market: str, timeframe: str):

    market = market.upper()
    timeframe = timeframe.upper()

    if market not in MARKETS:
        return {"error": "Unsupported market"}

    if timeframe not in TIMEFRAMES:
        return {"error": "Unsupported timeframe"}

    return {
        "market": market,
        "timeframe": timeframe,
        "signal": "HOLD",
        "entry": None,
        "target": None,
        "stop_loss": None,
        "mode": "PAPER_TRADING",
        "live_data": False,
        "reason": "Live market data not connected",
        "timestamp": datetime.now(timezone.utc).isoformat()
    }
