"""Validate game traces recorded by the footing, catchup and formation smoke tests. Python 3.10+."""
import argparse
import csv
import math
from pathlib import Path
import re


def check(condition, reason):
    if not condition:
        raise ValueError(reason)


def rows(path):
    with path.open(encoding='utf-8', newline='') as data:
        return list(csv.DictReader(data))


def expected_input(name, tick):
    if name in ('HONEY_JUMP', 'SLIME', 'SOFT_LANDING'):
        if tick == 1:
            return 16
        return 32 if name == 'SOFT_LANDING' and 7 <= tick <= 22 else 0
    if name == 'LADDER':
        return 1 if tick <= 24 else 32 if tick <= 34 else 0
    return 1 if tick <= 16 else 0


def footing(path, result):
    cases = "STONE ICE BLUE SOUL HONEY HONEY_JUMP SLIME SOFT_LANDING SEAM LADDER".split()
    data = rows(path)
    check([(row['case'], int(row['tick'])) for row in data] ==
          [(case, tick) for case in cases for tick in range(1, 49)], 'Missing surface or tick')
    xz, height = 0., 0.
    summary = {}
    for case in cases:
        xerr = yerr = 0.
        group = [row for row in data if row['case'] == case]
        for row in group:
            check(int(row['keys']) == expected_input(case, int(row['tick'])), 'Unexpected input ' + case)
            dx, dy, dz = (float(row['ground' + k]) - float(row['cabin' + k]) for k in 'XYZ')
            check(all(math.isfinite(v) for v in (dx, dy, dz)), 'Invalid position')
            check(math.isclose(math.hypot(dx, dz), float(row['horizontalError']), abs_tol=1e-12)
                  and math.isclose(abs(dy), float(row['verticalError']), abs_tol=1e-12), 'Invalid error column')
            xerr, yerr = max(xerr, math.hypot(dx, dz)), max(yerr, abs(dy))
        xz, height = max(xz, xerr), max(height, yerr)
        distance = float(group[-1]['groundZ'])
        peak = max(float(row['groundY']) for row in group)
        summary[case] = distance, peak, group
        print(f'{case:15} endZ={distance:9.5f} peakY={peak:9.5f} maxXZ={xerr:.8f} maxY={yerr:.8f}')
    check(summary['STONE'][0] > 2., 'No ground movement')
    check(0 < summary['HONEY'][0] < summary['STONE'][0] and 0 < summary['SOUL'][0] < summary['STONE'][0],
          'Missing surface penalties')
    check(summary['ICE'][0] > 0 and summary['BLUE'][0] > 0 and
          abs(summary['BLUE'][0] - summary['ICE'][0]) > .001, 'Ice types had no distinct movement')
    check(abs(summary['SEAM'][0] - summary['ICE'][0]) > .01, 'Did not cross the seam')
    check(.2 < float(summary['HONEY_JUMP'][2][0]['groundY']) < .22, 'Honey jump')
    check(float(summary['SLIME'][2][15]['groundY']) > .3
          and float(summary['SOFT_LANDING'][2][15]['groundY']) == 0, 'Slime rebound')
    ladder = [float(r['groundY']) for r in summary['LADDER'][2]]
    check(ladder[23] > 2 and max(ladder[26:34]) - min(ladder[26:34]) < 1e-6
          and 0 < ladder[-1] < ladder[33] - 1, 'Missing ladder climb, hold or descent')
    slide = {k: total - float(group[15]['groundZ']) for k, (total, peak, group) in summary.items()}
    check(slide['BLUE'] > slide['ICE'] > 1 and 0 < slide['STONE'] < .4 and slide['SEAM'] < .4,
          'Unexpected coast after releasing forward')
    match = re.fullmatch(r'PASS ground vs orbit 480 samples maxHorizontal=(\S+) maxVertical=(\S+) serverDifference=(\S+)',
                         result.read_text().strip())
    check(match and all(0 <= float(v) < .001 for v in match.groups()) and xz < .001 and height < .001,
          'Surface mismatch or no server confirmation')
    check(math.isclose(xz, float(match[1]), abs_tol=1e-12) and math.isclose(height, float(match[2]), abs_tol=1e-12),
          'Inconsistent maxima')
    print('PASS', len(data), 'ground/turning-deck samples, serverDifference=' + match[3])


def catchup(result):
    match = re.fullmatch(r'PASS 68-tick render stall during orbit, serverGap=(\S+) maxGap=(\S+) yawError=(\S+) '
                         r'deck, input and external teleport verified', result.read_text().strip())
    check(match and all(math.isfinite(float(v)) for v in match.groups()), 'Missing catch-up result')
    check(float(match[1]) > 30 and float(match[2]) > 17 and 0 <= float(match[3]) < .025, 'No actual catch-up')
    print(result.read_text().strip())


def formation(path, result):
    trace = [{k: int(v) for k, v in row.items()} for row in rows(path)]
    check(len(trace) >= 40 and trace[-1]['step'] == 1610, 'Short fleet trace')
    for a, b in zip(trace, trace[1:]):
        check(b['step'] > a['step'] and all(b[k] >= a[k] for k in
              ('frames', 'fourDraws', 'shellBakes', 'rebuilds', 'bytes')), 'Fleet counters went backwards')
    for start, end in ((150, 660), (890, 1400)):
        selected = [row for row in trace if start <= row['step'] <= end]
        check(len(selected) >= 10 and all(row['ships'] == row['visible'] == 4 and row['columns'] == 60 and
              row['cells'] == 54912 for row in selected), 'Incomplete fleet')
    stable = [row['rebuilds'] for row in trace if 270 <= row['step'] < 600]
    check(len(stable) >= 8 and len(set(stable)) == 1, 'Static pages rebuilt during steady flight')
    for start in (815, 1555):
        check(any(start <= row['step'] < start + 21 and row['ships'] == 4 and row['columns'] == 0
                  and row['cells'] == 54912 for row in trace), 'Missing sleep')
    last = trace[-1]
    check(last['ships'] == last['visible'] == last['columns'] == last['cells'] == 0, 'Leaked view')
    check(100 <= last['fourDraws'] <= last['frames'] and last['fourDraws'] >= .95 * last['frames']
          and 0 < last['shellBakes'] <= 16 and last['bytes'] > 0, 'Incomplete drawing')
    text = result.read_text().strip()
    check(text.startswith('PASS normal terrain') and '64 devices, 64 products, 2 orbits' in text and
          f"fullDraws={last['fourDraws']}/{last['frames']}" in text, 'Missing server proof or draw count')
    print(text)


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("directory", type=Path, help="Release evidence directory containing CSVs and per-test results")
    d = cli.parse_args().directory
    footing(d / 'footing.csv', d / 'footing.txt')
    catchup(d / 'catchup.txt')
    formation(d / 'formation.csv', d / 'formation.txt')
