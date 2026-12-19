"""Gungnir | Original station model, coordinates in game blocks.

X goes aft from the tip (0 ... 120), Y runs across the beam, Z points up.
Each solid is a pair or sequence of matching rings. The Blender scene, flight
mesh, and WorldEdit volume can therefore use the very same design.
"""
from math import cos, sin, pi, sqrt

# Key, display name, sRGB, metallic, roughness, emission intensity, opacity
PALETTE = {
    'W': ('Ceramic | polar',    'e2e8ec', .25, .34, 0, 1),
    'P': ('Ceramic | edge',     'f7f8f4', .21, .28, 0, 1),
    'S': ('Titanium | shadow',  '899aad', .48, .37, 0, 1),
    'B': ('Titanium | blue',    '405268', .61, .35, 0, 1),
    'D': ('Steel | graphite',   '212e41', .54, .39, 0, 1),
    'K': ('Recess | carbon',    '0c1625', .30, .52, 0, 1),
    'L': ('Position | ice',     'bcf5ff', .15, .25, 5, 1),
    'C': ('Drive | cyan',       '38c8ff', .25, .34, 3.5, 1),
    'A': ('Range | amber',      'ffb56b', .20, .29, 5, 1),
    'G': ('Bridge | laminate',  '83c5dd', .13, .17, 0, .125),
    'I': ('Habitat | chalk',    'e5e2d9', .14, .36, 0, 1),
    'F': ('Deck | slate',       '718196', .23, .49, 0, 1),
    'M': ('Fabric | ink',       '244968', .04, .67, 0, 1),
    'T': ('Fabric | marine',    '407990', .06, .59, 0, 1),
    'U': ('Trim | brass',       'c8a16b', .52, .34, 0, 1),
    'J': ('Habitat | reading',  'ffead3', .12, .28, 3.1, 1),
    'V': ('Hydroponics | jade', '478c76', .01, .60, 0, 1),
    'N': ('Hydroponics | mint', '8ab99a', .01, .59, 0, 1),
    'E': ('Energy | plasma',    '3ee5ff', .09, .26, 1.8, .38),
    'Z': ('Panel | clear',      'c3edff', .06, .21, 0, .08),
}
solids = []
decals = []
zones = {}
# Zone 0 is outside. Zones 1..4 are contiguous decks in descending order.
BRIDGE, HABITAT, ENGINEERING, OBSERVATORY = range(1,5)
sides = (-1, 1)
# Station, revolutions in the shared 20-second cycle. Rigid furnishings stay separate.
PROJECTION = 'D2   /   Orbital projection'
PLASMA = 'D3   /   Plasma vortex'
SPIN = {PROJECTION: (51.83, 1), PLASMA: (89.259, -4)}


def group(label, deck=0):
    global assembly
    assembly = label
    assert zones.setdefault(label,deck) == deck


def decal(sprite, p, right, up, *, glow=False):
    """A handed local basis prevents mirrored lettering on opposite walls."""
    quad = [tuple(c + (i*a + j*b)*.5 for c,a,b in zip(p,right,up))
            for i,j in ((-1,-1),(1,-1),(1,1),(-1,1))]
    decals.append((assembly,sprite,quad,glow))


def sign_x(sprite, x, y, z, w, h, side=1, glow=True):
    decal(sprite,(x,y,z),(0,side*w,0),(0,0,h),glow=glow)


def sign_y(sprite, x, y, z, w, h, side=-1, glow=True):
    decal(sprite,(x,y,z),(-side*w,0,0),(0,0,h),glow=glow)


def sign_z(sprite, x, y, z, w, h, side=1, glow=False):
    decal(sprite,(x,y,z),(0,side*w,0),(-side*h,0,0),glow=glow)


def solid(key, rings):
    assert key in PALETTE and len(rings) >= 2
    assert all(len(r) == len(rings[0]) for r in rings)
    solids.append((assembly, key, rings))


def rect(x, y, z, w, h, cut=0):
    a, b = w / 2, h / 2
    assert min(a, b) > cut >= 0
    if cut == 0:
        return [(x, y+i*a, z+j*b) for i, j in ((-1,-1), (1,-1), (1,1), (-1,1))]
    return [(x, y+u, z+v) for u, v in (
        (-a+cut,-b), (a-cut,-b), (a,-b+cut), (a,b-cut),
        (a-cut,b), (-a+cut,b), (-a,b-cut), (-a,-b+cut))]


def box(m, x, y, z, l, w, h, cut=0):
    assert l > 0
    solid(m, [rect(x+i*l/2, y, z, w, h, cut) for i in sides])


def span(m, a, b, y, z, w, h, cut=0):
    box(m, (a+b)/2, y, z, b-a, w, h, cut)


def loft(m, *rows):
    solid(m, [rect(*r) for r in rows])


def plate(m, x, y, z, l, w, h, c):
    # Clipped corners in plan, with a true flat upper surface.
    a, b = l/2, w/2
    assert min(a, b) > c > 0
    path = ((-a+c,-b), (a-c,-b), (a,-b+c), (a,b-c),
            (a-c,b), (-a+c,b), (-a,b-c), (-a,-b+c))
    solid(m, [[(x+u, y+v, z+i*h/2) for u, v in path] for i in sides])


def drum(m, x, y, z, r, h, n=12):
    solid(m, [[(x+r*cos((j+.5)*2*pi/n), y+r*sin((j+.5)*2*pi/n), z+i*h/2)
               for j in range(n)] for i in sides])


def strut(m, a, b, d):
    # Square bars in any direction. Cross with the least parallel axis.
    def cross(p, q):
        return (p[1]*q[2]-p[2]*q[1], p[2]*q[0]-p[0]*q[2], p[0]*q[1]-p[1]*q[0])

    def scaled(v):
        f = d / (2*sqrt(sum(k*k for k in v)))
        return tuple(k*f for k in v)

    axis = [j-i for i,j in zip(a,b)]
    u = scaled(cross(axis, (0,1,0) if abs(axis[1]) < max(abs(axis[0]),abs(axis[2])) else (0,0,1)))
    v = scaled(cross(axis, u))
    solid(m, [[tuple(t+i*p+j*q for t,p,q in zip(o,u,v))
                for i,j in ((-1,-1), (1,-1), (1,1), (-1,1))] for o in (a,b)])


def mast(x, y, z, h):
    d = 1 if h > 0 else -1
    box('D', x, y, z+d*.17, .37, .32, .46)
    box('S', x, y, z+h*.28, .14, .14, abs(h)*.56)
    box('B', x, y, z+h*.74, .071, .071, abs(h)*.54)
    if abs(h) > 1.8:
        box('A', x, y, z+h, .082, .082, .107)


def vent(x, y, z, l, w, n=6, sign=1):
    box('B', x, y, z, l, w, .15)
    box('K', x, y, z+.08*sign, l-.12, w-.13, .05)
    for i in range(n):
        box('S', x+l*((i+.5)/n-.5), y, z+.123*sign, .09, w-.08, .075)


def lights(x, y, z, n, step, length, key='L'):
    for i in range(n):
        if i % 7 != 3:
            box(key if i%5 else 'C', x+i*step, y, z, length, .075, .095)



def ring(key, x, y, z, outer, inner, depth, n=16, axis=2, segments=None, ratio=1.0):
    """An open stepped surround. Each sector has flat radial cap faces."""
    assert outer > inner > 0
    def point(r,i,d):
        theta = (i-.5)*2*pi/n
        a,b = r*cos(theta),r*sin(theta)*ratio
        u,v,w = ((d,a,b),(b,d,a),(a,b,d))[axis]
        return x+u, y+v, z+w
    for i in range(n) if segments is None else segments:
        solid(key,[[point(inner,i,d),point(outer,i,d),point(outer,i+1,d),point(inner,i+1,d)]
                   for d in (-depth/2,depth/2)])


def panel(key, a, b, width, depth):
    """Bevel-free beam between two points on the XZ plane, extruded along Y."""
    x,y,z = a
    u,v,w = b
    assert abs(v-y)<.00001
    norm = sqrt((u-x)**2+(w-z)**2)
    dx,dz = (w-z)*depth/(2*norm),-(u-x)*depth/(2*norm)
    solid(key,[[(p[0]+dx*j,y+sign*width/2,p[2]+dz*j)
                for p,j in ((a,1),(a,-1),(b,-1),(b,1))] for sign in sides])
