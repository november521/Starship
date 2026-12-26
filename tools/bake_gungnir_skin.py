"""Bake the G1 exterior from the checked-in GNR3. Requires Python 3 and NumPy."""
import gzip
import hashlib
import io
from pathlib import Path
import struct

import numpy as np

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources'
SOURCE = ROOT / 'assets/starship/models/gungnir.bin.gz'
TARGET = ROOT / 'dev/starship/cabin/gungnir.skin.gz'
SCALE = 4
# In the D4 frame x = station - 62.5, y = height above deck, z = hull X - .5.
LOW = np.array([-63, -4, -16]) * SCALE
HIGH = np.array([58, 27, 15]) * SCALE


def faces(data):
    stream = io.BytesIO(gzip.decompress(data))
    magic, count = struct.unpack('>4sH', stream.read(6))
    assert magic == b'GNR3'
    for _ in range(count):
        flags, n = struct.unpack('>BH', stream.read(3))
        deck = flags & 7
        for _ in range(n):
            if stream.read(1)[0] & 2:
                stream.read(8)
            corners = list(struct.iter_unpack('>hhh4x', stream.read(40)))
            if deck == 0 or flags & 64:
                yield [(-z/512 - 2.5, y/512 + 10.5, x/512 - .5) for x, y, z in corners]


def raster(grid, tri):
    # Triangle vs unit cube separating axes: 3 grid axes, triangle normal,
    # and 9 edge cross products. Use the whole surface, including thin fins.
    low = np.floor(tri.min(axis=0)).astype(int)
    high = np.ceil(tri.max(axis=0)).astype(int)
    high = np.maximum(high, low+1)
    assert np.all(low >= 0) and np.all(high <= grid.shape)
    view = grid[tuple(map(slice, low, high))]
    if view.size == 1 or view.all():
        view[...] = True
        return
    edges = np.roll(tri, -1, axis=0) - tri
    axes = np.vstack((np.cross(edges[0], edges[1]), np.cross(edges[:, None], np.eye(3)).reshape(-1, 3)))
    projections = (tri-low-.5) @ axes.T
    radius = abs(axes).sum(axis=1)*.5 + 1e-9
    mins, maxs = projections.min(axis=0)-radius, projections.max(axis=0)+radius
    x, y, z = np.ogrid[tuple(slice(0, n) for n in view.shape)]
    mask = np.ones(view.shape, dtype=bool)
    for (a, b, c), lo, hi in zip(axes, mins, maxs):
        if np.count_nonzero([a,b,c]) < 2:
            continue
        d = a*x + b*y + c*z
        mask &= (d >= lo) & (d <= hi)
    view |= mask


def boxes(grid, origin=LOW):
    # Merge runs within four-block pages for cheap local movement queries.
    page = SCALE * 4
    for x in range(0, len(grid), page):
        for y in range(0, grid.shape[1], page):
            for z in range(0, grid.shape[2], page):
                block = grid[x:x+page, y:y+page, z:z+page]
                if not block.any():
                    continue
                for i,j,k in np.argwhere(block):
                    if not block[i,j,k]:
                        continue
                    u,v,w = i+1,j+1,k+1
                    while w < block.shape[2] and block[i,j,w]:
                        w += 1
                    while u < block.shape[0] and block[u,j,k:w].all():
                        u += 1
                    while v < block.shape[1] and block[i:u,v,k:w].all():
                        v += 1
                    block[i:u,j:v,k:w] = False
                    start = origin + [x,y,z]
                    yield struct.pack('>6h', *(start+[i,j,k]), *(start+[u,v,w]))


def main():
    data = SOURCE.read_bytes()
    grid = np.zeros(HIGH-LOW, dtype=bool)
    for quad in faces(data):
        points = np.asarray(quad)*SCALE - LOW
        raster(grid, points[[0,1,2]])
        raster(grid, points[[0,2,3]])
    cells = grid.sum()
    packed = list(boxes(grid))
    header = struct.pack('>4s32sI', b'G1S1', hashlib.sha256(data).digest(), len(packed))
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_bytes(gzip.compress(header + b''.join(packed), mtime=0))
    print(f'{cells} quarter-block voxels -> {len(packed)} boxes, {TARGET.stat().st_size} bytes')


if __name__ == '__main__':
    main()
