#!/usr/bin/env python3
"""Best-effort diagnostic of an NSE public website endpoint.

This is NOT a licensed or supported market-data API. Do not use the output
for customer display or redistribution without written permission from NSE.
"""
import argparse
import csv
import json
import os
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import requests

BASE = "https://www.nseindia.com"
FIELDS = [
    "symbol", "identifier", "lastPrice", "open", "dayHigh", "dayLow",
    "previousClose", "change", "pChange", "totalTradedVolume",
    "totalTradedValue", "lastUpdateTime",
]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--index", default=os.getenv("NSE_INDEX", "NIFTY 50"))
    args = parser.parse_args()

    session = requests.Session()
    session.headers.update({
        "User-Agent": "Mozilla/5.0 (compatible; NIFTY-AI-PRO-diagnostic/1.0)",
        "Accept": "application/json, text/plain, */*",
        "Accept-Language": "en-US,en;q=0.9",
        "Referer": BASE + "/",
    })

    print(f"Starting one-off NSE website diagnostic for: {args.index}")
    home = session.get(BASE + "/", timeout=20)
    print(f"Homepage HTTP: {home.status_code}")
    home.raise_for_status()
    time.sleep(2)

    response = session.get(
        BASE + "/api/equity-stockIndices",
        params={"index": args.index},
        timeout=20,
    )
    print(f"Endpoint HTTP: {response.status_code}")
    response.raise_for_status()
    payload = response.json()

    rows = payload.get("data", []) if isinstance(payload, dict) else []
    if not isinstance(rows, list):
        rows = []
    rows = [row for row in rows if isinstance(row, dict)]
    fields = sorted({key for row in rows for key in row})
    summary = {
        "tested_at_utc": datetime.now(timezone.utc).isoformat(),
        "endpoint": BASE + "/api/equity-stockIndices",
        "index_requested": args.index,
        "http_status": response.status_code,
        "row_count": len(rows),
        "fields_found": fields,
        "market_fields_found": [field for field in FIELDS if field in fields],
        "has_ltp_field": "lastPrice" in fields,
        "has_ohlc_fields": all(k in fields for k in ("open", "dayHigh", "dayLow", "previousClose")),
        "disclaimer": "A successful response does not prove real-time status, accuracy, commercial rights, or redistribution permission.",
    }

    Path("nse_raw_response.json").write_text(
        json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8"
    )
    Path("nse_summary.json").write_text(
        json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8"
    )
    if rows:
        columns = sorted({key for row in rows for key in row})
        with open("nse_index_data.csv", "w", newline="", encoding="utf-8-sig") as f:
            writer = csv.DictWriter(f, fieldnames=columns, extrasaction="ignore")
            writer.writeheader()
            writer.writerows(rows)

    print(json.dumps(summary, indent=2, ensure_ascii=False))
    if not rows:
        print("No stock rows returned. Check raw JSON for response/schema changes.")
        return 2
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except requests.RequestException as exc:
        print(f"Request failed: {exc}", file=sys.stderr)
        raise SystemExit(3)
    except (ValueError, OSError) as exc:
        print(f"Diagnostic failed: {exc}", file=sys.stderr)
        raise SystemExit(4)
