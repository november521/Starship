"""Recheck raw samples and print nearest-rank batch times in microseconds."""
import csv
import math
import re
import statistics
import sys
from pathlib import Path


def read_sample(path):
    if not (path / "result.txt").read_text().startswith("PASS "):
        raise ValueError(f"Failed sample {path}")
    env = dict(row.split("=", 1) for row in (path / "environment.txt").read_text().splitlines())
    if any(env[k] != v for k, v in dict(hidden="true", view="6", simulation="5", resolution="1280x720").items()):
        raise ValueError(f"Unexpected client configuration {path}")
    subject = path / "subject.txt"
    engine, digest = subject.read_text().split() if subject.exists() else ("terrain", "-")
    if not (path / "result.txt").read_text().startswith(f"PASS {engine} conserved drops and verified 81920 "):
        raise ValueError(f"Invalid identity check {path}")
    rows = list(csv.DictReader((path / "queries.csv").read_text().splitlines()))
    if [int(r["sample"]) for r in rows] != list(range(160)) or not all(
            int(r["queries"]) == 512 and int(r["ns"]) > 0 for r in rows):
        raise ValueError(f"Invalid query timings {path}")
    values = sorted(int(r["ns"]) / 1000 for r in rows)
    log = (path / "cargo.txt").read_text()
    props = dict(re.findall(r"(\w+)=([.\-\d]+)", log))
    if int(props["worldBricks"]) != 128 or int(props["received"]) + int(props["loose"]) != 7:
        raise ValueError(f"Item conservation failed {path}")
    stats = [values[math.ceil(160 * q / 100) - 1] for q in [50, 95, 99, 100]]
    if stats[:2] != [float(props[k]) for k in ("medianUs", "p95Us")]:
        raise ValueError(f"Percentile mismatch {path}")
    return env, engine, digest, props, stats


def report(paths):
    groups = {}
    env = None
    print("sample engine sha256-prefix p50_us p95_us p99_us max_us contact")
    for path in paths:
        curr, engine, digest, props, stats = read_sample(path)
        if env is not None and curr != env:
            raise ValueError(f"Unmatched settings {set(env.items()) ^ set(curr.items())}")
        env = curr
        groups.setdefault((engine, digest), []).append(stats)
        print(path.name, engine, digest[:8], *(round(t, 3) for t in stats), "hopper=" + props["received"],
              "ticks=" + props["hopperAfterTicks"], "ice=" + props["iceRatiosMatched"], "fall=" + props["dropHeight"])
    print("median-of-runs engine sha256-prefix runs p50_us p95_us p99_us max_us")
    for (engine, digest), rows in groups.items():
        print("all", engine, digest[:8], len(rows), *(round(statistics.median(col), 3) for col in zip(*rows)))


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Pass sample directories in launch order")
    report([Path(name) for name in sys.argv[1:]])
