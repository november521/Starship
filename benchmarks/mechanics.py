"""Recheck the independent mechanical probes in launch order. No game or mod imports."""
from math import dist, isfinite
from pathlib import Path
import re
import sys


TICKS = [0, 19, 30, 46, 55, *range(56, 66), 75, 95, 158, 193, 238]
SENSORS = {0: "footing", 19: "feet lamp weight plateItem honeyGrounded", 30: "honeyExtended",
           46: "feet released honeyReturned", 55: "lampOff", 95: "retracted"}
ORIGIN = (0., 0., 0.)


def vector(value):
    values = tuple(map(float, value.removeprefix("(").removesuffix(")").split(",")))
    if len(values) != 3 or not all(map(isfinite, values)):
        raise ValueError(f"Invalid vector {value!r}")
    return values


def read(path):
    def check(condition, reason):
        if not condition:
            raise ValueError(f"{path.name}: {reason}")

    subject = path / "subject.txt"
    engine, digest = subject.read_text().split() if subject.exists() else ("terrain", "-")
    check((engine == "terrain" and not subject.exists()) or
          engine in ("starship", "sable") and re.fullmatch("[a-f0-9]{64}", digest), "subject")
    check((path / "result.txt").read_text().startswith(f"PASS {engine} chamber intact, three stacks of seven copper retained."),
          "scenario and item conservation")
    env = dict(row.split("=", 1) for row in (path / "environment.txt").read_text().splitlines())
    check(all(env[k] == v for k, v in dict(version="1.21.1", hidden="true", view="6", simulation="5",
                                             resolution="1280x720", vsync="false").items()), "client configuration")
    events = {}
    for row in (path / "mechanics.txt").read_text().splitlines():
        key, _, data = row.partition(" ")
        check(int(key) not in events, "duplicate tick")
        events[int(key)] = dict(re.findall(r"(\w+)=(\([^)]*\)|\S+)", data))
    check(list(events) == TICKS, "event order or sample count")
    for t, fields in SENSORS.items():
        for key in fields.split():
            check(events[t][key] == "true", f"tick {t} {key}")
    offsets = [dist(vector(events[t]["plateOffset"]), ORIGIN) for t in (0, 55)]
    check(max(offsets) < .02, "feet off centre")
    check([int(events[t]["water"]) for t in (19, 30, 55, 95)] == [9, 9, 5, 0], "water spread or drainage")
    for t in [*range(56, 66), 75]:
        block = "moving_piston" if t <= 57 else "quartz_block"
        check(events[t]["target"].startswith("Block{minecraft:" + block + "}"), f"tick {t} {block}")
        check(all(isfinite(float(events[t][k])) for k in "xyz"), f"tick {t} invalid position")
    for t in (158, 193, 238):
        feet = vector(events[t]["wetOffset"])
        check(events[t]["well"] == "18" and max(abs(feet[0]), abs(feet[2])) <= 1.2 + 1e-4
              and -.02 <= feet[1] <= .2, f"tick {t} water fixture coverage")
        for key in ("playerInWater", "eyesInWater", "stillInWater", "movingInWater"):
            check(events[t][key] == ("true" if key != "movingInWater" or t == 158 else "false"), f"tick {t} {key}")
    # Compare the observations against the ground sample, never encode Sable's deltas as expectations.
    pushes = tuple(float(events[t]["x"]) for t in (56, 57, 58, 59, 75))
    honey = [vector(events[t][k]) for t, k in ((30, "honeyTravel"), (46, "honeyNet"))]
    water = [vector(events[t][k]) for t in (158, 193, 238) for k in ("rise", "current")]
    return env, engine, digest, max(offsets), pushes, honey, water, vector(events[95]['pilotNet'])


def report(paths):
    runs = [(p.name, *read(p)) for p in paths]
    if {r[2] for r in runs} != {"terrain", "sable", "starship"}:
        raise ValueError("Supply samples from all three engines")
    if any(env != runs[0][1] for _, env, *_ in runs):
        raise ValueError("Mixed environment settings")
    for engine in ("starship", "sable"):
        if len({r[3] for r in runs if r[2] == engine}) > 1:
            raise ValueError("Different JARs for " + engine)
    ground = next(r for r in runs if r[2] == "terrain")
    if dist(ground[5], (.31, .81, .81, .81, .81)) > .00001 or dist(ground[6][0], (1., 0., 0.)) > .00001:
        raise ValueError("Recheck ground fixture")
    print("All probes passed sensor, conservation, piston block state, immersion and drainage checks.")
    print("Metres, relative to the initial position. Deviations below are observations.")
    for name, _, engine, digest, offset, pushes, honey, water, net in runs:
        print(name, engine, digest, "max plate offset %.7f" % offset)
        print("  piston X (56,57,58,59,75)", *("%.7f" % x for x in pushes))
        print("  piston net XYZ (95)", *("%.7f" % x for x in net))
        for label, value in zip(("honey XYZ (30)", "honey XYZ (46)"), honey):
            print(" ", label, *("%.7f" % x for x in value))
        print("  still Y (158,193,238)", *("%.7f" % v[1] for v in water[::2]))
        print("  flume X (158,193,238)", *("%.7f" % v[0] for v in water[1::2]))
        print("  maximum distance from ground water observations %.8f" %
              max(dist(a, b) for a, b in zip(ground[7], water)))


if __name__ == "__main__":
    report([Path(arg) for arg in sys.argv[1:]])
