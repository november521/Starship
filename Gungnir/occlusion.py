"""Bake conservative visibility masks for distant views of the rigid hull.

One bit represents a range of slopes, never a single sampled ray. For each
of the six signed major axes, project the entire bounding box of a face to
a series of planes. If one projected rectangle is *completely* inside opaque
matter over the whole angular range, an exterior camera cannot see that face.
The Minecraft renderer checks that the eye is beyond every plane and that
the directions to all points in a draw group fit inside the chosen bin.

Only the build needs NumPy and these temporary summed-area tables.
"""
from struct import unpack_from

import numpy as np

from forms import SPIN

# In local Minecraft coordinates (right, up, forward). See HullCover.java.
LIMIT = np.array([15., 16., 60.])
DENSITY = 8
PAD = .078125
SLOPES = np.arange(8) * .25 - 1.
STEPS = (.125, .31, .65, 1.03, 1.55, 2.35, 3.55, 5.2, 7.5, 11, 16, 23, 34, 50, 76, 106)


def local(pt):
    station, transverse, elevation = pt
    return -transverse, elevation, 60 - station


def slices(parts, axis):
    order = [axis, (axis + 1) % 3, (axis + 2) % 3]
    shape = (2 * LIMIT[order] * DENSITY).astype(int)
    empty = np.ones(shape, dtype=bool)
    centers = [(np.arange(q) + .5 - q * .5) / DENSITY for q in shape]
    for part in parts:
        if part.label in SPIN or part.tier or part.opacity != 1 or not part.halfspaces:
            continue
        bb = np.array(list(map(local, part.extent)))[:, order]
        lo = np.maximum(0, np.ceil(bb.min(axis=0) * DENSITY + shape * .5 - .5)).astype(int)
        hi = np.minimum(shape, np.floor(bb.max(axis=0) * DENSITY + shape * .5 + .5)).astype(int)
        if np.any(hi <= lo):
            continue
        span = tuple(slice(a, b) for a, b in zip(lo, hi))
        ax = [cen[it] for cen, it in zip(centers, span)]
        block = empty[span]
        if not block.any():
            continue
        full = np.ones_like(block)
        # The halfspace maximum occurs at a corner. Erode the result by
        # another 6 mm for vertex quantisation and round-off.
        for (a, b, c), d in part.halfspaces:
            r, u, v = np.array([-b, c, -a])[order]
            cap = d - 60 * a - .5 * (abs(u) + abs(v)) / DENSITY - .006
            full &= (r * ax[0][:, None, None] + u * ax[1][None, :, None] + v * ax[2][None, None, :]) <= cap
            if not full.any():
                break
        block[full] = False
    sums = np.zeros(shape + [0, 1, 1], dtype=np.int32)
    np.cumsum(empty, axis=2, out=sums[:, 1:, 1:])
    np.cumsum(sums, axis=1, out=sums)
    return shape, sums


def projection(a, b, near, far, axis, width):
    left, right = SLOPES - PAD, SLOPES + .25 + PAD
    low = a[:, None] + np.where(left < 0, far, near) * left
    high = b[:, None] + np.where(right > 0, far, near) * right
    # Round outwards, never inwards. Out-of-bounds footprints stay visible.
    i = np.floor((low + LIMIT[axis]) * DENSITY - 1e-6).astype(int)
    j = np.ceil((high + LIMIT[axis]) * DENSITY + 1e-6).astype(int)
    return i.clip(0, width), j.clip(0, width), (i >= 0) & (j <= width)


def masks(parts, lo, hi, axis):
    shape, prefix = slices(parts, axis)
    k, u, v = axis, (axis + 1) % 3, (axis + 2) % 3
    for sign in (1, -1):
        blocked = np.zeros((len(lo), 8, 8), dtype=bool)
        zlo, zhi = (lo[:, k], hi[:, k]) if sign == 1 else (-hi[:, k], -lo[:, k])
        for distance in STEPS:
            plane = np.floor((zhi + distance + LIMIT[k]) * DENSITY).astype(int)
            z = (plane + .5) / DENSITY - LIMIT[k]
            ii, = np.nonzero((plane < shape[0]) & ~blocked.all((1, 2)))
            if not len(ii):
                break
            d0, d1 = (z - zhi)[ii, None], (z - zlo)[ii, None]
            a, b, keep_u = projection(lo[ii, u], hi[ii, u], d0, d1, u, shape[1])
            c, d, keep_v = projection(lo[ii, v], hi[ii, v], d0, d1, v, shape[2])
            idx = plane[ii] if sign == 1 else shape[0] - 1 - plane[ii]

            def total(x, y):
                return prefix[idx[:, None, None], x[:, :, None], y[:, None, :]]

            closed = total(b, d) + total(a, c) == total(a, d) + total(b, c)
            blocked[ii] |= keep_u[:, :, None] & keep_v[:, None, :] & closed
        # DataInputStream reads big-endian longs. The first slope is bit 0.
        yield np.packbits(blocked.reshape(len(lo), 64)[:, ::-1], axis=1)


def exterior(flags):
    # D3 is sealed. Moving projections have no fixed position.
    return flags & 7 != 3 and (flags < 128 or flags & 7 == 0)


def bake(parts, mesh):
    """Append a six-long visibility table to the GNR2 vertex stream."""
    if mesh[:4] != b'GNR2':
        raise ValueError('Expected unmasked vertex stream')
    pos = 6
    faces, groups = [], []
    for _ in range(unpack_from('>H', mesh, 4)[0]):
        flags, count = unpack_from('>BH', mesh, pos)
        pos += 3
        include = exterior(flags)
        if include:
            groups.append(slice(len(faces), len(faces) + count))
        for _ in range(count):
            pos += 9 if mesh[pos] & 2 else 1
            if include:
                faces.append([unpack_from('>hhh', mesh, pos + j * 10) for j in range(4)])
            pos += 40
    if pos != len(mesh):
        raise ValueError('Unexpected vertex stream length')
    points = np.array(faces, dtype=np.float64) / 512
    lo, hi = points.min(axis=1), points.max(axis=1)
    rows = np.stack([mask for k in range(3) for mask in masks(parts, lo, hi, k)])
    result = bytearray(mesh)
    result[:4] = b'GNR3'
    for group in groups:
        result.extend(rows[:, group].tobytes())
    print('Occlusion:', len(groups), 'groups,', len(faces), 'faces,', rows.size, 'bytes', flush=True)
    return result
