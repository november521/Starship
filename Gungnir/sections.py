"""Convex sectioning shared by Blender and the game baker.

Shell pieces are trimmed only where a room, view port or engine recess needs air.
The same boxes clear the block export before installing the pressure hull.
"""
from math import atan2
from itertools import chain

# Bounds are (min station, min transverse, min elevation), (max ...).
PROMENADES = ((49.5,54.5), (56.5,63.5))
CUTS = [
    ((47.74,-4.76,1.26), (94.26,4.76,4.99)),
    ((45.74,-4.76,-3.74), (96.26,4.76,.81)),
    ((74.76,-3.29,-10.74), (87.26,3.29,-7.05)),
    ((79.56,-2.44,-14.2), (84.44,2.44,-10.68)),
    ((-.5,-2.56,1.48), (3.32,2.56,5.38)),
]
for side in (-1,1):
    for a,b in PROMENADES:
        bottom,top = sorted((side*4.4,side*8.06))
        CUTS.append(((a,bottom,2.33), (b,top,4.4)))
    y = side*6.15
    CUTS.append(((117.2,y-2.87,-2.48), (120.2,y+2.87,2.84)))

EPS = 1e-7


def bounds(polygon):
    axes = list(zip(*polygon))
    return tuple(min(c) for c in axes),tuple(max(c) for c in axes)


def overlap(a,b):
    return all(x < v-EPS and u < y-EPS for x,y,u,v in zip(a[0],a[1],b[0],b[1]))


def normal(face):
    a,b,c = face[:3]
    x,y,z = b[0]-a[0], b[1]-a[1], b[2]-a[2]
    u,v,w = c[0]-a[0], c[1]-a[1], c[2]-a[2]
    return y*w-z*v, z*u-x*w, x*v-y*u


def simplify(points):
    # Eliminate collinear cap points, including at the wrap-around seam.
    points = list(dict.fromkeys(points))
    while len(points)>2:
        for i in range(len(points)):
            if max(map(abs,normal([points[i-2],points[i-1],points[i]]))) < EPS*EPS:
                points.pop(i-1)
                break
        else:
            return tuple(points)
    return ()


def split(poly,axis,pos):
    """Return closed solids below and above an axis plane. Input is convex."""
    low,high,cap = [],[],set()
    for face in poly:
        left,right = [],[]
        prev = face[-1]
        for cur in face:
            a,b = prev[axis]-pos,cur[axis]-pos
            if (a < -EPS and b > EPS) or (a > EPS and b < -EPS):
                t = a/(a-b)
                mid = tuple(pos if k==axis else round(prev[k]+t*(cur[k]-prev[k]),8) for k in range(3))
                left.append(mid)
                right.append(mid)
                cap.add(mid)
            if b <= EPS:
                left.append(cur)
            if b >= -EPS:
                right.append(cur)
            if abs(b) <= EPS:
                cap.add(cur)
            prev=cur
        l,r=simplify(left),simplify(right)
        if l: low.append(l)
        if r: high.append(r)
    assert len(cap)>=3
    i,j=(axis+1)%3,(axis+2)%3
    x,y = (sum(p[k] for p in cap)/len(cap) for k in (i,j))
    border=simplify(sorted(cap,key=lambda p: atan2(p[j]-y,p[i]-x)))
    assert border
    low.append(border)
    high.append(border[::-1])
    return low,high


def subtract(poly,extent,tool):
    if not overlap(extent,tool):
        yield poly,extent
        return
    for k in (2,0,1):
        if tool[0][k] > extent[0][k]+EPS:
            off,poly=split(poly,k,tool[0][k])
            yield off,bounds(chain.from_iterable(off))
            extent=bounds(chain.from_iterable(poly))
        if tool[1][k] < extent[1][k]-EPS:
            poly,off=split(poly,k,tool[1][k])
            yield off,bounds(chain.from_iterable(off))
            extent=bounds(chain.from_iterable(poly))


def polyhedra(solids,carved):
    for idx,(group,key,rings) in enumerate(solids):
        for a,b in zip(rings,rings[1:]):
            faces=[tuple(a[::-1]),tuple(b)]
            faces.extend((a[i-1],a[i],b[i],b[i-1]) for i in range(len(a)))
            bb = bounds(a+b)
            pieces=[(faces,bb)]
            if idx < carved:
                for cut in CUTS:
                    if overlap(bb,cut):
                        pieces=[item for p,ext in pieces for item in subtract(p,ext,cut)]
            for f,ext in pieces:
                yield group,key,f,ext
