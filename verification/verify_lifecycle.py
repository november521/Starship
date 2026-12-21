"""Recompute warm percentiles and one-shot operations from the lifecycle smoke test. Python 3.10+."""
import argparse
import csv
import math
from pathlib import Path
import re


def check(ok, message):
    if not ok:
        raise ValueError(message)


def read(path):
    with path.open(encoding='utf8', newline='') as stream:
        return list(csv.DictReader(stream))


def times(values):
    ordered = sorted(values)
    check(len(ordered) > 50 and ordered[0] > 0, 'Insufficient or invalid samples')
    return ' '.join(f'{ordered[math.ceil(len(ordered)*p/100)-1] / 1e6:8.4f}' for p in (50, 95, 99))


def verify(path):
    data = read(path / 'life.csv')
    for i, row in enumerate(data):
        check(int(row['tick']) == i and int(row['work_ns']) > 0, f'Missing tick {i}')
        check(0 <= int(row['action_ns']) <= int(row['work_ns']), f'Invalid call cost {i}')
        check(int(row['tickets']) >= 0, 'Invalid ticket count')
    actions = [row for row in data if row['action']]
    labels = ['board_empty', 'fill', 'board_full', 'request', 'synchronised', 'leave', 'sleep',
              'wake', 'discard', 'released']
    check([row['action'] for row in actions] == labels, 'Missing or out of order transitions')
    at = {row['action']: int(row['tick']) for row in actions}
    check([at[k] for k in labels[:4]] == [1440, 2880, 2886, 4320], 'Wrong phase timing')
    check(at['synchronised'] > at['request'] and at['released'] == len(data) - 1, 'Missing journey')
    delta = [at[b] - at[a] for a, b in zip(labels[4:], labels[5:])]
    check(delta == [80, 100, 80, 100, 100], 'Wrong sleep or release delay')
    for i, row in enumerate(data):
        active = at['fill'] <= i < at['sleep'] or at['wake'] <= i < at['discard']
        check(int(row['columns']) == (15 if active else 0), f'Wrong active columns at {i}')
        if i < at['request'] or i >= at['leave']:
            check(int(row['tickets']) == 0, f'Unexpected arrival leases at {i}')
    peak = max(int(row['tickets']) for row in data)
    check(peak > 0, 'No arrival tickets')
    pass_file = path / 'life.txt'
    if not pass_file.exists():
        pass_file = path / 'result.txt'
    text = pass_file.read_text(encoding='utf-8').strip()
    m = re.fullmatch(r'PASS terrain, empty hull, 13713 cells, 4096 transfer in (\d+) server ticks, '
                     r'41 cobblestone, iron pickaxe damage 37, sleep after 100 ticks, release clientTransitions=\[([0-9, ]+)\]', text)
    check(m and int(m[1]) == at['synchronised'] - at['request'], 'Missing or inconsistent transfer data')
    first = [int(t) for t in m[2].split(', ')]
    bounds = [0, at['board_empty'], at['fill'], at['request'], at['sleep'], at['wake'], at['discard'], len(data)]
    check(len(first) == 7 and all(lo <= x < hi for x, lo, hi in zip(first, bounds, bounds[1:])), 'Client transitions')
    print('Action              tick  work_ms  action_ms  columns  tickets')
    for row in actions:
        print(f"{row['action']:18} {row['tick']:>5} {int(row['work_ns'])/1e6:8.3f} {int(row['action_ns'])/1e6:10.3f}"
              f" {row['columns']:>8} {row['tickets']:>8}")
    measurements = read(path / 'plateaus.csv')
    groups = {}
    for row in measurements:
        key = row['phase'], int(row['run'])
        groups.setdefault(key, []).append(row)
    phases = ['terrain', 'shell', 'furnished']
    check(list(groups) == [(p, r) for p in phases for r in (1, 2, 3)], 'Missing windows')
    print('Phase        run      server 50/95/99 ms            frame 50/95/99 ms          frames')
    for (phase, run), rows in groups.items():
        start = phases.index(phase) * 1440 + 240 + (run-1) * 400
        server = [int(r['tick_ns']) for r in rows if r['tick_ns']]
        frames = [int(r['frame_ns']) for r in rows if r['frame_ns']]
        check(server == [int(row['work_ns']) for row in data[start:start + 400]], 'Window inconsistent with raw data')
        print(f'{phase:12} {run:3} {times(server)}   {times(frames)}  {len(frames):6}')
    print(text, 'maxTickets=', peak)


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('directory', type=Path)
    verify(cli.parse_args().directory)
