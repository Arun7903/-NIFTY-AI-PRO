#!/usr/bin/env python3
"""Best-effort diagnostic of an NSE public website endpoint.

This is NOT a licensed or supported market-data API. Do not use output for
customer display or redistribution without written permission from NSE.
The script does not attempt to bypass access controls or anti-bot measures.
"""
import argparse
import csv
import json
import os
import time
from datetime import datetime, timezone
from pathlib import Path

import requests

BASE = "https://www.nseindia.com"
ENDPOINT = BASE + "/api/equity-stockIndices"
FIELDS = [
    "symbol", "identifier", "lastPrice", "open", "dayHigh", "dayLow",
    "previousClose", "change", "pChange", "totalTradedVolume",
    "totalTradedValue", "lastUpdateTime",
]

def write_json(path, value):
    Path(path).write_text(json.dumps(value, indent=2, ensure_ascii=False), encoding="utf-8")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--index", default=os.getenv("NSE_INDEX", "NIFTY 50"))
    args = parser.parse_args()

    summary = {
        "tested_at_utc": datetime.now(timezone.utc).isoformat(),
        "endpoint": ENDPOINT,
        "index_requested": args.index,
        "diagnostic_status": "started",
        "homepage_http_status": None,
        "endpoint_http_status": None,
        "row_count": 0,
        "fields_found": [],
        "market_fields_found": [],
        "has_ltp_field": False,
        "has_ohlc_fields": False,
        "error": None,
        "disclaimer": "A successful response does not prove real-time status, accuracy, commercial rights, or redistribution permission.",
    }
    raw = {"homepage": None, "endpoint": None}

    session = requests.Session()
    session.headers.update({
        "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
        "Accept": "application/json, text/plain, */*",
        "Accept-Language": "en-US,en;q=0.9",
        "Referer": BASE + "/",
    })

    print(f"Starting one-off NSE website diagnostic for: {args.index}")
    try:
        home = session.get(BASE + "/", timeout=20)
        summary["homepage_http_status"] = home.status_code
        raw["homepage"] = {
            "status_code": home.status_code,
            "final_url": home.url,
            "content_type": home.headers.get("Content-Type"),
            "server": home.headers.get("Server"),
            "body_excerpt": home.text[:1500],
        }
        print(f"Homepage HTTP: {home.status_code}")

        # Do not try to work around a denial or anti-bot response.
        if home.status_code in (401, 403, 429):
            summary["diagnostic_status"] = "blocked_at_homepage"
            summary["error"] = f"NSE homepage denied the request (HTTP {home.status_code}); endpoint was not called."
        elif not home.ok:
            summary["diagnostic_status"] = "homepage_http_error"
            summary["error"] = f"NSE homepage returned HTTP {home.status_code}; endpoint was not called."
        else:
            time.sleep(2)
            response = session.get(ENDPOINT, params={"index": args.index}, timeout=20)
            summary["endpoint_http_status"] = response.status_code
            print(f"Endpoint HTTP: {response.status_code}")
            raw["endpoint"] = {
                "status_code": response.status_code,
                "final_url": response.url,
                "content_type": response.headers.get("Content-Type"),
                "body_excerpt": response.text[:3000],
            }
            if response.ok:
                try:
                    payload = response.json()
                except ValueError:
                    summary["diagnostic_status"] = "endpoint_non_json"
                    summary["error"] = "Endpoint response was not valid JSON."
                else:
                    raw["endpoint"]["json"] = payload
                    rows = payload.get("data", []) if isinstance(payload, dict) else []
                    if not isinstance(rows, list):
                        rows = []
                    rows = [row for row in rows if isinstance(row, dict)]
                    fields = sorted({key for row in rows for key in row})
                    summary.update({
                        "diagnostic_status": "success" if rows else "no_rows",
                        "row_count": len(rows),
                        "fields_found": fields,
                        "market_fields_found": [field for field in FIELDS if field in fields],
                        "has_ltp_field": "lastPrice" in fields,
                        "has_ohlc_fields": all(k in fields for k in ("open", "dayHigh", "dayLow", "previousClose")),
                    })
                    if rows:
                        columns = sorted({key for row in rows for key in row})
                        with open("nse_index_data.csv", "w", newline="", encoding="utf-8-sig") as f:
                            writer = csv.DictWriter(f, fieldnames=columns, extrasaction="ignore")
                            writer.writeheader()
                            writer.writerows(rows)
            else:
                summary["diagnostic_status"] = "endpoint_http_error"
                summary["error"] = f"Endpoint returned HTTP {response.status_code}."
    except requests.RequestException as exc:
        summary["diagnostic_status"] = "network_error"
        summary["error"] = str(exc)

    write_json("nse_summary.json", summary)
    write_json("nse_raw_response.json", raw)
    print(json.dumps(summary, indent=2, ensure_ascii=False))
    # A blocked response is still a completed diagnostic; preserve artifacts.
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
