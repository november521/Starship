"""Check input-to-effect timing and shape samples from the isolated -Pdig worlds."""

import argparse
import csv
from pathlib import Path

# Each interval ends after key release and before the next setup.
WINDOWS = ((25, 55), (91, 103), (120, 146), (185, 210), (250, 267), (305, 334))
BURSTS = {26: 64, 32: 64, 38: 64, 130: 64, 186: 64, 251: 32, 306: 64, 312: 64, 313: 64}
SOURCES = {26: 2, 32: 3, 38: 4, 123: 2, 127: 2, 130: 2, 186: 2, 251: 2, 306: 2, 312: 3, 313: 4}


def require(ok, detail):
    if not ok:
        raise ValueError(detail)


def read(folder, engine):
    result = (folder / "result.txt").read_text(encoding="utf-8")
    require(result.startswith("PASS " + engine + " "), (folder, result))
    with (folder / "feedback.tsv").open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream, delimiter="\t"))
    require([int(row["tick"]) for row in rows] == list(range(341)), f"{folder}: missing or duplicate tick")
    return rows


def inspect(folder, engine, delayed=False):
    rows = read(folder, engine)
    signals = []
    sounds = {}
    for start, end in WINDOWS:
        for tick in range(start, end + 1):
            row = rows[tick]
            particles = int(row["newTerrain"])
            expected = BURSTS.get(tick)
            if expected is not None:
                require(particles == expected, (folder, tick, particles, expected))
                lo, hi = float(row["minY"]), float(row["maxY"])
                minimum = .625 if tick == 251 else .125
                require(abs(lo - minimum) < .001 and abs(hi - .875) < .001, (folder, tick, lo, hi))
            else:
                require(particles <= 1, f"{folder}: extra burst at tick {tick}")
            for request in row["soundRequests"].split():
                name, xyz = request.split("@")
                x, y, z = map(float, xyz.split(","))
                require(tick in SOURCES and tick not in sounds, (folder, tick, request))
                require(abs(x) < .001 and abs(y + .12) < .001 and abs(z - SOURCES[tick]) < .001,
                        f"{folder}: misplaced sound at tick {tick}: {request}")
                sounds[tick] = name
            signals.append((tick, int(row["depth"]), int(row["stage"]), int(row["swing"]),
                            particles, sounds.get(tick)))
    require(sounds.keys() == SOURCES.keys(), (folder, sounds))
    for tick, sound in sounds.items():
        material = "wood" if tick == 186 else "slime_block" if tick >= 306 else "stone"
        action = "break" if tick in BURSTS else "hit"
        require(sound == f"block.{material}.{action}", (folder, tick, sound))
    if delayed:
        for tick, before in [(41, 7), (136, 1), (317, 7)]:
            require(int(rows[tick]["client"]) == before and rows[tick]["server"] == "0",
                    f"{folder}: expected server and mirror to differ at tick {tick}")
    for tick in [55, 146, 210, 267, 334]:
        require(rows[tick]["client"] == rows[tick]["server"] == "0", (folder, tick, "unconfirmed block"))
    require(rows[103]["client"] == rows[103]["server"] == "1", (folder, "abort"))
    return signals


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("terrain", "sable", "starship", "delayed"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    reference = inspect(args.terrain, "terrain")
    for folder, engine, delay in ((args.sable, "sable", False), (args.starship, "starship", False),
                                  (args.delayed, "starship", True)):
        for expected, actual in zip(reference, inspect(folder, engine, delay), strict=True):
            require(expected == actual, (folder, "tick, depth, crack, swing, particles, sound", expected, actual))
    require((args.starship / "subject.txt").read_bytes() == (args.delayed / "subject.txt").read_bytes(),
            "Different Starship jars")
    print(f"PASS terrain/Sable/Starship/held replies, {len(reference)} matching ticks per run, "
          "9 bursts (64 per full cube, 32 upper slab), 2 hits, native targeting, cracks, swings, "
          "single centred sound requests and confirmed removals")


if __name__ == "__main__":
    main()
