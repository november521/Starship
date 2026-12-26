"""Compare readbacks of the same eight block buffers across three separate JVMs."""
from pathlib import Path
import re
import sys

STAGES = "base single multi buried cut glass light repair machines transfer restored".split()
COUNTERS = "rebuilds visits patches cells patchBytes uploads shellBakes shellDraws blockDraws".split()


def check(condition, message):
    if not condition:
        raise ValueError(message)


def read(path):
    env = (path / "environment.txt").read_text()
    subject = (path / "subject.txt").read_text().strip()
    check(re.fullmatch("starship [0-9a-f]{64}", subject), f"{path}: version")
    result = (path / "result.txt").read_text().strip()
    match = re.fullmatch(r"PASS starship (direct|bound|page) uploaded meshes captured=11 hopper=(\d+) conserved=16", result)
    check(match and 0 < int(match[2]) <= 16, f"{path}: fixture")
    mode = match[1]
    hashes, counts = {}, {}
    lines = (path / "meshes.txt").read_text().splitlines()
    check([line.split()[0] for line in lines] == STAGES, f"{path}: order")
    for row in lines:
        stage, *data = row.split()
        props = dict(item.split("=", 1) for item in data)
        if mode == "direct":
            check(props["gl45"] == "true", f"{path}: direct state access not active")
        pages = tuple(props[f"page{i}"] for i in range(8))
        check(all(re.fullmatch("[0-9a-f]{64}", p) for p in pages), f"{path}: incomplete readback")
        hashes[stage] = pages
        counts[stage] = {k: int(props[k]) for k in COUNTERS}
    for a, b in zip(STAGES, STAGES[1:]):
        check(all(counts[b][k] >= counts[a][k] for k in COUNTERS), f"{path}: negative counters")
        check(counts[b]["blockDraws"] > counts[a]["blockDraws"], f"{path}: static renderer inactive")
    for stage in ("repair", "machines", "transfer", "restored"):
        check(hashes["base"] == hashes[stage], f"{path}: static wall changed at {stage}")
    check(hashes["multi"] == hashes["buried"], f"{path}: hidden face leaked")
    # Glass draws through the renderer's non-solid fallback. Inserting it preserves the opaque hole.
    check(hashes["cut"] == hashes["glass"], f"{path}: glass became an opaque surface")
    check(len({hashes[k] for k in ("base", "single", "multi", "cut", "light")}) == 5,
          f"{path}: missing visible edit")
    check(counts["base"]["shellBakes"] > 0 and counts["base"]["shellDraws"] > counts["base"]["shellBakes"],
          f"{path}: shell cache not in use")
    check(counts["transfer"]["rebuilds"] == counts["machines"]["rebuilds"], f"{path}: hopper rebuilt floor")
    deltas = {k: counts["buried"][k] - counts["base"][k] for k in COUNTERS}
    if mode == "page":
        check(deltas["rebuilds"] > 0 and deltas["visits"] > 0 and deltas["patches"] == 0, "missing full builds")
    else:
        check(deltas["rebuilds"] == deltas["visits"] == deltas["uploads"] == 0, "material edits caused rebuild")
        check(deltas["cells"] == 7 and deltas["patchBytes"] == 6 * 4 * 36, "wrong material patch size")
        check(counts["cut"]["rebuilds"] > counts["buried"]["rebuilds"], "hole was not rebuilt")
    print(path.name, mode, "materials", *(f"{k}={v}" for k, v in deltas.items()))
    return mode, env, subject, hashes


def report(samples):
    rows = [read(path) for path in samples]
    check(len(rows) == 3 and {row[0] for row in rows} == {"page", "direct", "bound"}, "Need all three modes")
    for mode, env, jar, hashes in rows[1:]:
        check((env, jar) == rows[0][1:3], "Different client settings or JARs")
        for stage in STAGES:
            check(hashes[stage] == rows[0][3][stage], f"{mode}: inconsistent GPU data in {stage}")
    print(f"PASS {len(STAGES)} stages x 8 pages, {len(rows)} render paths, matching vertex data, 16 ingots retained")


if __name__ == "__main__":
    report([Path(arg) for arg in sys.argv[1:]])
