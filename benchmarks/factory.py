"""Check real devices, inputs, retrieved outputs and when production was observed. Python 3.10+."""
import re
import sys
from pathlib import Path

NAMES = ("mill", "smelter", "charger", "copper")
LINE = re.compile(
    r"(\d+) (final )?row=([0-5]) mill=(\d+/\d+/\d+/-?\d+) smelter=(\d+/\d+/\d+/-?\d+)"
    r" charger=(\d+/\d+/\d+/-?\d+) copper=(\d+/\d+/\d+) cableSeam=(true|false)"
)
DEVICES = {
    "appliedenergistics2-19.2.20.jar": "219cbf2b3e677567d843ddeea568eda75db35dea545b04b7b904c8587c264077",
    "create-1.21.1-6.0.10.jar": "ef87fe5709f1ba1f5b8bb20a2925b5afb4669e178fd6d8bf10c167759eefe37a",
    "guideme-21.1.22.jar": "108337ff98c706b18ed2fbec077b3337ba72c08f8b46a273534886280e89ef0d",
    "Mekanism-1.21.1-10.7.19.85.jar": "004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"
}


def check(value, message):
    if not value:
        raise ValueError(message)


def read(path):
    def fail(message):
        raise ValueError(f"{path}: {message}")

    result = (path / "result.txt").read_text().split()
    if len(result) < 2 or result[0] != "PASS" or result[1] not in ("starship", "sable", "terrain"):
        fail("incomplete sample")
    engine = result[1]
    environment = (path / "environment.txt").read_text()
    subject = None
    if engine != "terrain":
        subject = (path / "subject.txt").read_text().strip()
        check(re.fullmatch(engine + r" [0-9a-f]{64}", subject), f"{path}: subject")
    elif (path / "subject.txt").exists():
        fail("unexpected mod in terrain sample")
    if engine == "sable":
        check((path / "renderer.txt").read_text().strip().endswith("VanillaSubLevelRenderDispatcher"),
              f"{path}: unexpected renderer")
    hashes = [line.split("  ") for line in (path / "factory-mods.txt").read_text().splitlines()]
    if len(hashes) != len(DEVICES) or {name: sha for sha, name in hashes} != DEVICES:
        fail("factory JARs changed")

    lines = (path / "factory.txt").read_text().splitlines()
    check(lines[0].startswith("0 start="), f"{path}: missing start")
    last = re.fullmatch(r"(\d+) finished=(\d+) steps=(\d+) end=.*", lines[-1])
    check(last, f"{path}: missing finish")
    end, finished, steps = map(int, last.groups())
    check(end == steps == max(940, finished + 100) <= 6000 and finished > 0, f"{path}: time")
    stages = {239: "translation-verified", 839: "rotation-verified"}
    if engine == "terrain":
        stages = {239: "static-control", 839: "static-control"}
    traces = [[] for _ in range(6)]
    expected = [f"{tick} {label}" for tick, label in stages.items()]
    observed = []
    for line in lines[1:-1]:
        if line in expected:
            observed.append(line)
            continue
        match = LINE.fullmatch(line)
        if not match:
            fail("unrecognised device record " + line)
        tick = int(match[1])
        machines = [tuple(map(int, values.split("/"))) for values in match.groups()[3:7]]
        traces[int(match[3])].append((tick, bool(match[2]), machines, match[8] == "true"))
    check(observed == expected, f"{path}: missing movement or static control")
    products, moving = [0] * 4, [0] * 4
    crossings = 0
    for i, trace in enumerate(traces):
        check([(t, final) for t, final, *_ in trace] ==
              [(t, False) for t in range(0, end + 1, 200)] + [(end, True)], f"{path}: incomplete lane {i}")
        crossings += trace[-1][3]
        prev = None
        for tick, final, jobs, seam in trace:
            check(seam == trace[0][3], f"{path}: changed cable position")
            for j, job in enumerate(jobs):
                collected, sent, moving_count = job[:3]
                check(0 <= moving_count <= collected <= sent <= 4, f"{path}: conservation")
                if prev is not None:
                    check(all(x >= y for x, y in zip(job, prev[j])), f"{path}: decreasing count")
                if tick == 0:
                    check(collected == moving_count == 0, f"{path}: residual output")
                if j < 3:
                    check(sent - collected <= 1, f"{path}: queue depth")
                    check(job[3] == -1 if not collected else 20 <= job[3] <= min(tick, finished), f"{path}: time")
                if final:
                    check(sent == collected == 4, f"{path}: unfinished {NAMES[j]} lane {i}")
                    products[j] += collected
                    moving[j] += moving_count
            prev = jobs
    check(0 < crossings < 6 and products == [24] * 4, f"{path}: no seams or wrong counts")
    print(path.name, engine, f"finished={finished} checked_until={end} cable_seams={crossings}",
          *(f"{name}={count}/24" for name, count in zip(NAMES, moving)))
    return engine, environment, subject


def report(paths):
    check(len(set(p.resolve() for p in paths)) == len(paths), "Duplicate sample")
    data = [read(p) for p in paths]
    check(len({row[1] for row in data}) == 1, "Different environments")
    for engine in ("starship", "sable", "terrain"):
        rows = [subject for key, _, subject in data if key == engine]
        check(len(rows) * 3 == len(data) and len(set(rows)) == 1, f"Unbalanced or changed {engine}")
    print("PASS", len(paths), "independent samples. Counts above report tick 40 through 839 only.")
    print("Each sample checked 6 lanes x 11 live devices and 96 final products including the stationary tail.")


if __name__ == "__main__":
    report([Path(p) for p in sys.argv[1:]])
