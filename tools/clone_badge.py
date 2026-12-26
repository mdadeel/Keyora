"""Turns GitHub's 14-day clone traffic into an all-time badge.

GitHub forgets clone counts after two weeks, so each day's count is kept in a history file.
Usage: python clone_badge.py traffic.json history.json badge.json
"""
import json
import sys
from pathlib import Path


def merge(history: dict, traffic: dict) -> dict:
    """The newest number for a day wins: today's count is still growing when it is first read."""
    return dict(sorted({**history, **{c["timestamp"][:10]: c["count"] for c in traffic["clones"]}}.items()))


if __name__ == "__main__":
    traffic, history, badge = map(Path, sys.argv[1:4])
    days = merge(json.loads(history.read_text()) if history.exists() else {}, json.loads(traffic.read_text()))
    history.write_text(json.dumps(days, indent=1) + "\n")
    badge.write_text(json.dumps({"schemaVersion": 1, "label": "clones", "message": f"{sum(days.values()):,}", "color": "blue"}) + "\n")
