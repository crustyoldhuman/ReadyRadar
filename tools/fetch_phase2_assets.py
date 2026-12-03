#!/usr/bin/env python3
"""Generates app/src/main/assets/nexrad_stations.json and fetches real N0B fixtures for Phase 2 JUnit tests."""

import datetime
import json
import pathlib
import urllib.request
from xml.etree import ElementTree

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
STATIONS_OUT = REPO_ROOT / "app" / "src" / "main" / "assets" / "nexrad_stations.json"
FIXTURES_DIR = REPO_ROOT / "app" / "src" / "test" / "resources" / "nexrad"

IEM_NEXRAD_GEOJSON = "https://mesonet.agron.iastate.edu/geojson/network/NEXRAD.geojson"
S3_BUCKET = "https://unidata-nexrad-level3.s3.amazonaws.com"
FIXTURE_SITES = ["MPX", "AMX", "JUA"]
USER_AGENT = "ReadyRadar-AssetBuilder/1.0"


def fetch_bytes(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=30) as resp:
        data: bytes = resp.read()
    return data


def build_station_registry() -> None:
    data = json.loads(fetch_bytes(IEM_NEXRAD_GEOJSON).decode("utf-8"))
    stations = []
    seen = set()

    for feat in data.get("features", []):
        props = feat.get("properties", {})
        coords = feat.get("geometry", {}).get("coordinates", [])
        if len(coords) < 2:
            continue
        raw_id = (props.get("sid") or feat.get("id") or "").strip().upper()
        if not raw_id:
            continue
        if len(raw_id) == 3:
            s3_id = raw_id
            state = (props.get("state") or "").strip().upper()
            prefix = "P" if state in {"AK", "HI", "GU"} else ("T" if state == "PR" else "K")
            icao = f"{prefix}{s3_id}"
        elif len(raw_id) == 4:
            icao = raw_id
            s3_id = raw_id[1:]
        else:
            continue

        if s3_id in seen:
            continue
        seen.add(s3_id)

        lon, lat = float(coords[0]), float(coords[1])
        name = (props.get("sname") or s3_id).strip()
        state = (props.get("state") or "").strip()
        display_name = f"{name}, {state}" if state and state not in name else name
        elev_m = int(round(float(props.get("elevation") or 0)))

        stations.append({
            "icao": icao,
            "s3Id": s3_id,
            "name": display_name,
            "lat": round(lat, 5),
            "lon": round(lon, 5),
            "elevationM": elev_m,
        })

    stations.sort(key=lambda s: s["icao"])
    STATIONS_OUT.parent.mkdir(parents=True, exist_ok=True)
    STATIONS_OUT.write_text(json.dumps(stations, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(stations)} stations to {STATIONS_OUT}")


def fetch_n0b_fixtures() -> None:
    FIXTURES_DIR.mkdir(parents=True, exist_ok=True)
    now = datetime.datetime.now(datetime.timezone.utc)

    for s3_id in FIXTURE_SITES:
        latest_key = None
        for hours_back in range(0, 6):
            dt = now - datetime.timedelta(hours=hours_back)
            prefix = f"{s3_id}_N0B_{dt:%Y_%m_%d_%H}_"
            xml_bytes = fetch_bytes(f"{S3_BUCKET}/?list-type=2&prefix={prefix}")
            root = ElementTree.fromstring(xml_bytes)
            keys = [el.text.strip() for el in root.iter() if el.tag.endswith("Key") and el.text]
            if keys:
                latest_key = sorted(keys)[-1]
                break

        if not latest_key:
            print(f"WARNING: No recent N0B key found for {s3_id}")
            continue

        for old in FIXTURES_DIR.glob(f"{s3_id}_N0B_*"):
            old.unlink()

        payload = fetch_bytes(f"{S3_BUCKET}/{latest_key}")
        out_path = FIXTURES_DIR / latest_key
        out_path.write_bytes(payload)
        print(f"Saved {latest_key} ({len(payload)} bytes)")


if __name__ == "__main__":
    build_station_registry()
    fetch_n0b_fixtures()