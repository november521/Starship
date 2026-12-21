"""Paired CPU submission and CPU-observed GL completion times for a one-cell re-upload."""
import csv
import math
import re
import statistics
import sys
from pathlib import Path


def check(condition, message):
    if not condition:
        raise ValueError(message)


def read(path):
    config = (path / "environment.txt").read_text()
    subject = (path / "subject.txt").read_text().strip()
    check(re.fullmatch("starship [0-9a-f]{64}", subject), f"{path}: subject")
    check((path / "result.txt").read_text().strip() == "PASS starship material pairs=200", f"{path}: incomplete")
    info = (path / "timing.txt").read_text().strip()
    check(info in ["warm=64 measured=200 reverse=true", "warm=64 measured=200 reverse=false"], f"{path}: run")
    reverse = info.endswith("true")
    with (path / "material.csv").open(newline="") as f:
        data = list(csv.DictReader(f))
    check(len(data) == (200 + 64) * 2, f"{path}: samples")
    pairs = []
    for i in range(-64, 200):
        group = {}
        for order in (1, 2):
            row = data[(i + 64) * 2 + order - 1]
            check(int(row["iteration"]) == i and int(row["order"]) == order, f"{path}: index")
            check(row["block"] == ("blue" if i % 2 == 0 else "quartz"), f"{path}: state")
            first_patch = (i % 4 in (0, 3)) != reverse
            patch = first_patch == (order == 1)
            check(row["mode"] == ("patch" if patch else "page"), f"{path}: incorrect order")
            size, count = int(row["bytes"]), int(row["visits"])
            check((size, count) == (144, 0) if patch else (size > 144 and count > 1), f"{path}: workload")
            cpu, complete = int(row["submit_ns"]), int(row["fenced_ns"])
            check(0 < cpu <= complete, f"{path}: timer")
            group[row["mode"]] = (cpu, complete, order, size, count)
        if i >= 0:
            pairs.append(group)
    check(len({p["page"][3:] for p in pairs}) == 1, f"{path}: page changed")
    return config, subject, reverse, pairs


def quantile(data, q):
    return sorted(data)[math.ceil(q * len(data)) - 1] / 1000


def summary(label, pairs):
    for j, metric in enumerate(("submit", "fenced")):
        a = [row["patch"][j] for row in pairs]
        b = [row["page"][j] for row in pairs]
        wins = sum(x < y for x, y in zip(a, b))
        ratios = [y / x for x, y in zip(a, b)]
        values = " ".join(f"{key}_us=" + "/".join(f"{quantile(seq, q):.3f}" for q in (.50, .95, .99))
                          for key, seq in [("patch", a), ("page", b)])
        print(label, metric, f"pairs={len(a)}", values, f"median_ratio={statistics.median(ratios):.3f}",
              f"patch_lower={wins}/{len(a)}")


def report(paths):
    samples = [read(p) for p in paths]
    check(len(samples) == 2 and {r[2] for r in samples} == {True, False}, "Need two opposite orders")
    check(samples[0][:2] == samples[1][:2], "Different environment or client")
    pairs = []
    for p, row in zip(paths, samples):
        summary(p.name, row[3])
        pairs.extend(row[3])
    check(len({p["page"][3:] for p in pairs}) == 1, "Different page work between runs")
    summary("all", pairs)
    for first in ["page", "patch"]:
        summary(first + "_first", [p for p in pairs if p[first][2] == 1])
    print("PASS", len(pairs), "pairs, patch=144 bytes page=%d bytes visits=%d" % pairs[0]["page"][3:])


if __name__ == "__main__":
    report([Path(arg) for arg in sys.argv[1:]])
