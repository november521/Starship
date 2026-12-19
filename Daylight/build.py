"""Daylight / 白昼号.  Run: blender -b -t 8 --factory-startup --python-exit-code 1 -P build.py
Optional arguments after -- : preview, model, final, verify.  All output goes beside this file.
Units are metres. Construction x=0 at nose, x=38 at exhaust. Deck z=0.
"""
import bpy, bmesh, math, sys, json
from pathlib import Path
from mathutils import Vector, Quaternion
from math import pi, sin, cos

OUT = Path(__file__).resolve().parent
(OUT / 'drafts').mkdir(exist_ok=True)
mode = sys.argv[-1] if '--' in sys.argv else 'final'
# Match the game's local deck: Minecraft (X,Y,Z) = Blender (-y,z,19-x).
layout_path = OUT.parent / 'core/src/main/resources/dev/starship/core/design/daylight.properties'
layout = dict(line.split('=', 1) for line in layout_path.read_text(encoding='ascii').splitlines()
              if line and not line.startswith('#'))
def integer(key):
    return int(layout[key])
def rows(key):
    return tuple(map(int,layout[key].split(',')))

WIDTH, HEIGHT = integer('cabin.width'), integer('cabin.height')
HALF = WIDTH / 2
OUTER = HALF + .5
FRONT, REAR = 19-integer('cabin.fore'), 19-integer('cabin.aft')
SILL = integer('window.sill')
ends = rows('window.rows')
WINDOWS = sorted((19-b,19-a) for a,b in zip(ends[::2],ends[1::2]))
TABLES = [18.5-z for z in rows('table.rows')]
H0, H1 = 19-integer('hatch.fore'),19-integer('hatch.aft')
HX = (H0+H1)/2
SLIDE, OUTWARD = float(layout['hatch.slide']), float(layout['hatch.out'])
HELM = integer('helm.column')
HX_SEAT = 18.5-integer('helm.row')
CUSHION = float(layout['helm.seat'])
assert WIDTH % 2 and HEIGHT == 3 and FRONT == 8 and REAR == 32
assert FRONT < WINDOWS[0][0] and WINDOWS[-1][1] < H0 < H1 < REAR
assert all(a < b for a,b in WINDOWS) and all(b < c for (_,b),(c,_) in zip(WINDOWS,WINDOWS[1:]))
assert all((x-1.5,x+1.5) in WINDOWS for x in TABLES)

S = bpy.context.scene
V = Vector
def xyz(x,y,z):
    return V((x-19,y,z))

if mode == 'verify':
    bpy.ops.wm.open_mainfile(filepath=str(OUT/'Daylight.blend'))
    S = bpy.context.scene
    assert not bpy.utils.blend_paths(absolute=True,packed=False)
    def metrics():
        models = [o for o in bpy.context.scene.objects if o.type=='MESH']
        coords = [o.matrix_world@v.co for o in models for v in o.data.vertices]
        print('GEOMETRY',len(models),'meshes',sum(len(o.data.loop_triangles) for o in models),'triangles')
        print('BOUNDS',[(round(min(v[i] for v in coords),3),round(max(v[i] for v in coords),3)) for i in range(3)])
        assert all(math.isfinite(c) for v in coords for c in v)
        assert abs(max(v.x for v in coords)-min(v.x for v in coords)-38)<.01
    metrics()
    def check_grid(value):
        root=bpy.data.objects['Daylight']
        root['hatch']=value
        root.update_tag()
        bpy.context.view_layer.update()
        deps=bpy.context.evaluated_depsgraph_get()
        def ray(x,y,z,direction,distance):
            hit,p,_,_,ob,_=S.ray_cast(deps,xyz(x,y,z),V(direction),distance=distance)
            return ob.name.split('.')[0] if hit else '',p
        for x in (H0+.01,HX,H1-.01):
            for z in (.125,1.5,2.875):
                name,_=ray(x,-6,z,(0,1,0),3)
                assert bool(name) == (value==0),('door',value,x,z,name)
        for y in (-.49,.49):
            for z in (.06,1.85,2.96):
                assert not ray(FRONT+.01,y,z,(1,0,0),REAR-FRONT-.02)[0],('aisle',y,z)
        for s in (-1,1):
            for x in range(FRONT,H0):
                for z in (.5,1.5,2.5):
                    name,_=ray(x+.5,s*3.49,z,(0,s,0),1)
                    pane=any(a<=x<b for a,b in WINDOWS) and z>SILL
                    assert (name=='Panorama')==pane and name,('wall',s,x,z,name)
            for x in TABLES:
                for i in (-1,0,1):
                    name,_=ray(x+i,s*(HALF-.5),2.9,(0,0,-1),2.89)
                    assert name==('Seat' if i else 'Reading table'),('booth',s,x,i,name)
        for x in range(FRONT,REAR):
            for column in range(-(WIDTH//2),WIDTH//2+1):
                for dz,expected in [(1,HEIGHT),(-1,0)]:
                    name,p=ray(x+.5,column,.02,(0,0,dz),3.1)
                    if dz>0 and abs(column)==HALF-.5 and any(abs(x+.5-k)<=1 for k in TABLES):
                        continue
                    assert name and abs(p.z-expected)<.001,('deck',x,column,dz,name,p)
        print('GRID PASS',value,'hatch, aisle, glazing, booths, floor and ceiling')
    check_grid(0)
    check_grid(1)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(OUT/'Daylight.glb'))
    metrics()
    print('VERIFIED')
    sys.exit(0)

bpy.ops.wm.read_factory_settings(use_empty=True)
S=bpy.context.scene
S.name='Daylight  /  白昼号'
S.unit_settings.system='METRIC'
S.render.engine='CYCLES'
S.render.image_settings.file_format='PNG'
S.render.image_settings.color_mode='RGB'
S.render.use_file_extension=True
S.render.resolution_percentage=100
S.render.fps=24
S.cycles.samples=16
S.render.use_stamp=False
S.render.use_stamp_filename=False
S.cycles.use_denoising=True
S.cycles.max_bounces=5
S.cycles.transparent_max_bounces=12
S.cycles.sample_clamp_indirect=2
S.view_settings.view_transform='Khronos PBR Neutral'
bpy.context.preferences.filepaths.save_version=0

def group(name,parent=None):
    c=bpy.data.collections.new(name)
    (parent or S.collection).children.link(c)
    return c
craft=group('DAYLIGHT   /   白昼号')
body=group('01   /   一体式船身',craft)
roof=group('02   /   顶盖 · 可隐藏',craft)
glass=group('03   /   舷窗',craft)
engine=group('04   /   推进器',craft)
door=group('05   /   侧舱门与踏板',craft)
bridge=group('06   /   驾驶舱',craft)
inside=group('07   /   舱内照明与地板',craft)
seats=group('08   /   可选桌椅',craft)
studio=group('STUDIO   /   灯光与相机')

def empty(name,col,loc,parent=None):
    ob=bpy.data.objects.new(name,None)
    col.objects.link(ob)
    ob.location=loc
    ob.empty_display_size=.42
    ob.parent=parent
    return ob
root=empty('Daylight',craft,(0,0,0))
root['hatch']=0.0
root.id_properties_ui('hatch').update(min=0.,max=1.,description='Side hatch  0 = sealed, 1 = open')
root['step']=1.0
root.id_properties_ui('step').update(min=0.,max=1.,description='Boarding steps  0 = stowed, 1 = extended')
root['forward']='-X'
root['deck_m']=0.0
root['block_size_m']=1.0
def drive(obj,attr,axis,prop,expr):
    d=obj.driver_add(attr,axis).driver
    v=d.variables.new()
    v.name='u'
    v.type='SINGLE_PROP'
    v.targets[0].id=root
    v.targets[0].data_path='["'+prop+'"]'
    d.expression=expr

def mat(name,rgb,rough=.38,metal=.0,emit=0,alpha=1.):
    m=bpy.data.materials.new(name)
    m.use_nodes=True
    m.diffuse_color=(*rgb,alpha)
    b=m.node_tree.nodes.get('Principled BSDF')
    def p(k,v): b.inputs[k].default_value=v
    p('Base Color',(*rgb,1))
    p('Metallic',metal)
    p('Roughness',rough)
    if emit:
        p('Emission Color',(*rgb,1))
        p('Emission Strength',emit)
    if alpha<1:
        p('Alpha',alpha)
        p('Specular IOR Level',.15)
        m.surface_render_method='BLENDED'
        m.use_transparency_overlap=False
        m.use_backface_culling=False
    return m
W=mat('01   Porcelain white',(.91,.91,.91),.34,.09)
B=mat('02   Carbon',(.009,.011,.016),.38,.36)
G=mat('03   Smoke glass',(.003,.005,.009),.19,.2,alpha=.579)
L=mat('04   Running lights',(.93,.97,1),.27,emit=4)
D=mat('05   Deck graphite',(.083,.09,.105),.54,.15)
J=mat('09   Shadow joints',(.034,.038,.049),.6)
F=mat('06   Frost seats',(.55,.56,.58),.63)
A=mat('07   Cabin strips',(1,.94,.85),.29,emit=3.0)
T=mat('08   Instruments',(.41,.74,1),.24,emit=1.45)

# All construction solids use closed rings. Recompute outward normals before adding bevels.
def mesh(name,c,m,points,faces,bevel=0,parent=None):
    me=bpy.data.meshes.new(name)
    ob=bpy.data.objects.new(name,me)
    c.objects.link(ob)
    ob.parent=parent or root
    coords=[xyz(*p) for p in points]
    center=sum(coords,V((0,0,0)))/len(coords)
    ob.location=center-(parent.location if parent else V((0,0,0)))
    me.from_pydata([v-center for v in coords],[],faces)
    me.materials.append(m)
    me.update()
    bm=bmesh.new()
    bm.from_mesh(me)
    bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
    assert all(e.is_manifold for e in bm.edges), name
    assert all(f.calc_area()>1e-7 for f in bm.faces),name
    bm.to_mesh(me)
    bm.free()
    me.update()
    if bevel:
        mod=ob.modifiers.new('Edge light','BEVEL')
        mod.width=bevel
        mod.segments=1
        mod.limit_method='ANGLE'
        mod.angle_limit=.42
        mod.harden_normals=True
    return ob

def solid(name,c,m,rings,b=0,parent=None,closed=False):
    k=len(rings[0])
    assert all(len(r)==k for r in rings)
    f=[]
    for i in range(len(rings) if closed else len(rings)-1):
        for j in range(k):
            a=i*k
            e=(i+1)%len(rings)*k
            h=(j+1)%k
            f.append([a+j,a+h,e+h,e+j])
    if not closed:
        f+=[list(range(k))[::-1],list(range((len(rings)-1)*k,len(rings)*k))]
    return mesh(name,c,m,[p for r in rings for p in r],f,b,parent)

def box(name,c,m,x,y,z,l,w,h,b=0,parent=None):
    return solid(name,c,m,[[(x+l*u/2,y+w*v/2,z+h*t/2) for u,v in ((-1,-1),(1,-1),(1,1),(-1,1))] for t in (-1,1)],b,parent)
def cross(name,c,m,profiles,b=0):
    return solid(name,c,m,[[(x,y,z) for y,z in prof] for x,prof in profiles],b)
def prism(name,c,m,x1,x2,prof,b=0):
    return cross(name,c,m,[(x1,prof),(x2,prof)],b)
def panel(name,c,m,y1,y2,prof,b=0,parent=None):
    return solid(name,c,m,[[(x,y,z) for x,z in prof] for y in [y1,y2]],b,parent)
def octagon(l,r,bot,top,d):
    return [(l+d,bot),(r-d,bot),(r,bot+d),(r,top-d),(r-d,top),(l+d,top),(l,top-d),(l,bot+d)]

# Continuous lower keel and chamfered skirt
def floor_profile(width,z,inset):
    return [(-width,-.0625 if width==OUTER else 0),(width,-.0625 if width==OUTER else 0),(width-inset,z),(-width+inset,z)]
cross('Belly   /   continuous keel',body,W,[(x,floor_profile(w,z,d)) for x,w,z,d in [
    (0,2.02,-.11,.095),(.38,2.39,-.484,.27),(.62,2.454,-.72,.38),(2.0,2.821,-.94,.53),(4.55,OUTER,-1,.61),
    (32,OUTER,-1,.61),(34.75,2.63,-.81,.48),(35.6,2.3,-.56,.36)]])
prism('Lower fairing',body,B,5.1,31.85,[(-2.12,-.99),(2.12,-.99),(2,-1.055),(-2,-1.055)])
for sign in [-1,1]:
    # Lamps sit directly on sloped lower prow
    def lens(label,material,width,height,offset):
        p=V((.315,sign*1.62,-.42))
        u=V((0,1,0))
        v=V((-.62,0,.61)).normalized()
        n=V((-.61,0,-.62)).normalized()
        return solid(label,body,material,[[p+a*u+b*v+q*n for a,b in octagon(-width/2,width/2,-height/2,height/2,.04)] for q in (offset,offset+.035)])
    lens('Lamp mask',B,1.10,.426,-.016)
    lens('Lamp blade',L,.84,.105,.018)

# U-shaped flight deck glazing with a wraparound corner. Two skins of surround,
# one optically thin glass skin visible from either side.
def bow(x,w,corner,end,z):
    left=[(FRONT,-OUTER,z),(end,-OUTER,z),(x+.38,-w-corner,z),(x,-w,z)]
    return left+[(a,-b,h) for a,b,h in left[::-1]]
def inner(r,d,shift=0):
    return [(x+(d if i in (2,3,4,5) else 0),y-math.copysign(d,y),z+shift) for i,(x,y,z) in enumerate(r)]
def strip(name,c,m,r1,r2,thick,b=0):
    return solid(name,c,m,[r1+inner(r1,thick)[::-1],r2+inner(r2,thick)[::-1]],b)
n0=[(x,y,-.0625 if abs(y)==OUTER else z) for x,y,z in bow(0,2.02,.37,4.55,0)]
n1=bow(.41,2.21,.36,4.55,.4)
n2=bow(1.64,2.75,.42,6,1)
solid('Nose   /   sill',body,W,[n0+inner(n0,.5)[::-1],n1+inner(n1,.5)[::-1],n2+inner(n2,.5)[::-1]])
# Fill the hood up to the inner console (no gaps under windshield)
solid('Nose   /   inner coaming',bridge,B,[inner(r,.458)[2:6]+[(6,2.32,r[0][2]),(6,-2.32,r[0][2])] for r in (n0,n1,n2)])
n3=bow(3.96,3.05,.35,6,3)
strip('Wraparound windshield',glass,G,inner(n2,.042),inner(n3,.042),.032)
def beam(name,c,m,p,q,w,d):
    a,b=V(p),V(q)
    ob=box(name,c,m,*((a+b)/2),w,d,(b-a).length)
    ob.rotation_mode='QUATERNION'
    ob.rotation_quaternion=(b-a).to_track_quat('Z','Y')
    return ob
for i in (3,4):
    beam('Windscreen joint',body,W,n2[i],n3[i],.068,.077)
for s in (-1,1):
    box('Sill edge',bridge,D,7,s*3.6875,.9921875,2,.3125,.015625)
    box('Windshield upright',body,W,6,s*3.875,2,.0625,.25,2)

# Headers, top cover and dorsal lift. All roof panels can be hidden as one collection.
solid('Brow',roof,W,[n3,bow(4.22,2.92,.34,6.08,3.36),
    [(8,-3.415,3.8),(6.2,-3.415,3.8),(5.25,-2.68,3.8),(4.98,-2.36,3.8),
     (4.98,2.36,3.8),(5.25,2.68,3.8),(6.2,3.415,3.8),(8,3.415,3.8)]])
# A flush ceiling. The two luminous rails occupy recesses above the 3-block clearance.
prism('Cabin roof',roof,W,FRONT,REAR,[
    (-OUTER,3.0625),(OUTER,3.0625),(OUTER,3.36),(OUTER-.585,3.8),
    (-OUTER+.585,3.8),(-OUTER,3.36)])
panel('Spine',roof,W,-1.28,1.28,[(10.5,3.79),(11.6,4),(29.8,4),(31.05,4.23),(34.62,4.23),(35.13,3.73),(32,3.73),(31.8,3.79)],.035)
box('Ceiling centre',roof,W,20,0,3.03125,24,3.75,.0625)
for s in (-1,1):
    box('Ceiling shoulder',roof,W,20,s*2.8125,3.03125,24,1.375,.0625)
    box('Ceiling track',roof,D,20,s*2,3.039,24,.25,.047)
    for i in range(6):
        box('Cove light',roof,A,10+i*4,s*2,3.015625,3.875,.125,.03125)
    # Long flat service runs between the roof spine and the chamfers.
    box('Dorsal reveal',roof,B,20,s*2.875,3.801,20,.09375,.012)
    for i in (10,29):
        box('Dorsal light',roof,L,i+.5,s*2.875,3.809,.875,.0625,.01)

# Frame the full rectangular clear opening from the outside. Gaskets and chamfers
# never steal the corners of a buildable block or intrude into the cabin.
def rect(a,b,lo,hi):
    return [(a,lo),(b,lo),(b,hi),(a,hi)]

def ring_panel(name,c,m,s,rings):
    solid(name,c,m,[[(x,s*y,z) for x,z in r] for r,y in rings],closed=True)

def flat_faces(name,c,m,quads):
    # Only visible surfaces; no end caps coincident with a neighbouring wall.
    me=bpy.data.meshes.new(name)
    verts=[v for quad in quads for v in quad]
    me.from_pydata(verts,[],[(i,i+1,i+2,i+3) for i in range(0,len(verts),4)])
    me.materials.append(m)
    ob=bpy.data.objects.new(name,me)
    c.objects.link(ob)
    ob.parent=root

def bay(s,a,b):
    edge=rect(a,b,SILL,HEIGHT)
    reveal=rect(a-.0625,b+.0625,SILL-.0625,HEIGHT+.0625)
    frame=rect(a-.125,b+.125,SILL-.125,HEIGHT+.125)
    # The dark outer lip clears the white jamb. Keep the clear aperture at full size.
    ring_panel('Window seal',body,B,s,[(edge,OUTER+.00390625),(edge,OUTER+.015625),
              (reveal,OUTER+.046875),(frame,OUTER+.046875),(frame,OUTER-.015625),(reveal,OUTER-.015625)])
    flat_faces('Panorama',glass,G,[
        [xyz(x,s*(OUTER-.1875),z) for x,z in edge[::s]],
        [xyz(x,s*(OUTER-.15625),z) for x,z in edge[::-s]]])
    # Thin horizontal reveal on the outside of the sill, under the glazing.
    box('Lower reveal',body,B,(a+b)/2,s*(OUTER+.003),.4375,b-a-.25,.012,.046875)

for s in (-1,1):
    centre=s*(HALF+.25)
    def wall(name,a,b,lo=-.0625,hi=HEIGHT+.0625):
        box(name,body,W,(a+b)/2,centre,(lo+hi)/2,b-a,.5,hi-lo)
    cursor=FRONT
    for a,b in WINDOWS:
        wall('Window post',cursor,a)
        wall('Window sill',a,b,hi=SILL)
        wall('Window lintel',a,b,lo=HEIGHT)
        bay(s,a,b)
        cursor=b
    if s==1:
        wall('Service wall',cursor,REAR)
    else:
        wall('Hatch forward jamb',cursor,H0)
        wall('Hatch aft jamb',H1,REAR)
        wall('Door header',H0,H1,lo=HEIGHT)

# The deck is one flush surface. Small coplanar faces share two materials and
# are batched at export, with no per-cell entities, meshes or texture atlas.
def floor_tiles():
    # Rectangular tiles over a single continuous recessed joint bed.
    box('Floor backing',inside,J,19,0,-.0546875,26,WIDTH,.078125)
    # Route the service lights along the outer edges of the one-block aisle.
    spans={D:[],J:[],A:[],F:[]}
    def tile(m,x0,x1,y0,y1):
        if x1>x0 and y1>y0: spans[m].append((x0,x1,y0,y1))
    gap=1/128
    for x in range(6,REAR):
        tile(J,x,x+gap,-HALF,HALF)
        tile(J,x+1-gap,x+1,-HALF,HALF)
        for col in range(-(WIDTH//2),WIDTH//2+1):
            lo,hi=col-.5,col+.5
            tile(J,x+gap,x+1-gap,max(-HALF,lo-gap),lo+gap)
            if col == WIDTH//2:
                tile(J,x+gap,x+1-gap,hi-gap,hi)
            if col==0 and x>=FRONT:
                tile(D,x+gap,x+1-gap,lo+.046875,hi-.046875)
                for t in [lo+gap,hi-.046875]:
                    tile(A if x%5==0 or H0<=x<H1 else F,x+gap,x+1-gap,t,t+.046875-gap)
            else:
                tile(D,x+gap,x+1-gap,lo+gap,hi-gap)
    for m,tiles in spans.items():
        flat_faces('Deck tiles',inside,m,[
            [xyz(a,c,0),xyz(b,c,0),xyz(b,d,0),xyz(a,d,0)] for a,b,c,d in tiles])
floor_tiles()
# Flush rear lockers recessed into the machinery bulkhead. No protrusions past x=32.
box('Pressure wall',body,D,32.125,0,1.5,.125,WIDTH,3)
box('Centre spine',body,W,32.0625,0,1.5,.125,1,3)
for s in (-1,1):
    for edge in (-1,1):
        box('Locker rail',body,W,32.0625,2*s,1.5+edge*1.375,.125,3,.25)
    for column in (1,2,3):
        box('Rear locker',body,W,32.0625,column*s,1.5,.09375,.96875,2.4375,.016)
        box('Grip',body,D,32.0078125,(column-.32)*s,1.5,.015625,.0625,.4375)
# Side hatch clears the full 2 x 3 opening. Blender and the renderer read the same offsets.
hatch=empty('Hatch slider',door,xyz(HX,-OUTER,0),root)
drive(hatch,'location',0,'hatch',f'{HX-19}-{SLIDE}*max(0,(u-0.18)/0.82)')
drive(hatch,'location',1,'hatch',f'-{OUTER}-{OUTWARD}*min(u/0.18,1)')
box('Door seal',door,B,HX,-OUTER+.03125,1.5,2.125,.1875,3.125,.03125,hatch)
box('Hatch panel',door,W,HX,-OUTER-.09375,1.5,2,.09375,3,.03125,hatch)
panel('Porthole',door,B,-OUTER-.14,-OUTER-.15625,rect(HX-.5,HX+.5,1.5,2.5),.006,hatch)
box('Touch plate',door,B,HX+.75,-OUTER-.15625,1.25,.1875,.046875,.5,.012,hatch)
box('Access light',door,L,HX+.75,-OUTER-.1875,1.3125,.0625,.015625,.1875,0,hatch)
box('Threshold',door,D,HX,-HALF-.25,-.03125,H1-H0,.5,.0625)
step=empty('Boarding stair',door,xyz(HX,-OUTER,0),root)
drive(step,'location',1,'step',f'{-OUTER+2}-2*u')
for i in range(3):
    box('Step',door,W,HX,-OUTER-.1875-.375*i,-.125-.3125*i,2,.375,.21875,.02,step)
    box('Step inlay',door,D,HX,-OUTER-.1875-.375*i,-.0078125-.3125*i,1.875,.25,.015625,.003,step)
for s in (-1,1):
    rail=box('Step stringer',door,B,HX+s*.8125,-OUTER-.5,-.5,.109,1.4375,.125,0,step)
    rail.rotation_euler[0]=.695

# Compact rear drive cluster. Four propulsors with nested ceramic cowls & annular nozzles.
def tail_section(w,t):
    return [(-w,0),(w,0),(w,t-.44),(w-.585,t),(-w+.585,t),(-w,t-.44)]
cross('Tail',engine,W,[(32.125,tail_section(OUTER,3.8)),(34.85,tail_section(2.77,3.8)),(35.7,tail_section(2.32,3.43))])
for s in (-1,1):
    box('Tail seam',body,W,32.0625,s*(HALF+.25),1.505,.125,.5,3.135)
prism('Roof return',roof,W,32,32.125,[(-4,3),(4,3),(4,3.36),(3.415,3.8),(-3.415,3.8),(-4,3.36)])
box('Dorsal fairing',engine,W,33.8,0,3.75,2.64,2.58,.32,.1)
prism('Transom',engine,B,35.46,35.99,octagon(-2.05,2.05,-.51,3.36,.41),.044)
prism('Aft shield',engine,W,35.92,36.25,octagon(-1.67,1.67,-.27,3,.32),.063)
for i in range(3):
    box('Radiator',engine,B,36.25,0,1.13+.251*i,.052,2.12,.117,.022)
def ring(x,y,z,r,sides=16):
    return [(x,y+r*cos((i+.5)*2*pi/sides),z+r*sin((i+.5)*2*pi/sides)) for i in range(sides)]
for s in (-1,1):
    for j in [0,1]:
        y=s*3.1875
        z=.397+2.21*j
        def cowling(a,r,d):
            return (a,octagon(y-r,y+r,z-r,z+r,d))
        cross('Ceramic shroud',engine,W,[cowling(32.125+.18*j,.71,.26),cowling(32.88,1.09,.41),cowling(36.25,1.09,.41),cowling(36.72,.94,.37)],.021)
        solid('Thrust collar',engine,B,[ring(x,y,z,r) for x,r in [(36.63,.92),(36.89,.94),(37.12,.89),(37.91,.89),(38,.86),(38,.699),(37.86,.65),(37.35,.55),(36.63,.54)]],closed=True)
        solid('Nozzle inner',engine,D,[ring(36.66,y,z,.59),ring(37.42,y,z,.596)])
        solid('Drive ring',engine,L,[ring(x,y,z,r) for x,r in [(37.42,.54),(37.48,.54),(37.48,.428),(37.42,.428)]],closed=True)
        solid('Drive core',engine,B,[ring(37.38,y,z,.40),ring(37.57,y,z,.342)])
        for sign in (-1,1):
            box('Status marker',engine,L,37.50,y+sign*.878,z,.448,.024,.06,.006)

# Four opposing pairs. Every chair, armrest and table fits within its own cell.
# The backrest faces away from its table, leaving room for knees below the top.
def chair(c,x,y,sgn):
    def piece(label,m,offset,height,length,width,depth,edge=0):
        assert abs(offset)+length/2 <= .5 and width<=1
        box(label,c,m,x+sgn*offset,y,height,length,width,depth,edge)
    piece('Seat plinth',D,0,.0625,.625,.625,.125,.025)
    piece('Seat stem',B,-.0625,.25,.375,.5,.3125,.02)
    piece('Seat pan',B,0,.34375,.8125,.875,.125,.03125)
    piece('Seat',F,.0625,CUSHION-.078125,.6875,.75,.15625,.04)
    piece('Back shell',W,-.390625,.90625,.1875,.875,1.25,.046875)
    piece('Backrest',D,-.25,.90625,.15625,.75,.78125,.047)
    piece('Headrest',F,-.265625,1.390625,.125,.6875,.203125,.04)
    piece('Seat notch',B,-.4921875,1.2265625,.015625,.5,.046875)
    for side in [-1,1]:
        box('Armrest',c,B,x-.0625*sgn,y+side*.4375,.6875,.6875,.09375,.125,.018)
        box('Arm brace',c,D,x-.125*sgn,y+side*.4375,.5,.1875,.078125,.28125)

for s in [-1,1]:
    chair(bridge,HX_SEAT,s*HELM,-1)
    box('Console',bridge,D,6.375,s*HELM,1,.984375,1.75,.25,.055)
    panel('Instrument binnacle',bridge,B,s*(HELM+.75),s*(HELM-.75),[(5.875,1.05),(6.13,1.42),(6.24,1.42),(6.57,1.05)],.02)
    def readout(label,m,dy,dz,length,height,depth):
        pos=V((6.405,s*HELM,1.235))+V((-.33,0,.37)).normalized()*dz+V((.37,0,.33)).normalized()*depth
        box(label,bridge,m,pos.x,pos.y+dy,pos.z,.009,length,height).rotation_euler.y=.728
    for j in [-1,1]:
        readout('Instrument panel',B,j*.35,0,.63,.389,.009)
        readout('Horizon',T,j*.35,.102,.51,.018,.017)
        for k in range(4):
            readout('Indicator',T,j*.35-.195+k*.126,-.102+.013*k,.081,.054+.026*k,.017)
        box('Console control',bridge,B,6.73,s*HELM+j*.29,1.147,.184,.323,.071,.012)
    box('Console edge',bridge,A,6.87,s*HELM,.99,.01,1.41,.021)
    box('Pedestal',bridge,D,6.25,s*HELM,.445,.75,.875,.89,.056)
box('Center pedestal',bridge,D,5.29,0,1.124,.62,.546,.532,.046)
box('Center plot',bridge,B,5.36,0,1.53,.116,1.02,.606,.04)
box('Plot bearing',bridge,T,5.43,0,1.53,.024,.806,.016)
for k in range(16):
    ang=k*pi/8
    box('Reticle',bridge,T,5.432,.185*cos(ang),1.53+.185*sin(ang),.024,.062,.017).rotation_euler.x=ang+pi/2
box('Plot center',bridge,L,5.44,0,1.53,.015,.043,.066)
box('Flight strip',roof,L,5.58,0,3,.07,3.32,.031)
for x in TABLES:
    for s in [-1,1]:
        y=s*(HALF-.5)
        for j in (-1,1):
            chair(seats,x+j,y,-j)
        box('Table foot',seats,D,x,y,.046875,.5625,.625,.09375,.02)
        box('Table support',seats,B,x,y,.5,.1875,.375,.875,.025)
        box('Table edge',seats,D,x,y,.875,.8125,.875,.0625,.018)
        box('Reading table',seats,W,x,y,.953125,.875,.9375,.09375,.032)

# Render a real Blender studio scene. Tiny stars are camera-only, no image textures.
world=bpy.data.worlds.new('Midnight')
S.world=world
world.use_nodes=True
N=world.node_tree.nodes
link=world.node_tree.links.new
env=N.get('Background')
env.inputs[0].default_value=(.73,.81,1,1)
env.inputs[1].default_value=.34
bg=N.new('ShaderNodeBackground')
sky=N.new('ShaderNodeTexVoronoi')
sky.inputs['Scale'].default_value=63.
noise=N.new('ShaderNodeValToRGB')
noise.color_ramp.elements[0].position=.001
noise.color_ramp.elements[0].color=(1.48,1.67,1.96,1)
noise.color_ramp.elements[1].position=.042
noise.color_ramp.elements[1].color=(.009,.015,.036,1)
tex=N.new('ShaderNodeTexCoord')
link(tex.outputs['Window'],sky.inputs[0])
link(sky.outputs[0],noise.inputs[0])
link(noise.outputs[0],bg.inputs[0])
mix=N.new('ShaderNodeMixShader')
link(N.new('ShaderNodeLightPath').outputs[0],mix.inputs[0])
link(env.outputs[0],mix.inputs[1])
link(bg.outputs[0],mix.inputs[2])
link(mix.outputs[0],N.get('World Output').inputs[0])
def softbox(n,p,look,size,width,power,color):
    lamp=bpy.data.lights.new(n,'AREA')
    lamp.shape='RECTANGLE'
    lamp.size=size
    lamp.size_y=width
    lamp.energy=power
    lamp.color=color
    o=bpy.data.objects.new(n,lamp)
    studio.objects.link(o)
    o.location=V(p)
    o.rotation_euler=(V(look)-o.location).to_track_quat('-Z','Y').to_euler()
    return o
softbox('Long key',(-9,-11,20),(-4,0,0),31,9,5080,(1,.983,.956))
softbox('Forward fill',(-27,-12,6),(-9,0,2),14,7,1760,(.79,.88,1))
softbox('Port bounce',(15,-22,4),(14,0,0),16,13,3300,(.87,.93,1))
softbox('Edge light',(8,12,11),(6,0,0),27,4,4400,(.78,.89,1))
softbox('Aft card',(29,5,3),(15,0,0),9,9,1580,(.78,.86,1))
for x in (-11,-3,6,11):
    softbox('Cabin wash',(x,0,2.98),(x,0,0),4.4,3.5,105,(1,.962,.90))
softbox('Bridge wash',(-14.85,0,2.92),(-12,0,1.2),1.2,3,83,(.82,.91,1))

def camera(name,direction,ratio,margin):
    data=bpy.data.cameras.new(name)
    ob=bpy.data.objects.new(name,data)
    studio.objects.link(ob)
    data.type='ORTHO'
    data.clip_end=350
    rot=V(direction).to_track_quat('Z','Y')
    ob.rotation_euler=rot.to_euler()
    vertices=[rot.inverted()@(o.matrix_world@v.co) for o in craft.all_objects if o.type=='MESH' for v in o.data.vertices]
    bound=[(min(p[i] for p in vertices),max(p[i] for p in vertices)) for i in (0,1)]
    data.ortho_scale=max((b-a)*q for (a,b),q in zip(bound,(1,ratio)))*margin
    ob.location=rot@V((*[(a+b)*.5 for a,b in bound],80))
    return ob
bpy.context.view_layer.update()
hero=camera('01   Daylight',(-1.145,-1,.308),2.0,1.115)
hero.data.type='PERSP'
hero.location=hero.rotation_euler.to_matrix()@V((0,0,85))+V((0,0,1.5))
def fit_perspective(cam,ratio,margin):
    inv=cam.rotation_euler.to_matrix().transposed()
    vv=[inv@(o.matrix_world@v.co-cam.location) for o in craft.all_objects if o.type=='MESH' for v in o.data.vertices]
    uv=[-v/v.z for v in vv]
    (x,X),(y,Y)=[(min(p[i] for p in uv),max(p[i] for p in uv)) for i in (0,1)]
    size=max(X-x,(Y-y)*ratio)*margin
    cam.data.lens=cam.data.sensor_width/size
    cam.data.shift_x=(x+X)/(2*size)
    cam.data.shift_y=(y+Y)/(2*size)
fit_perspective(hero,2.0,1.105)
aft=camera('02   Engines',(1.14,-1,.53),2.0,1.13)
top=camera('03   Deck',(0,0,1),3.35,1.11)
top.rotation_euler=(0,0,0)
side=camera('04   Profile',(0,-1,0),3.35,1.11)
def onboard(name,eye,aim):
    data=bpy.data.cameras.new(name)
    data.lens=21
    data.clip_start=.025
    ob=bpy.data.objects.new(name,data)
    studio.objects.link(ob)
    ob.location=xyz(*eye)
    ob.rotation_euler=(xyz(*aim)-ob.location).to_track_quat('-Z','Y').to_euler()
    return ob
deck=onboard('05   Bridge',(10.68,-.27,2.12),(4.4,.14,1.28))
lounge=onboard('06   Saloon',(23.875,-.79,2.015),(26.45,2.72,1.23))
lounge.data.lens=29
aisle=onboard('07   Centre aisle',(30.7,0,1.81),(12,0,1.25))
aisle.data.lens=23
S.camera=hero
S.render.resolution_x=2240
S.render.resolution_y=1120
S.render.filepath='//Daylight.png'
bpy.context.view_layer.objects.active=root
root.select_set(True)
studio.hide_select=True
for ob in studio.objects:
    ob.hide_set(True)
for screen in bpy.data.screens:
    for a in screen.areas:
        if a.type=='VIEW_3D':
            view=a.spaces.active
            view.overlay.show_overlays=False
            view.shading.color_type='MATERIAL'
            view.shading.light='STUDIO'
            view.shading.show_specular_highlight=True
            view.region_3d.view_rotation=hero.rotation_euler.to_quaternion()
            view.region_3d.view_distance=28
            view.region_3d.view_location=(0,0,1.48)
            view.region_3d.view_perspective='ORTHO'

def export_glb():
    # Batch rigid meshes by material for the runtime GLB only. Keep the hatch
    # and the stair as separate transforms. The source .blend remains editable.
    batches={}
    for o in list(craft.all_objects):
        if o.type=='MESH':
            # Keep silhouette chamfers, drop sub-pixel edge highlights on small fittings
            # in the real-time model. The editable .blend retains every modifier.
            for modifier in list(o.modifiers):
                if modifier.type=='BEVEL' and modifier.width<.039 and not o.name.startswith(('Reading table','Step','Hatch panel','Door seal')):
                    o.modifiers.remove(modifier)
            key=(o.parent,o.data.materials[0],o.users_collection[0]==seats)
            batches.setdefault(key,[]).append(o)
    for (parent,material,optional),objects in batches.items():
        bpy.ops.object.select_all(action='DESELECT')
        for ob in objects:
            ob.select_set(True)
        bpy.context.view_layer.objects.active=objects[0]
        bpy.ops.object.convert(target='MESH')
        bpy.ops.object.join()
        bpy.context.active_object.name=('Seats' if optional else parent.name)+'  '+material.name
    for o in craft.all_objects:
        o.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(OUT/'Daylight.glb'),export_format='GLB',use_selection=True,
        export_apply=True,export_extras=True,export_animations=False,export_yup=True,export_texcoords=False)

S.cycles.device='CPU'

def render(cam,file,w,h):
    S.camera=cam
    S.render.resolution_x=w
    S.render.resolution_y=h
    S.render.filepath=str(OUT/(file+'.png'))
    bpy.ops.render.render(write_still=True)

if mode=='model':
    bpy.ops.wm.save_as_mainfile(filepath=str(OUT/'Daylight.blend'))
    export_glb()
elif mode=='preview':
    S.cycles.samples=4
    render(lounge,'drafts/grid-lounge',1024,576)
    render(aisle,'drafts/grid-aisle',1024,576)
    render(hero,'drafts/grid-hero',1120,560)
    roof.hide_render=True
    render(top,'drafts/grid-deck',1500,448)
elif mode=='cutaway':
    root['hatch']=1.0
    root.update_tag()
    bpy.context.view_layer.update()
    roof.hide_render=True
    render(top,'Deck',2010,600)
elif mode=='draft':
    S.cycles.samples=5
    render(hero,'drafts/draft',1120,560)
    root['hatch']=1.0
    root.update_tag()
    bpy.context.view_layer.update()
    render(aft,'drafts/aft-test',940,470)
    roof.hide_render=True
    render(top,'drafts/view-test',1206,360)
else:
    bpy.ops.wm.save_as_mainfile(filepath=str(OUT/'Daylight.blend'))
    render(hero,'Daylight',2240,1120)
    root['hatch']=1.0
    root.update_tag()
    bpy.context.view_layer.update()
    render(aft,'Boarding',1800,900)
    render(deck,'Cockpit',1520,760)
    render(lounge,'Lounge',1600,900)
    render(aisle,'Aisle',1600,900)
    roof.hide_render=True
    render(top,'Deck',2010,600)
    roof.hide_render=False
    root['hatch']=0.0
    root.update_tag()
    bpy.context.view_layer.update()
    export_glb()
