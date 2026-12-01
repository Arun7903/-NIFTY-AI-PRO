
from fastapi import FastAPI
from datetime import datetime

app = FastAPI(
    title="NIFTY AI PRO",
    description="Professional AI Trading Signal Assistant",
    version="1.0.0"
)

@app.get("/")
def home():
    return {
        "app": "NIFTY AI PRO",
        "status": "Running",
        "message": "AI Trading Assistant Ready"
    }

@app.get("/health")
def health():
    return {
        "status": "healthy",
        "time": datetime.now().isoformat()
    }

@app.get("/signals")
def signals():
    return {
        "market": ["NIFTY 50", "BANK NIFTY"],
        "signals": ["BUY", "SELL", "HOLD"],
        "mode": "PAPER_TRADING",
        "status": "Demo - Live data not connected"
    }
