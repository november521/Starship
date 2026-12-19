"""Convert the project's Blender GLB to a compact, indexed big-endian mesh (Python 3)."""
import gzip
import json
import math
from pathlib import Path
import struct
import sys

ROOT = Path(__file__).resolve().parents[1]
model = sys.argv[1] if len(sys.argv) > 1 else 'Daylight'
if model != 'Daylight':
    raise SystemExit('The multi-deck mesh needs Blender. Run blender -b --factory-startup -P Gungnir/flightmesh.py')
OUT = ROOT / f'src/main/resources/assets/starship/models/{model.lower()}.bin.gz'
source = (ROOT / model / f'{model}.glb').read_bytes()
magic, version, length, js, chunk = struct.unpack_from('<4sIII4s', source)
assert (magic, version, length, chunk) == (b'glTF', 2, len(source), b'JSON')
doc = json.loads(source[20:20+js])
size, chunk = struct.unpack_from('<I4s', source, 20+js)
assert chunk == b'BIN\0'
data = memoryview(source)[28+js:28+js+size]


def read(idx):
    a = doc['accessors'][idx]
    b = doc['bufferViews'][a['bufferView']]
    assert not a.get('normalized') and 'sparse' not in a and not b['buffer']
    start = a.get('byteOffset', 0) + b.get('byteOffset', 0)
    fmt = struct.Struct('<' + {'VEC3': '3', 'SCALAR': ''}[a['type']] +
                        {5126: 'f', 5123: 'H', 5125: 'I', 5121: 'B'}[a['componentType']])
    return [fmt.unpack_from(data, start+i*b.get('byteStride', fmt.size)) for i in range(a['count'])]


def transform(path, p, normal=False):
    x,y,z = p
    for node in reversed(path):
        assert 'matrix' not in node and node.get('scale',[1,1,1]) == [1,1,1]
        a,b,c,d = node.get('rotation',(0,0,0,1))
        i,j,k = 2*(b*z-c*y),2*(c*x-a*z),2*(a*y-b*x)
        x,y,z = x+d*i+b*k-c*j, y+d*j+c*i-a*k, z+d*k+a*j-b*i
        if not normal:
            u,v,w = node.get('translation',(0,0,0))
            x,y,z = x+u,y+v,z+w
    # Blender nose -X becomes Minecraft +Z at yaw 0.
    return z,y,-x


def visit(i, path):
    node = doc['nodes'][i]
    path = path + [node]
    if 'mesh' in node:
        for p in doc['meshes'][node['mesh']]['primitives']:
            assert p.get('mode',4) == 4
            mat = doc['materials'][p['material']]
            color = mat['pbrMetallicRoughness']['baseColorFactor']
            rgb = [round(255*(v**(1/2.2))) for v in color[:3]]
            flags = (1 if mat.get('emissiveFactor') else 0)
            if node['name'].startswith('Boarding stair'):
                flags |= 2
            if node['name'].startswith('Hatch slider'):
                flags |= 4
            if node['name'].startswith('Seats'):
                flags |= 8
            pos = read(p['attributes']['POSITION'])
            normals = read(p['attributes']['NORMAL'])
            indices = [j for j, in read(p['indices'])]
            assert len(pos) == len(normals) < 65536 and max(indices)<len(pos) and len(indices)%3 == 0
            out = bytearray(struct.pack('>BBBBBHI', flags,*rgb,round(255*color[3]),len(pos),len(indices)))
            for xyz,n in zip(pos,normals):
                v = transform(path,xyz)
                normal = transform(path,n,True)
                assert all(math.isfinite(f) for f in v) and abs(math.hypot(*normal)-1)<.002
                out.extend(struct.pack('>3f3b',*v,*(round(127*f) for f in normal)))
            out.extend(struct.pack('>%dH'%len(indices),*indices))
            yield out
    for child in node.get('children',[]):
        yield from visit(child,path)


parts = [p for i in doc['scenes'][doc.get('scene',0)]['nodes'] for p in visit(i,[])]
OUT.parent.mkdir(parents=True, exist_ok=True)
with OUT.open('wb') as f, gzip.GzipFile(filename='',fileobj=f,mode='wb',mtime=0) as g:
    g.write(struct.pack('>4sH',b'DLT1',len(parts)))
    g.writelines(parts)
print(len(parts),'primitives,',OUT.stat().st_size,'bytes')
