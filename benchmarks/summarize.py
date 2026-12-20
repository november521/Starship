"""Validate completed runs and report typical window percentiles. Python 3.10+, no packages."""
import argparse
import csv
import math
from pathlib import Path
from statistics import median

PHASES = ("static", "line", "rotate", "edit")
FIELDS = ("server_tick_ns", "frame_ns")
PERCENTILES = (50, 95, 99, 99.9, 100)


def read_window(path, expected):
    data = {field: [] for field in FIELDS}
    with path.open(newline="", encoding="ascii") as f:
        reader = csv.DictReader(f)
        if tuple(reader.fieldnames or ()) != FIELDS:
            raise ValueError(f"Incorrect columns in {path}")
        for row in reader:
            for key, values in data.items():
                if row[key]:
                    values.append(int(row[key]))
    if abs(len(data[FIELDS[0]]) - expected) > max(4, expected * .04):
        raise ValueError(f"Unexpected number of ticks in {path}")
    for values in data.values():
        values.sort()
        if len(values) < 10 or values[0] <= 0:
            raise ValueError(f"Insufficient data or invalid time in {path}")
    return data


def summarize(samples):
    windows = {}
    environment = None
    for folder in samples:
        outcome = (folder / "result.txt").read_text(encoding="utf-8")
        subject = (folder / "subject.txt").read_text(encoding="utf-8").strip()
        if not outcome.startswith("PASS " + subject.split()[0] + " 13712 verified blocks "):
            raise ValueError(f"Sample failed or incomplete in {folder}")
        config = dict(line.split("=", 1) for line in (folder / "environment.txt").read_text(encoding="utf-8").splitlines())
        if environment is not None and environment != config:
            raise ValueError(f"Unequal conditions in {folder}")
        environment = config
        n = int(config["runs"])
        if n < 1 or int(config["warm"]) <= 0:
            raise ValueError(f"Missing warm-up or samples for {folder}")
        for phase in PHASES:
            for run in range(1, n + 1):
                pair = read_window(folder / f"{phase}-{run}.csv", int(config["window"]))
                for field, data in pair.items():
                    row = [data[math.ceil(q * len(data) / 100) - 1] / 1e6 for q in PERCENTILES]
                    windows.setdefault((subject, phase, field), []).append((len(data), row))
    print("subject,phase,metric,windows,count,p50_ms,p95_ms,p99_ms,p999_ms,max_ms")
    for (subject, phase, metric), values in windows.items():
        groups = list(zip(*(row for _, row in values)))
        stats = [median(g) for g in groups[:-1]] + [max(groups[-1])]
        print(subject, phase, metric, len(values), sum(n for n, _ in values),
              *(f"{x:.4f}" for x in stats), sep=",")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("samples", type=Path, nargs="+", help="One or more measure-* directories")
    args = cli.parse_args()
    if len(set(p.resolve() for p in args.samples)) != len(args.samples):
        cli.error("Each directory must occur only once")
    summarize(args.samples)
