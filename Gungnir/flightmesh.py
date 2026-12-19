"""Compile the rigid hull, graphics atlas and deck constraints for NeoForge.

blender -b --factory-startup --python-exit-code 1 -P Gungnir/flightmesh.py
Only the offline lighting pass uses Blender. Run with -- quick for geometry tests.
"""
from collections import Counter, defaultdict
from itertools import chain, product
from math import ceil, cos, floor, pi, sin, sqrt
from pathlib import Path
from struct import pack
from time import perf_counter
import gzip
import sys

HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE))
from hull import PALETTE,solids,decals,zones,carved
from layout import layout_text,LEVELS
from forms import SPIN
from sections import polyhedra,bounds,normal,overlap
import atlas

atlas.arrange(decals)

ASSETS=HERE.parent/'src/main/resources/assets/starship'
PLAN=HERE.parent/'core/src/main/resources/dev/starship/core/design/gungnir.properties'
# 9 fractional bits. The long axis fits into the remaining signed range.
SCALE=512
STEP=2
EPS=1e-6
CUTOUT=0
TRANSLUCENT=32
TEX=2
LIT=1
WHITE=bytes((255,255,255,255))
ZERO=(0,0,0)


def unit(v):
    x,y,z=v
    inv=1/sqrt(x*x+y*y+z*z)
    return x*inv,y*inv,z*inv


def dot(a,b):
    return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]


def centroid(face):
    f=1/len(face)
    return tuple(sum(c)*f for c in zip(*face))


def tier(label,k,bb):
    # Only optional trim is removed. Flat, *wide* panels and tall aerials are
    # rated by their visible area, never by the thickness of the steel.
    a,b,c=sorted(r-t for r,t in zip(bb[1],bb[0]))
    if zones[label] or k in 'GEZ' or label.startswith(('09 ','10 ')):
        return 0
    if label.startswith(('13 ','15 ')) and (b>.15 or k in 'ALC'):
        return 0
    if k in 'ALCJ':
        return 0 if c>=.47 else 1
    if c>=1.15 or b>=.56:
        return 0
    if c<.59 and b<.245:
        return 2
    return 1


def grid(point):
    return tuple(floor(u/STEP) for u in point)


def cells(bb):
    a,b=map(grid,bb)
    return product(*(range(i,j+1) for i,j in zip(a,b)))


class Piece:
    __slots__=('label','key','faces','extent','tier','halfspaces','layer','opacity')

    def __init__(self,label,key,faces,extent):
        self.label=label
        self.key=key
        self.faces=faces
        self.extent=extent
        self.tier=tier(label,key,extent)
        self.layer=zones[label]
        self.opacity=PALETTE[key][-1]
        # A warped loft may be drawn, but must never occlude another panel.
        self.halfspaces=[]
        corners=set(chain.from_iterable(faces))
        for f in faces:
            n=unit(normal(f))
            d=dot(n,f[0])
            if (any(abs(dot(n,p)-d)>EPS for p in f[3:])
                    or any(dot(n,p)>d+EPS for p in corners)):
                self.halfspaces=None
                break
            self.halfspaces.append((n,d))


def across(face,n,d):
    """Split one convex polygon along a plane. Keep both sides for union tests."""
    back,front=[],[]
    p=face[-1]
    a=dot(n,p)-d
    for q in face:
        b=dot(n,q)-d
        if (a < -EPS and b > EPS) or (a > EPS and b < -EPS):
            r=a/(a-b)
            pt=tuple(u+(v-u)*r for u,v in zip(p,q))
            back.append(pt)
            front.append(pt)
        if b <= EPS: back.append(q)
        if b >= -EPS: front.append(q)
        p,a=q,b
    return back,front


def exposed_fragments(face,other,n,behind):
    """Subtract a convex blocker from a face. Never stitch split vertices into the mesh."""
    # A touching plane blocks only if it covers the outer side of the face.
    # For coincident skins keep the face added last, like a coat of paint.
    clips=[]
    for axis,limit in other.halfspaces:
        a,b=sorted_extrema(face,axis)
        if a>=limit-EPS:
            direction=dot(n,axis)
            if b>limit+EPS or (direction>=-EPS and not (behind and direction>.999999)):
                yield face
                return
        elif b>limit+EPS:
            clips.append((axis,limit))
    for axis,limit in clips:
        if not face: break
        a,b=sorted_extrema(face,axis)
        if a>=limit-EPS:
            yield face
            return
        if b>limit+EPS:
            face,out=across(face,axis,limit)
            if len(out)>=3:yield out


def sorted_extrema(face,n):
    v=[dot(n,p) for p in face]
    return min(v),max(v)


def buried(index,pieces,grid_index,face,n):
    owner=pieces[index]
    if any(abs(dot(n,v)-dot(n,face[0]))>EPS for v in face[3:]):
        return False
    a,b=extent=bounds(face)
    fragments=[face]
    seen=set()
    for cell in cells(extent):
        for j in grid_index.get(cell,()):
            if j==index or j in seen:continue
            seen.add(j)
            other=pieces[j]
            if (other.layer!=owner.layer or other.tier>owner.tier or
                (other.label in SPIN)!=(owner.label in SPIN)):
                continue
            lo,hi=other.extent
            if (lo[0]>b[0]+EPS or lo[1]>b[1]+EPS or lo[2]>b[2]+EPS or
                hi[0]<a[0]-EPS or hi[1]<a[1]-EPS or hi[2]<a[2]-EPS):
                continue
            if not fragments:return True
            if len(fragments)>12:return False
            fragments=[part for frag in fragments for part in exposed_fragments(
                       frag,other,n,j>index and owner.opacity==1)]
        if not fragments:return True
    return not fragments


def surfaces(pieces):
    grid_index=defaultdict(list)
    for i,p in enumerate(pieces):
        if p.opacity==1 and p.halfspaces is not None:
            for cell in cells(p.extent):
                grid_index[cell].append(i)
    for i,p in enumerate(pieces):
        for face in p.faces:
            center=centroid(face)
            n=unit(normal(face))
            if buried(i,pieces,grid_index,face,n):
                continue
            # Aperture interior and exhaust internals face opposite directions.
            flag=128 if p.label in SPIN else 0
            x,y,z=center
            if p.layer==0 and p.label.startswith('15 ') and 117.2<=x<=119.45 and abs(abs(y)-6.15)<=2.65 and -2.28<z<2.62:
                flag=128
            if p.layer==0 and p.label.startswith('13 ') and x>.44 and abs(y)<2.36 and 1.71<z<5.15:
                flag=64
            # Split chamfered bulkhead facings into a rectangle plus two edge
            # strips. The rectangle then receives the same soft light as the wall.
            if (p.label.endswith(' /   Frames') and len(face)==8 and abs(n[0])>.999
                    and (p.extent[1][1]-p.extent[0][1])>2):
                start=next(i for i in range(8) if abs(face[i][2]-face[(i+1)%8][2])<EPS)
                v=face[start:]+face[:start]
                pieces_to_draw=[tuple(v[j] for j in row) for row in
                                ((7,0,1,2),(7,2,3,6),(6,3,4,5))]
            else:
                pieces_to_draw=[face]
            for polygon in pieces_to_draw:
                yield p.layer|flag,p.tier,p.key,polygon,None,bool(PALETTE[p.key][4]),centroid(polygon),n
    for label,tile,quad,lit in decals:
        yield zones[label],0,'P',quad,tile,lit,centroid(quad),unit(normal(quad))


def validate(pieces):
    # Keep the editable columns free from chairs, storage, rails and ceiling panels.
    for zone,d in LEVELS.items():
        a,b,w,k=d.build
        for t,u in ((-w,-.5),(.5,w)):
            edit=((a,t,d.floor+.11),(b,u,d.floor+k-.016))
            for p in pieces:
                if overlap(edit,p.extent):
                    raise ValueError(f'D{zone}: {p.label} intrudes into building zone at {p.extent}')
        a,b,w,k=d.walk
        walk=((a,-w,d.floor+.08),(b,w,d.floor+k-.01))
        for p in pieces:
            if p.layer!=zone and overlap(walk,p.extent):
                raise ValueError(f'D{zone}: exterior intrusion by {p.label} at {p.extent}')
    for p in pieces:
        for face in p.faces:
            n=normal(face)
            assert dot(n,n)>1e-20
        directed=Counter((a,b) for f in p.faces for a,b in zip(f,f[1:]+f[:1]))
        if any(q!=1 or directed.get((b,a))!=1 for (a,b),q in directed.items()):
            raise ValueError(f'Open solid at {p.extent}')
    for _,tile,_,_ in decals:
        assert tile in atlas.tiles


def location(p):
    x,y,z=p
    return round(-y*SCALE),round(z*SCALE),round((60-x)*SCALE)


def quads(points,colors):
    # Collapse sub-pixel caps created by section cuts, then pair adjacent fan triangles.
    unique={}
    for p,c in zip(points,colors):
        unique.setdefault(location(p),c)
    verts=list(unique)
    if len(verts)<3:
        return
    i=1
    while i+1<len(verts):
        f=[verts[0],verts[i],verts[i+1]]
        i+=1
        if normal(f)==ZERO:
            continue
        if i+1<len(verts):
            f.append(verts[i+1])
            i+=1
        else:
            f.append(f[-1])
        yield b''.join(pack('>hhh',*p)+unique[p] for p in f)


def batch(zone,lod,trans,center):
    x,y,z=center
    # Window frames remain external even for a camera that cannot see into a room.
    visible_skin = ((zone==2 and 48.6<x<64.5 and abs(y)>4.31) or
                    (zone==4 and z< -10.49 and 78<x<86))
    flags=zone | lod<<3 | trans | (64 if visible_skin else 0)
    if zone>=128 and zone&7:
        return flags,0,0,0
    if zone & 7 == 0:
        return flags,floor(x/4.),floor(y/3.75),floor(z/3.0)
    return flags,floor(x/2.75),floor(y/2.05),floor(z/3.)


def instrument(tile):
    if tile and tile.startswith('heading'):
        return int(tile[-1])+1
    if tile and tile.startswith('speed'):
        return int(tile[-1])+4
    return 0


def lightmap_tiles(faces,light):
    """Bake soft contact shadows onto broad cabin and armour surfaces.

    Reuse the lower portion of the instrument atlas. Only planar parallelograms
    qualify. This gives every tile its own lighting without extra geometry.
    """
    from math import dist
    import numpy as np
    if light is None:
        return
    panels=[]
    for i,(zone,lod,key,f,tile,lit,center,n) in enumerate(faces):
        if tile or lit or key in 'GZE' or len(f)!=4:
            continue
        d=LEVELS.get(zone & 7)
        if d:
            x,y,z=(a+b*.076 for a,b in zip(center,n))
            if not (d.front<x<d.back and abs(y)<d.half+.01 and d.floor<z<d.ceiling):
                continue
        a,b,r,t=f
        width,height=dist(a,b),dist(a,t)
        if width*height<.7 or min(width,height)<.239:
            continue
        if not all(abs(p+q-m-j)<.001 for p,q,m,j in zip(a,r,b,t)):
            continue
        if d:
            floor_panel=n[2]>.999 and center[2]-d.floor<.084
            overhead=n[2]<-.99 and d.ceiling-center[2]<.4
            density=10 if floor_panel else 4 if overhead else 6
        else:
            # High-contrast, exposed armour gets a finer grid than the dark keel.
            if key in 'BKD' and width*height<1.39: continue
            density=3.25 if key in 'PW' else 3
        w,h=ceil(width*density),ceil(height*density)
        if h>w:
            f=f[1:]+f[:1]
            w,h=h,w
        panels.append((i,w,h,f))
    x=0
    y=max(b+h for a,b,w,h in atlas.tiles.values())+6
    row=0
    for i,w,h,f in sorted(panels,key=lambda a:-a[2]):
        if x+w+2>atlas.SIZE:
            y+=row
            row=x=0
        if y+h+2>atlas.SIZE or w+2>atlas.SIZE:
            raise ValueError('Not enough space in surface atlas')
        zone,lod,key,_,_,lit,center,n=faces[i]
        rgb=bytes.fromhex(PALETTE[key][1])
        a=light.vector(f[0])
        right=(light.vector(f[1])-a)/w
        up=(light.vector(f[3])-a)/h
        pixels=bytearray()
        for j in range(h):
            line=a+(j+.5)*up+.5*right
            for k in range(w):
                source=line+k*right
                pixels.extend(light.shade(source,center,n,rgb,zone & 7,True))
        # One-pixel edge padding, separable tent filter, nearest sampling in game.
        packed=np.frombuffer(pixels,dtype=np.uint8).reshape(h,w,4)[::-1]
        image=np.pad(packed.astype(np.uint16),((1,1),(1,1),(0,0)),mode='edge')
        image=(image[2:]+image[1:-1]*2+image[:-2]+2)//4
        image=(image[:,2:]+image[:,1:-1]*2+image[:,:-2]+2)//4
        atlas.atlas[y:y+h+2,x:x+w+2]=np.pad(image,((1,1),(1,1),(0,0)),mode='edge')
        tag='map-'+str(i)
        atlas.tiles[tag]=(x+1,y+1,w,h)
        faces[i]=zone,lod,key,f,tag,lit,center,n
        row=max(row,h+2)
        x+=w+2
    print('Baked',len(panels),'surface tiles. Atlas ends at row',y+row,flush=True)


def write(faces,ao,pieces):
    batches=defaultdict(bytearray)
    counts=Counter()
    per_zone=Counter()
    for zone,lod,key,f,tile,lit,c,n in faces:
        rgb=bytes.fromhex(PALETTE[key][1])
        alpha=round(PALETTE[key][-1]*255)
        header=bytes([(LIT if lit else 0) | (TEX if tile else 0) | (instrument(tile)<<2)])
        if tile:
            header+=pack('>4H',*(round(u*4096) for u in atlas.rect(tile)))
            colors=[WHITE]*4
        elif lit or alpha!=255 or ao is None:
            colors=[rgb+bytes([alpha])]*len(f)
        else:
            colors=[ao.shade(p,c,n,rgb,zone & 7) for p in f]
        group=batch(zone,lod,TRANSLUCENT if alpha<255 else CUTOUT,c)
        for q in quads(f,colors):
            batches[group].extend(header+q)
            counts[group]+=1
            per_zone[zone & 7,lod]+=1
    data=bytearray(pack('>4sH',b'GNR2',len(batches)))
    for group in sorted(batches):
        data.extend(pack('>BH',group[0],counts[group]))
        data.extend(batches[group])
    if ao is not None:
        from occlusion import bake
        data=bake(pieces,data)
    path=ASSETS/'models/gungnir.bin.gz'
    path.parent.mkdir(exist_ok=True,parents=True)
    payload=gzip.compress(data,compresslevel=8,mtime=0)
    path.write_bytes(payload)
    PLAN.parent.mkdir(exist_ok=True,parents=True)
    PLAN.write_text(layout_text(),encoding='ascii',newline='\n')
    texture=ASSETS/'textures/entity/gungnir.png'
    texture.parent.mkdir(exist_ok=True,parents=True)
    atlas.write(texture)
    print('Quads by (deck, trim):',dict(sorted(per_zone.items())))
    print('Batches:',len(batches),'quads:',sum(counts.values()),'mesh bytes:',len(payload))


class Lighting:
    """Cosine-weighted crease shadows in vertex colours. No per-tick ray tests."""
    def __init__(self,faces,count):
        from mathutils import Vector
        from mathutils.bvhtree import BVHTree
        self.vector=Vector
        self.count=count
        self.rays={}
        vertices,polygons=[],[]
        for _,_,k,face,tile,_,_,_ in faces:
            if tile or PALETTE[k][-1]<1:
                continue
            polygons.append(tuple(range(len(vertices),len(vertices)+len(face))))
            vertices.extend(face)
        self.tree=BVHTree.FromPolygons(vertices,polygons)

    def hemisphere(self,n):
        if n not in self.rays:
            z=self.vector(n)
            x=z.orthogonal().normalized()
            y=z.cross(x)
            rays=[]
            for i in range(self.count):
                t=(i+.5)/self.count
                a=i*2.399963229728653
                rays.append(z*sqrt(1-t)+x*(cos(a)*sqrt(t))+y*(sin(a)*sqrt(t)))
            self.rays[n]=rays
        return self.rays[n]

    def shade(self,p,c,n,color,zone,mapped=False):
        source=self.vector(p)
        if not mapped:
            # Inset slightly so seam samples lie on the visible side of a corner.
            edge=self.vector(c)-source
            source+=edge*min(.2,.056/max(edge.length,.00001))
        source+=self.vector(n)*(.033 if mapped else .008)
        occ=0.
        reach=1.49 if zone else 2.44
        cast=self.tree.ray_cast
        for direction in self.hemisphere(n):
            hit=cast(source,direction,reach)[3]
            if hit is not None:
                occ+=1-hit/reach
        ao=occ/self.count
        # A little reflected blue in the shade, neutral highlights on ceramic.
        # Deck fixtures reflect the lamps. Use a stable local fill that
        # follows the craft, independent of time, world position or dimension.
        strength=(.64 if mapped else .47) if zone else .51
        if zone and n[2]>.99 and abs(p[2]-LEVELS[zone].floor)<.038:
            # Do not bake a long diagonal shadow from each tiny tile marking.
            strength=.61 if mapped else .27
        light=1-strength*ao
        r,g,b=color
        red=light-.018*ao
        green=light
        blue=light+.016*ao
        if zone:
            x,y,z=source
            if zone==2:
                # A softer wash of light from the warm strips in the mess.
                red*=1.043
                green*=1.014
                blue*=.979
            else:
                red*=.985
                green*=1.02
                blue*=1.064
            spill=0.
            if zone==3:
                radius=sqrt((x-89.259)**2+y*y)
                spill=max(0,1-(radius-1.16)/3.18)**2*.48
            elif zone==2 and x<55:
                radius=sqrt((x-51.83)**2+y*y+(z-3.34)**2)
                spill=max(0,1-radius/3.91)**2*.434
            elif zone==4:
                radius=sqrt((x-82)**2+y*y)
                spill=max(0,1-abs(radius-2.37)/.86-abs(z+10.5)/1.17)*.33
            elif zone==1:
                spill=max(0,1-abs(x-70.46)/2.081-abs(z-9.44)/1.316)*.19
            if zone in (2,4):
                spill+=max(0,1-abs(abs(y)-LEVELS[zone].half+.235)/.89
                           -abs(z-LEVELS[zone].floor-.186)/.913)*.32
            red*=1-.217*spill
            green+=.466*spill
            blue+=.84*spill
            g+=22*spill
            b+=52*spill
        elif source.x<5 and source.z>1.1:
            # Inner ceramic catches warm spill from the aperture, falloff on the rim.
            x,y,z=source
            radius=sqrt(y*y+((z-3.432)/.749)**2)
            spill=max(0,1-abs(radius-1.82)/1.41)*max(0,1-abs(x-1.079)/2.82)
            r+=78*spill
            g+=35*spill
            b+=5*spill
        elif source.x>115:
            x,y,z=source
            radius=sqrt((abs(y)-6.15)**2+((abs(z-.18)-1.231)/.454)**2)
            spill=max(0,1-abs(radius-1.969)/1.52)*max(0,1-abs(x-118.84)/2.271)
            g+=41*spill
            b+=81*spill
        return bytes((min(255,round(r*red)),min(255,round(g*green)),min(255,round(b*blue)),255))


def main():
    start=perf_counter()
    pieces=[Piece(*p) for p in polyhedra(solids,carved)]
    validate(pieces)
    faces=list(surfaces(pieces))
    total=sum(len(p.faces) for p in pieces)
    print('Parts:',len(pieces),'polygons before:',total,
          'removed:',total-len(faces)+len(decals),'graphics:',len(decals),flush=True)
    quick='quick' in sys.argv
    lighting=None if quick else Lighting(faces,32)
    lightmap_tiles(faces,lighting)
    write(faces,lighting,pieces)
    print('Bake seconds:',round(perf_counter()-start,2),'lighting:',not quick)


if __name__=='__main__':
    main()
