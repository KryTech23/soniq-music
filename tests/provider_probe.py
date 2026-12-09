#!/usr/bin/env python3
"""Nonblocking, read-only reachability check of public provider APIs."""
import json
import urllib.parse
import urllib.request
import time

checks = [
    ("Radio Browser", "https://de1.api.radio-browser.info/json/stations/topvote/2", "array"),
    ("Audius", "https://discoveryprovider.audius.co/v1/tracks/search?" +
     urllib.parse.urlencode({"query": "jazz", "app_name": "SONIQ"}), "audius"),
    ("Internet Archive", "https://archive.org/advancedsearch.php?" +
     urllib.parse.urlencode({"q": "mediatype:audio AND licenseurl:*publicdomain* AND jazz",
         "fl[]": "identifier", "rows": "2", "output": "json"}), "archive"),
]

for name, url, kind in checks:
    start = time.monotonic()
    try:
        req = urllib.request.Request(url, headers={
            "User-Agent": "SONIQ-Android/0.8 (+https://github.com/KryTech23/soniq-music)",
            "Accept": "application/json",
        })
        with urllib.request.urlopen(req, timeout=12) as response:
            code = response.status
            data = json.load(response)
        if kind == "array":
            count = len(data)
        elif kind == "audius":
            count = len(data.get("data", []))
        else:
            count = len(data.get("response", {}).get("docs", []))
        print(f"{name}: HTTP {code}, {count} search entries, {time.monotonic()-start:.1f}s")
    except Exception as error:
        print(f"{name}: unavailable during CI probe ({type(error).__name__}: {error})")
print("These probes do not verify Android playback or music licensing.")
