"""Write a gzip Sponge v2 .schem using the flight hull as the only geometry input.

Run with CPython 3 and NumPy. The 1:1 paste is convenient for construction;
the 4:1 model keeps the fine grooves, braces and stepped radar arrays.
"""
from pathlib import Path
from struct import pack
import gzip
import numpy as np
from hull import solids,carved,zones
from layout import LEVELS
from sections import CUTS,PROMENADES

OUT = Path(__file__).resolve().parent
BLOCKS = {
    ' ': 'air', 'W': 'white_concrete', 'P': 'smooth_quartz', 'S': 'light_gray_concrete',
    'B': 'gray_concrete', 'D': 'polished_deepslate', 'K': 'black_concrete',
    'L': 'sea_lantern', 'C': 'light_blue_concrete', 'A': 'ochre_froglight[axis=y]',
    'G': 'light_blue_stained_glass', 'I': 'quartz_block', 'F': 'smooth_stone',
    'M': 'blue_terracotta', 'T': 'cyan_concrete', 'U': 'waxed_cut_copper',
    'J': 'pearlescent_froglight[axis=y]', 'V': 'green_terracotta', 'N': 'lime_terracotta',
    'E': 'cyan_stained_glass', 'Z': 'glass', 'R': 'ladder[facing=east,waterlogged=false]',
}
INDEX = {key: i for i, key in enumerate(BLOCKS)}
assert len(INDEX) <= 127


def stamp(volume, rings, key, scale):
    # Rasterise each convex span separately. Outward face planes form its half-spaces.
    # Thin panels still get a voxel when their centre falls between grid samples.
    a, b = np.array(rings, dtype=float)*scale + [0, 15*scale, 14*scale]
    v = np.vstack([a,b])
    lo,hi = v.min(axis=0),v.max(axis=0)
    start = np.maximum(0, np.floor(lo+.5).astype(int))
    end = np.minimum(volume.shape, np.floor(hi+.5).astype(int))
    for i in range(3):
        if end[i] <= start[i]:
            start[i] = max(0,min(volume.shape[i]-1, int((lo[i]+hi[i])/2)))
            end[i] = start[i]+1
    piece = volume[tuple(slice(u,v) for u,v in zip(start,end))]
    if len(a)==4 and np.all((v==lo)|(v==hi)):
        piece.fill(INDEX[key])
        return
    samples = [np.clip(np.arange(s,t)+.5, left+.00001, right-.00001)
               for s,t,left,right in zip(start,end,lo,hi)]
    xx,yy,zz = np.ix_(*samples)
    mask = np.ones(piece.shape,dtype=bool)
    faces = [a[::-1],b]+[np.array((a[j-1],a[j],b[j],b[j-1])) for j in range(len(a))]
    for face in faces:
        normal=np.cross(face[1]-face[0],face[2]-face[0])
        limit=(normal@face.T).max()+1e-6
        mask &= normal[0]*xx+normal[1]*yy+normal[2]*zz <= limit
    piece[mask] = INDEX[key]
    # For a square-section diagonal spar, visit every crossed face in order.
    # An ordinary centre sample can lose a 0.15 m-wide connection entirely.
    if len(a)==4 and np.linalg.norm(a[0]-a[1]) < .8:
        p,q = np.mean(a,axis=0),np.mean(b,axis=0)
        delta = q-p
        if np.count_nonzero(np.abs(delta)>1e-6)>1:
            steps = np.ceil(abs(delta).max()*3).astype(int)
            cell = np.floor(p).astype(int)
            for point in np.linspace(p,q,steps+1):
                target = np.floor(point).astype(int)
                for k in np.flatnonzero(target!=cell):
                    cell[k] = target[k]
                    if volume[tuple(cell)] == 0:
                        volume[tuple(cell)] = INDEX[key]


def index(pos,scale):
    return int(np.floor(pos*scale+.5))


def passages(grid,scale):
    """Preserve the deck planes and useful widths after voxel rounding.

    The standalone block version uses a real ladder beside the transit pads.
    The entity has a lift and therefore needs no openings between its decks.
    """
    def carve(a,b,l,r,z,depth):
        grid[index(a,scale):index(b,scale),index(15+l,scale):index(15+r,scale),z:z+depth]=0
    for layer,d in LEVELS.items():
        z=index(14+d.floor,scale)
        depth=2*scale
        low,high=d.walk[:2]
        if scale==1:
            # Re-establish a flat deck, then clear circulation only. Leave fittings.
            mid='W' if layer in (1,2) else 'F'
            half=3 if layer in (1,4) else 4
            grid[d.front:d.back,15-half:15+half,z-1]=INDEX[mid]
            grid[d.front:d.back,14:16,z-1]=INDEX['S']
            for a in range(d.front+1,d.back-1,3):
                grid[a,14:16,z-1]=INDEX['J' if layer==2 else 'L']
            a,b,w,t=d.build
            carve(a,b,-int(w),int(w),z,depth)
            carve(75,77,-1,2,z,depth)
            if layer==1:
                grid[69,12:18,z:z+2]=INDEX['G']
                grid[69,[13,16],z:z+2]=INDEX['B']
                for t in (12,17):
                    grid[71,t,z]=INDEX['B']
                    grid[70,t,z]=INDEX['C']
                    grid[72,t,z:z+2]=INDEX['D']
                carve(70,77,-1,1,z,depth)
            elif layer==2:
                carve(54,93,-1,1,z,depth)
                carve(49,51,-2,2,z,depth)
                for left,right in ((-3,-1),(1,3)):
                    carve(49,55,left,right,z,depth)
                grid[51:53,14:16,z:z+2]=INDEX['E']
                grid[51:53,14:16,z]=INDEX['C']
                for a,b in PROMENADES:
                    for t in (7,22):
                        grid[index(a,1):index(b,1),t,z+1:z+2]=INDEX['G']
            elif layer==3:
                carve(58,87,-1,1,z,depth)
                for a,b in ((48,59),(86,93)):
                    carve(a,b,-3,-2,z,depth)
                    carve(a,b,2,3,z,depth)
                    carve(a,a+1,-3,3,z,depth)
                    carve(b-1,b,-3,3,z,depth)
            else:
                carve(75,86,-1,1,z,depth)
                grid[80:84,13:17,z-1]=INDEX['Z']
                grid[80:84,13:17,:z-1]=0
    x=index(76.25,scale)
    y=index(16.43,scale)
    bottom=index(14+LEVELS[4].floor,scale)
    top=index(14+LEVELS[1].floor,scale)
    grid[x,y+1,bottom:top+2]=INDEX['S']
    grid[x,y,bottom:top+2]=INDEX['R']
    for d in LEVELS.values():
        z=index(14+d.floor,scale)
        grid[x,15*scale:y,z:z+2]=0
        grid[x,15*scale:y,z-1]=INDEX['L']
        grid[x,y+1,z+1]=INDEX['L']


def volume(scale):
    grid = np.zeros((120*scale,30*scale,30*scale),dtype=np.uint8)
    for i,(label,key,rings) in enumerate(solids):
        if i==carved:
            for low,high in CUTS:
                grid[tuple(slice(max(0,index(a+offset,scale)),index(b+offset,scale))
                           for a,b,offset in zip(low,high,(0,15,14)))]=0
        if scale==1 and zones[label] and i>=carved:
            flat=np.asarray(rings).reshape(-1,3)
            size=sorted(np.ptp(flat,axis=0))
            if size[2]<.31 or (size[1]<.063 and key not in 'CLJA'):
                continue
        if zones[label] and scale>1:
            floor=LEVELS[zones[label]].floor
            heights=[z for r in rings for _,_,z in r]
            if min(heights)>=floor-.229 and max(heights)<=floor+.113:
                rings=[[(x,y,z-.126) for x,y,z in r] for r in rings]
        for a,b in zip(rings,rings[1:]):
            stamp(grid,(a,b),key,scale)
    passages(grid,scale)
    return grid


def voxels(scale):
    grid=volume(scale)
    support_details(grid)
    check_passages(grid,scale)
    # MC +Z forward, -X along model Y. Sponge indices grow along X, then Z, then Y.
    return np.ascontiguousarray(grid[::-1,::-1,:].transpose(2,0,1))


def components(blocks):
    # Runs along X are linked to overlapping runs in the previous row and layer.
    nz = (blocks != 0)
    boundaries = np.argwhere(np.diff(nz, axis=2, prepend=False, append=False))
    rows = {}
    runs = []
    parent = []
    weight = []

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    for (y,z,a), (_,_,b) in zip(boundaries[::2].tolist(), boundaries[1::2].tolist()):
        r = len(runs)
        runs.append((y,z,a,b))
        parent.append(r)
        weight.append(b-a)
        rows.setdefault((y,z),[]).append(r)
        for key in ((y-1,z),(y,z-1)):
            for j in rows.get(key, ()):
                if runs[j][2] >= b:
                    break
                if runs[j][3] <= a:
                    continue
                i,k = root(r),root(j)
                if i != k:
                    if weight[i] < weight[k]:
                        i,k = k,i
                    parent[k] = i
                    weight[i] += weight[k]
    groups = {}
    for i,run in enumerate(runs):
        groups.setdefault(root(i),[]).append(run)
    return sorted(((weight[k],v) for k,v in groups.items()), reverse=True)

def support_details(grid):
    """Repair only sub-metre rounding gaps, never bridge a disconnected hull.

    Prefer contact in the layer directly below the feature. Single leaf tips
    with no close neighbour can disappear at coarse voxel resolutions.
    """
    main,*chips=components(grid)
    if not chips:
        return
    fixed=np.zeros(grid.shape,dtype=bool)
    for x,y,z,end in main[1]:
        fixed[x,y,z:end]=True
    for n,rows in chips:
        if n>6:
            raise ValueError(f'Large detached section at {rows[0]}')
        cells=[(x,y,a) for x,y,z,end in rows for a in range(z,end)]
        possible=[]
        for pos in cells:
            for rank,(axis,side) in enumerate(((2,-1),(2,1),(1,-1),(1,1),(0,-1),(0,1))):
                p=list(pos)
                gap=[]
                for size in range(3):
                    p[axis]+=side
                    if p[axis]<0 or p[axis]>=grid.shape[axis]:
                        break
                    if fixed[tuple(p)]:
                        possible.append((size,rank,pos,gap))
                        break
                    if grid[tuple(p)]:
                        break
                    gap.append(tuple(p))
        if possible:
            _,_,p,fill=min(possible)
            for q in fill:
                grid[q]=grid[p]
        elif n==1 and grid[cells[0]] in (INDEX['V'],INDEX['N']):
            grid[cells[0]]=0
        else:
            raise ValueError(f'No adjacent support for {rows[0]}')


def check_passages(grid,scale):
    from collections import deque
    x=index(76.25,scale)
    y=index(16.43,scale)
    bottom=index(14+LEVELS[4].floor,scale)
    top=index(14+LEVELS[1].floor,scale)
    assert (grid[x,y,bottom:top+2]==INDEX['R']).all()
    assert (grid[x,y+1,bottom:top+2]!=0).all()
    goals={1:(71.5,74),2:(49.6,58,68,88),3:(48.5,66,81.5,85.5,92.5),4:(82,85)}
    for i,d in LEVELS.items():
        z=index(14+d.floor,scale)
        # Walk a real two-block-tall Minecraft character from the ladder.
        valid=(grid[:,:,z:z+2]==0).all(axis=2) & (grid[:,:,z-1]!=0)
        nodes={(x,y-1)}
        q=deque(nodes)
        assert valid[x,y-1]
        while q:
            a,b=q.popleft()
            for p,u in ((a+1,b),(a-1,b),(a,b+1),(a,b-1)):
                if ((p,u) not in nodes and d.front*scale<=p<d.back*scale
                        and abs(u-15*scale)<=d.half*scale and valid[p,u]):
                    nodes.add((p,u))
                    q.append((p,u))
        for s in goals[i]:
            if not any(abs(p-(s*scale-.5))<=scale*.76 and abs(u-15*scale+.5)<=scale*1.1
                       for p,u in nodes):
                raise ValueError(f'No walk from ladder to D{i} station {s}, reached {len(nodes)} cells')


def tag(t,name,data):
    label = name.encode('ascii')
    return pack('>BH',t,len(label))+label+data


def integer(name,value):
    return tag(3,name,pack('>i',value))


def save(scale):
    blocks = voxels(scale)
    islands = components(blocks)
    if len(islands) != 1:
        raise ValueError(f'{len(islands)-1} detached assemblies, first at {islands[1][1][0]}')
    h,l,w = blocks.shape
    path = OUT/f'Gungnir-{l}.schem'
    # A paste origin below the keel and in front of the stern.
    offset = (-w//2, 2, 8)
    metadata = b''.join(integer('WEOffset'+key,n) for key,n in zip('XYZ',offset))
    palette = b''.join(integer('minecraft:'+block,i) for i,block in enumerate(BLOCKS.values()))
    data = integer('Version',2)+integer('DataVersion',3955)
    for key,size in zip(('Width','Height','Length'),(w,h,l)):
        data += tag(2,key,pack('>H',size))
    data += tag(11,'Offset',pack('>4i',3,*offset))
    data += tag(10,'Metadata',metadata+b'\0')+integer('PaletteMax',len(BLOCKS))
    data += tag(10,'Palette',palette+b'\0')
    data += tag(7,'BlockData',pack('>i',blocks.size)+blocks.tobytes())
    for key in ('BlockEntities','Entities'):
        data += tag(9,key,pack('>Bi',10,0))
    raw = tag(10,'Schematic',data+b'\0')
    path.write_bytes(gzip.compress(raw,compresslevel=7,mtime=0))
    assert gzip.decompress(path.read_bytes()) == raw
    print(path.name, (w,h,l), 'non-air', np.count_nonzero(blocks), 'palette', np.bincount(blocks.ravel()))


if __name__ == '__main__':
    for scale in (1,4):
        save(scale)
