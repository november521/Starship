"""Bake the fixed DLT1 shell in deck coordinates. The sliding hatch and steps stay dynamic."""
import gzip
import hashlib
import io
import struct

import numpy as np

from bake_gungnir_skin import ROOT, SCALE, boxes, raster

SOURCE = ROOT / 'assets/starship/models/daylight.bin.gz'
TARGET = ROOT / 'dev/starship/cabin/daylight.skin.gz'
LOW = np.array([-18, -5, -76])
HIGH = np.array([21, 17, 76])


def triangles(data):
    stream = io.BytesIO(gzip.decompress(data))
    magic, parts = struct.unpack('>4sH', stream.read(6))
    assert magic == b'DLT1'
    for _ in range(parts):
        flags, count, length = struct.unpack('>B4xHI', stream.read(11))
        points = np.array(list(struct.iter_unpack('>fff3x', stream.read(15 * count))))
        indices = np.frombuffer(stream.read(2 * length), dtype='>u2').reshape(-1, 3)
        if flags & (2 | 4 | 8):  # boarding steps, hatch or fixed furniture
            continue
        # A plane on the outside grid boundary belongs in the last voxel.
        scaled = np.clip(points * SCALE - LOW, 0, HIGH - LOW - 1e-6)
        yield from scaled[indices]
    assert not stream.read(1)


def main():
    data = SOURCE.read_bytes()
    grid = np.zeros(HIGH - LOW, dtype=bool)
    for tri in triangles(data):
        raster(grid, tri)

    # Remove the inner faces of the cabin and the two-block aperture. Their
    # exact player collision is handled by DaylightDeck, including the helm.
    def clear(a, b):
        lo, hi = (np.rint(np.array(p) * SCALE).astype(int) - LOW for p in (a, b))
        grid[tuple(map(slice, lo, hi))] = False

    clear((-3.5, 0, -13), (3.5, 3, 13))
    clear((3.5, 0, -12), (5.25, 3, -10))
    # Continuous top at y=0 across the sill. Do not include the retractable steps.
    grid[4-LOW[0]:16-LOW[0], -1-LOW[1], -48-LOW[2]:-40-LOW[2]] = True
    packed = list(boxes(grid, LOW))
    header = struct.pack('>4s32sI', b'G1S1', hashlib.sha256(data).digest(), len(packed))
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_bytes(gzip.compress(header + b''.join(packed), mtime=0))
    print(f'DLT1 exterior: {len(packed)} boxes, {TARGET.stat().st_size} bytes')


if __name__ == '__main__':
    main()
