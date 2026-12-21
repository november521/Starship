"""Check byte counters and logical messages for a local two-client flight. Python 3.10+."""
import argparse
import csv
import math
from pathlib import Path


def check(ok, message):
    if not ok:
        raise ValueError(message)


def positions(path, name):
    with (path / (name + '-positions.csv')).open(encoding='utf8', newline='') as stream:
        rows = [{k: float(v) for k, v in r.items()} for r in csv.DictReader(stream)]
    check(300 < len(rows) <= 400, 'Incomplete position trace for ' + name)
    check(all(math.isfinite(v) for row in rows for v in row.values()), 'Non-finite pose')
    check(rows[-1]['tick'] == 400 and all(a['tick'] < b['tick'] for a, b in zip(rows, rows[1:])),
          'Unexpected timeline for ' + name)
    check(all(0 <= row['bodyError'] < .001 and 0 <= row['headError'] < .01 for row in rows),
          'Remote player detached from deck')
    check(max(row['otherY'] for row in rows) > 1 and sum(row['otherLegSpeed'] > .35 for row in rows) > 12,
          'Missing remote jump or leg motion')
    check(max(row['otherLegSpeed'] for row in rows if row['tick'] > 380) < .01, 'Walking after stopping')
    for a, b in zip(rows, rows[1:]):
        if a['tick'] + 1 == b['tick']:
            displacement = math.hypot(b['x'] - a['x'], b['z'] - a['z'])
            check(math.isclose(displacement, b['step'], abs_tol=1e-11), 'Unexpected local step')
    last = rows[-1]
    return tuple(last[k] for k in ('x', 'y', 'z')), tuple(last[k] for k in ('otherX', 'otherY', 'otherZ'))


def verify(path):
    phases = {
        'build': (120, None), 'idle': (100, 0), 'turn': (100, 0),
        'single': (100, 20), 'bulk': (100, 20 * 48), 'coast': (300, 0)
    }
    roles = ('G0Pilot', 'G0Mate')
    with (path / 'link.csv').open(encoding='utf-8', newline='') as f:
        data = list(csv.DictReader(f))
    check([(r['phase'], r['player']) for r in data] == [(p, a) for p in phases for a in roles],
          'Incomplete or out-of-order trace')
    for role, f in zip(roles, ('pilot.txt', 'mate.txt')):
        result = (path / f).read_text(encoding='utf-8')
        check(result.startswith('PASS ' + role + ' ') and 'hangar=13712 single+bulk=observed' in result,
              'Missing client confirmation from ' + role)
    server = (path / 'server.txt').read_text(encoding='utf-8')
    check(server.startswith('PASS G0 dedicated loopback') and '980 edits per client on orbit' in server,
          'Missing server result')
    pilot, remote_mate = positions(path, 'pilot')
    mate, remote_pilot = positions(path, 'mate')
    check(math.dist(pilot, remote_pilot) < .001 and math.dist(mate, remote_mate) < .001,
          'Clients disagree about the final player positions')
    print('phase      player    ticks   client->server    server->client    room packets   cells    resets   crew')
    for row in data:
        name, role = row['phase'], row['player']
        ticks, cells = phases[name]
        numbers = {k: int(v) for k, v in row.items() if k not in ('player', 'phase')}
        check(numbers['ticks'] == ticks and all(x >= 0 for x in numbers.values()), 'Invalid counter')
        up, down = numbers['from_client_bytes'], numbers['to_client_bytes']
        sent, records = numbers['room_packets'], numbers['room_cells']
        reset, crew = numbers['full_views'], numbers['crew_packets']
        where = f'{name}/{role}'
        check(down > 0 and records <= sent * 1024, 'Missing downstream or impossible packet size ' + where)
        if name == 'build':
            check(records >= 13712 and sent >= 14, 'Missing initial hangar ' + where)
        else:
            check(records == cells and reset == 0, 'Unexpected cell count or full snapshot ' + where)
            check(sent == (20 if cells else 0), 'Unexpected room packet count ' + where)
        print(f'{name:10} {role:9} {ticks:5} {up:15} {down:17} {sent:15} {records:7} {reset:9} {crew:6}')
    for role in roles:
        check(sum(int(row['from_client_bytes']) for row in data if row['player'] == role) > 0, 'No client traffic')
    print('PASS two real clients, 13712 cells, 20 single edits and 20 groups of 48 cells per client.')


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('directory', type=Path, help='Directory containing link.csv, server.txt, pilot.txt and mate.txt')
    verify(cli.parse_args().directory)
