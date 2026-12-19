"""Check the actual saved Blender and glTF assets in a fresh Blender process.

blender -b --factory-startup --python-exit-code 1 -P Gungnir/audit.py
This is a read-only test. Run build.py -- model before it.
"""
from collections import Counter, defaultdict
from itertools import chain, product
from pathlib import Path
import json
import struct
import sys

import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from flightmesh import (Piece, cells, dot, unit, normal, sorted_extrema, polyhedra,
                        solids, carved, decals, validate, layout_text, PLAN)
from forms import SPIN


def require(condition, detail):
    if not condition:
        raise ValueError(detail)


def flat_bounds(objects):
    coords = np.asarray([obj.matrix_world @ Vector(v) for obj in objects for v in obj.bound_box])
    require(np.isfinite(coords).all(), 'Non-finite bounding box')
    return np.stack([coords.min(axis=0), coords.max(axis=0)])


def inspect_scene(bounds):
    bpy.ops.wm.open_mainfile(filepath=str(HERE / 'Gungnir.blend'), load_ui=False)
    scene = bpy.context.scene
    roots = scene.collection.children
    ship = next(c for c in roots if c.name.startswith('GUNGNIR'))
    meshes = list(ship.all_objects)
    require(len(ship.children) == 5 and len(meshes) >= 400, 'Missing assemblies')
    require(len(scene.view_layers) == 5 and sum(layer.use for layer in scene.view_layers) == 1,
            'Check deck view layers')
    for level, layer in enumerate(scene.view_layers):
        isolated = layer.layer_collection.children[ship.name]
        visible = [i for i, c in enumerate(isolated.children) if not c.exclude]
        require(visible == ([level] if level else list(range(5))), layer.name)
    cameras = [o for o in scene.objects if o.type == 'CAMERA']
    require(len(cameras) == 27 and scene.camera.name.startswith('01'), 'Missing study camera')
    art = bpy.data.images['Gungnir | Instruments and paint']
    require(art.packed_file is not None and art.packed_file.size == (HERE / 'Panels.png').stat().st_size,
            'The packed instrument sheet is missing or stale')
    for obj in meshes:
        require(obj.type == 'MESH' and len(obj.data.materials) == 1, obj.name)
        require(not obj.data.validate(verbose=True), obj.name)
    require((scene.frame_start, scene.frame_end, scene.render.fps) == (1, 481, 24), 'Loop settings')
    scene.frame_set(1)
    np.testing.assert_allclose(flat_bounds(meshes), bounds, atol=.0001)
    moving = {o: np.asarray(o.matrix_world.copy()) for o in meshes if o.animation_data}
    require(len(moving) >= 6, 'Missing keyframes')
    scene.frame_set(75)
    for obj, zero in moving.items():
        require(not np.allclose(zero, np.asarray(obj.matrix_world)), obj.name + ' never moves')
    scene.frame_set(481)
    for obj, zero in moving.items():
        np.testing.assert_allclose(obj.matrix_world, zero, atol=1e-5)
    print('BLEND PASS', len(meshes), 'parts,', len(cameras), 'cameras,', len(moving), 'animated')


def inspect_glb(bounds):
    source = HERE / 'Gungnir.glb'
    data = source.read_bytes()
    require(struct.unpack_from('<4sII', data) == (b'glTF', 2, len(data)), 'Invalid GLB')
    length, kind = struct.unpack_from('<I4s', data, 12)
    require(kind == b'JSON', 'No glTF JSON chunk')
    model = json.loads(data[20:20 + length])
    size, kind = struct.unpack_from('<I4s', data, 20 + length)
    binary = memoryview(data)[28 + length:]
    require(kind == b'BIN\0' and len(binary) == size, 'No binary chunk')
    require(len(model['buffers']) == len(model['images']) == 1 and
            not any('uri' in a for a in model['buffers'] + model['images']), 'External URI')
    for view in model['bufferViews']:
        require(view['byteLength'] + view.get('byteOffset', 0) <= size, 'Out-of-bounds buffer view')
    materials = model['materials']
    stencils = {m['name'] for m in materials if 'baseColorTexture' in m.get('pbrMetallicRoughness', {})}
    require(stencils == {'Display phosphor', 'Hull stencil'}, stencils)
    glass = {m['name'] for m in materials if m.get('alphaMode') == 'BLEND'}
    require({'Bridge | laminate', 'Panel | clear'} <= glass, 'Opaque windows')
    require(len(model['animations']) == 1, 'Unexpected action count')
    track = model['animations'][0]
    require(len(track['channels']) == 6, 'Missing animated material group')

    def values(index):
        a = model['accessors'][index]
        view = model['bufferViews'][a['bufferView']]
        require('byteStride' not in view and a['componentType'] == 5126, 'Expected packed floats')
        dims = {'SCALAR': 1, 'VEC4': 4}[a['type']]
        start = view.get('byteOffset', 0) + a.get('byteOffset', 0)
        return np.frombuffer(binary, '<f4', a['count'] * dims, start).reshape(-1, dims)

    for channel in track['channels']:
        require(channel['target']['path'] == 'rotation', 'Unexpected dynamic transform')
        sampler = track['samplers'][channel['sampler']]
        t, q = values(sampler['input'])[:, 0], values(sampler['output'])
        np.testing.assert_allclose(t, np.linspace(0, 20, 121), atol=2e-6)
        np.testing.assert_allclose(np.linalg.norm(q, axis=1), 1., atol=1e-5)
        name = model['nodes'][channel['target']['node']]['name']
        turns = next(n for label, (_, n) in SPIN.items() if name.endswith(label.split('/')[-1].strip()))
        # q and -q encode the same rotation. glTF is Y-up.
        angle = np.pi * turns * t / 20.
        agreement = np.cos(angle) * q[:, 3] + np.sin(angle) * q[:, 1]
        np.testing.assert_allclose(np.abs(agreement), 1., atol=1e-5)
    triangles = sum(model['accessors'][pr['indices']]['count'] // 3
                    for mesh in model['meshes'] for pr in mesh['primitives'])
    # A round trip through the importer catches coordinate and hierarchy errors.
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(source))
    scene = bpy.context.scene
    scene.frame_set(0)
    imported = [o for o in scene.objects if o.type == 'MESH']
    require(len(imported) == len(model['meshes']), 'glTF import count')
    require(sum(len(o.data.polygons) for o in imported) == triangles, 'Lost triangles on import')
    np.testing.assert_allclose(flat_bounds(imported), bounds, atol=.0001)
    print('GLB PASS', len(imported), 'meshes,', triangles, 'triangles,', len(materials), 'materials')


def inspect_paint(parts):
    # Check more than the centre. A placard straddling a panel seam or clipping
    # through a wall is usually still attached at its centre.
    verts, faces = [], []
    for piece in parts:
        if piece.opacity < .5:
            continue
        for face in piece.faces:
            faces.append(list(range(len(verts), len(verts) + len(face))))
            verts.extend(face)
    tree = BVHTree.FromPolygons(verts, faces)
    for label, tile, quad, _ in decals:
        n = Vector(unit(normal(quad)))
        a, b, _, d = map(Vector, quad)
        for i, j in product(range(7), repeat=2):
            p = a + (b - a) * ((i + .5) / 7) + (d - a) * ((j + .5) / 7)
            _, side, index, gap = tree.ray_cast(p + .001 * n, -n, .079)
            require(index is not None and side.dot(n) >= -.01 and gap >= .0025,
                    f'Unbacked or intersecting graphic {label} {tile} at {p}')
            if tile != 'landing':  # The tender rests on its landing mark.
                require(tree.ray_cast(p + .0001 * n, n, .19)[2] is None,
                        f'Obscured graphic {label} {tile} at {p}')
    print('PAINT PASS', len(decals), 'decals,', 49 * len(decals), 'depth samples')


def inspect_contacts(parts):
    # Convex separating axis test. Expand just 1 mm to absorb decimal rounding.
    tolerance = .001
    buckets = defaultdict(list)
    roots = list(range(len(parts)))
    points = [tuple(set(chain.from_iterable(p.faces))) for p in parts]
    edges = {}

    def find(i):
        while i != roots[i]:
            roots[i] = roots[roots[i]]
            i = roots[i]
        return i

    def directions(i):
        if i not in edges:
            edges[i] = []
            for face in parts[i].faces:
                for a, b in zip(face, face[1:] + face[:1]):
                    v = (Vector(b) - Vector(a)).normalized()
                    if not any(abs(v.dot(d)) > .9999999 for d in edges[i]):
                        edges[i].append(v)
        return edges[i]

    def touch(i, j):
        lo, hi = parts[i].extent
        p, q = parts[j].extent
        if any(x > y + tolerance or z > w + tolerance for x, w, z, y in zip(lo, hi, p, q)):
            return False
        for u, v in ((i, j), (j, i)):
            for axis, plane in parts[u].halfspaces:
                if all(dot(point, axis) > plane + tolerance for point in points[v]):
                    return False
        for a in directions(i):
            for b in directions(j):
                axis = a.cross(b)
                if axis.length_squared < 1e-12:
                    continue
                axis.normalize()
                if max(map(abs, axis)) == 1:
                    continue  # already checked by the bounding box
                left, right = sorted_extrema(points[i], axis)
                start, end = sorted_extrema(points[j], axis)
                if left > end + tolerance or start > right + tolerance:
                    return False
        return True

    for i, part in enumerate(parts):
        require(part.halfspaces is not None, part.label + ' is not convex')
        lo, hi = part.extent
        bb = tuple(x - tolerance for x in lo), tuple(y + tolerance for y in hi)
        candidates = set(chain.from_iterable(buckets[cell] for cell in cells(bb)))
        for j in candidates:
            a, b = find(i), find(j)
            if a != b and touch(i, j):
                roots[a] = b
        for cell in cells(part.extent):
            buckets[cell].append(i)
    islands = Counter(map(find, range(len(parts))))
    hull = islands.most_common(1)[0][0]
    floating = [(p.label, p.key, p.extent) for i, p in enumerate(parts)
                if find(i) != hull and p.label not in SPIN and p.label != 'D2   /   Orrery']
    require(not floating, f'Unattached details ({len(floating)}) {floating[:8]}')
    print('CONTACTS PASS', islands[hull], 'connected solids,', len(parts) - islands[hull], 'projected')


if __name__ == '__main__':
    parts = [Piece(*p) for p in polyhedra(solids, carved)]
    validate(parts)
    if PLAN.exists():
        require(PLAN.read_text(encoding='ascii') == layout_text(), 'Mismatched deck layout')
    extents = np.asarray([p.extent for p in parts])
    bounds = np.stack([extents[:, 0].min(axis=0), extents[:, 1].max(axis=0)]) - [60, 0, 0]
    inspect_scene(bounds)
    inspect_glb(bounds)
    inspect_paint(parts)
    inspect_contacts(parts)
    print('GUNGNIR ASSET AUDIT PASS')
