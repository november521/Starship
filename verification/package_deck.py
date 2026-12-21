"""Package only the disposable deck lab made by -Pg0=decklab. Never read a user's saves directory."""
import hashlib
from pathlib import Path
import re
import zipfile


def check(ok, why):
    if not ok:
        raise ValueError(why)


def package():
    project = Path(__file__).resolve().parents[1]
    root = (project / 'build/smoke-decklab').resolve()
    check(root.is_relative_to(project), 'Expected an isolated test instance in the project')
    name = (root / 'deck-world.txt').read_text(encoding='utf8').strip()
    check(re.fullmatch('Starship - Deck Lab [0-9]+', name), 'Unexpected deck lab name')
    match = re.fullmatch(r'PASS single-player deck lab, (\d+) cells, ice, seam, soul sand, honey, slime, ladder, '
                         'ore, furnace, 24 raw copper, 4 coal', (root / 'result.txt').read_text(encoding='utf8').strip())
    check(match and 2100 < int(match[1]) < 2600, 'Failed or incomplete deck lab')
    world = (root / 'saves' / name).resolve()
    check(world.parent == root / 'saves', 'Unexpected test world path')
    archive = root / 'Starship-Deck-Lab.zip'
    # Freshly generated flat terrain and Starship room data only. Single-player details
    # needed to resume on the ship are already in level.dat. Exclude profiles, stats and logs.
    include = re.compile(r'level\.dat|icon\.png|(?:poi|entities|region)/r\.-?\d+\.-?\d+\.mca|'
                         r'(?:dimensions/starship/workshop/)?data/(?:neoforge_data_attachments|starship_rooms|raids)\.dat')
    with zipfile.ZipFile(archive, 'w', compression=zipfile.ZIP_DEFLATED) as output:
        for path in sorted(world.rglob('*')):
            key = path.relative_to(world).as_posix()
            if path.is_file() and include.fullmatch(key):
                check(path.resolve().is_relative_to(world), 'Unexpected world link')
                output.write(path, 'Starship-Deck-Lab/' + key)
    with zipfile.ZipFile(archive) as source:
        check(source.testzip() is None and 'Starship-Deck-Lab/level.dat' in source.namelist(), 'Invalid ZIP')
        for folder in ['entities/', 'region/']:
            check(any(n.startswith('Starship-Deck-Lab/' + folder) for n in source.namelist()), 'Missing ' + folder)
    print(archive)
    print('cells', match[1], 'bytes', archive.stat().st_size, 'SHA-256', hashlib.sha256(archive.read_bytes()).hexdigest())


if __name__ == '__main__':
    package()
