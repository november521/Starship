"""Additional orbit lighting study. Does not change the model or add assets to the game.

blender -b --factory-startup -P Gungnir/stage.py -- preview passage horizon
blender -b --factory-startup -P Gungnir/stage.py -- render
"""
from pathlib import Path
from math import sqrt
import sys
import bpy
import bmesh
from mathutils import Vector as V, Quaternion

HERE=Path(__file__).resolve().parent
args=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else ['render']
assert args[0] in ('preview','render')
draft=args[0]=='preview'
bpy.ops.wm.open_mainfile(filepath=str(HERE/'Gungnir.blend'),load_ui=False)
scene=bpy.context.scene
scene.frame_set(1)
scene.cycles.samples=6 if draft else 48
scene.cycles.use_denoising=True
scene.cycles.transparent_max_bounces=14
scene.cycles.max_bounces=4
stage=bpy.data.collections.new('Orbit   /   temporary scenery')
scene.collection.children.link(stage)
hull=next(c for c in scene.collection.children if c.name.startswith('GUNGNIR'))
points=[obj.matrix_world @ V(p) for obj in hull.all_objects if obj.type=='MESH'
        for p in obj.bound_box]


class Shader:
    """Build atmosphere, water and wispy cloud layers in Cycles from 3D coordinates."""
    def __init__(self,name):
        self.mat=bpy.data.materials.new(name)
        tree=self.mat.node_tree
        if not tree:
            self.mat.use_nodes=True
            tree=self.mat.node_tree
        self.nodes=tree.nodes
        self.nodes.clear()
        self.connect=tree.links.new
        self.pos=0
        self.geo=self.node('NewGeometry').outputs
        self.object=self.node('TexCoord').outputs['Object']

    def node(self,kind):
        item=self.nodes.new('ShaderNode'+kind)
        item.location=((self.pos//6)*260,-(self.pos%6)*390)
        self.pos+=1
        return item

    def wire(self,value,slot):
        if hasattr(value,'is_output'):
            self.connect(value,slot)
        else:
            slot.default_value=value

    def math(self,op,a,b=0):
        f=self.node('Math')
        f.operation=op
        self.wire(a,f.inputs[0])
        self.wire(b,f.inputs[1])
        return f.outputs[0]

    def vec(self,op,a,b):
        v=self.node('VectorMath')
        v.operation=op
        self.wire(a,v.inputs[0])
        self.wire(b,v.inputs[3 if op=='SCALE' else 1])
        return v.outputs['Value' if op=='DOT_PRODUCT' else 'Vector']

    def noise(self,coord,size,n,rough=.58,bend=0):
        tex=self.node('TexNoise')
        self.wire(coord,tex.inputs['Vector'])
        for key,value in (('Scale',size),('Detail',n),('Roughness',rough),('Distortion',bend)):
            tex.inputs[key].default_value=value
        return tex.outputs['Fac']

    def ramp(self,fac,pairs):
        node=self.node('ValToRGB')
        ramp=node.color_ramp
        ramp.interpolation='EASE'
        for i,(pos,col) in enumerate(pairs):
            e=ramp.elements[i] if i<2 else ramp.elements.new(pos)
            e.position=pos
            e.color=(*col,1)
        self.wire(fac,node.inputs[0])
        return node.outputs['Color']

    def finish(self,color,halo=False):
        out=self.node('Emission')
        self.wire(color,out.inputs['Color'])
        shader=out.outputs[0]
        if halo:
            add=self.node('AddShader')
            self.connect(shader,add.inputs[0])
            self.connect(self.node('BsdfTransparent').outputs[0],add.inputs[1])
            shader=add.outputs[0]
        self.connect(shader,self.node('OutputMaterial').inputs['Surface'])
        return self.mat

    def surface(self,sun,moon=False,halo=False):
        op,vec=self.math,self.vec
        normal=self.geo['Normal']
        mu=op('ABSOLUTE',vec('DOT_PRODUCT',normal,self.geo['Incoming']))
        incidence=vec('DOT_PRODUCT',normal,sun)
        day=op('POWER',op('MAXIMUM',op('ADD',incidence,.043),0),.63)
        haze=op('MINIMUM',1,op('MAXIMUM',op('ADD',op('MULTIPLY',incidence,1.57),.37),.035))
        if halo:
            # Atmospheric limb outside a unit radius at 1.022 radii.
            edge=op('MINIMUM',op('MULTIPLY',mu,4.83),1)
            edge=op('POWER',edge,4.1)
            falloff=op('MINIMUM',1,op('POWER',op('DIVIDE',.206,op('MAXIMUM',.001,mu)),4))
            fac=op('MULTIPLY',op('MULTIPLY',edge,falloff),haze)
            color=vec('SCALE',(.032,.59,1.84),op('MULTIPLY',fac,op('SUBTRACT',1,self.geo['Backfacing'])))
            return self.finish(color,True)
        if moon:
            rock=self.noise(self.object,7.8,7,.68,.34)
            color=self.ramp(rock,[(.29,(.034,.044,.063)),(.46,(.165,.151,.133)),(.71,(.39,.369,.355))])
            return self.finish(vec('ADD',vec('SCALE',color,day),(.0019,.004,.011)))
        co=self.object
        continents=self.noise(co,3.28,11,.604,.419)
        sea=self.ramp(continents,[
                (.167,(.006,.022,.059)),(.371,(.018,.082,.197)),
                (.472,(.026,.153,.272)),(.489,(.061,.241,.287)),
                (.494,(.147,.189,.152)),(.512,(.057,.127,.106)),
                (.54,(.045,.092,.082)),(.596,(.145,.159,.122)),
                (.691,(.307,.299,.246)),(.78,(.556,.611,.633))])
        clouds=self.noise(vec('MULTIPLY',co,(1.1,1,2.21)),5.64,12,.655,.689)
        cloud=self.ramp(clouds,[(.364,(0,0,0)),(.471,(.004,.007,.01)),(.533,(.12,.152,.166)),
                                (.588,(.431,.514,.553)),(.704,(.772,.829,.916))])
        base=vec('ADD',sea,cloud)
        blue=vec('SCALE',(.019,.104,.298),op('POWER',op('SUBTRACT',1,mu),1.68))
        color=vec('SCALE',vec('ADD',base,blue),op('MULTIPLY',day,.86))
        rim=op('MULTIPLY',haze,op('POWER',op('SUBTRACT',1,mu),6.2))
        edge=vec('SCALE',(.19,.793,1.641),rim)
        night=vec('ADD',(.0026,.0055,.014),vec('SCALE',cloud,.014))
        return self.finish(vec('ADD',vec('ADD',color,night),edge))


def sphere(label,location,radius,shader):
    mesh=bpy.data.meshes.new(label)
    bm=bmesh.new()
    bmesh.ops.create_uvsphere(bm,u_segments=176,v_segments=96,radius=1)
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:p.use_smooth=True
    mesh.materials.append(shader)
    obj=bpy.data.objects.new(label,mesh)
    stage.objects.link(obj)
    obj.location=location
    obj.scale=(radius,)*3
    obj.rotation_euler=(.437,-.721,.235)
    obj.visible_shadow=False
    obj.visible_diffuse=False
    obj.visible_glossy=False
    return obj


def frame(label,direction,distance,roll,space,ratio):
    lens=bpy.data.cameras.new(label)
    obj=bpy.data.objects.new(label,lens)
    stage.objects.link(obj)
    q=V(direction).to_track_quat('Z','Y') @ Quaternion((0,0,1),roll)
    obj.rotation_euler=q.to_euler()
    obj.location=q@V((0,0,distance))
    points2d=[q.inverted()@(v-obj.location) for v in points]
    uv=[-v/v.z for v in points2d]
    (l,r),(b,t)=[(min(p[i] for p in uv),max(p[i] for p in uv)) for i in (0,1)]
    width=max(r-l,(t-b)*ratio)*space
    lens.lens=lens.sensor_width/width
    lens.shift_x=(l+r)/(2*width)
    lens.shift_y=(b+t)/(2*width)
    return obj


def facade(label,eye,target,focal):
    lens=bpy.data.cameras.new(label)
    obj=bpy.data.objects.new(label,lens)
    stage.objects.link(obj)
    obj.location=V(eye)-V((60,0,0))
    obj.rotation_euler=(V(eye)-V(target)).to_track_quat('Z','Y').to_euler()
    lens.type='PERSP'
    lens.lens=focal
    lens.clip_start=.043
    return obj


def planet(cam,u,v,size,sun,depth=710,small=False):
    # Specify positions in camera coordinates. Angular radius is independent of depth.
    w=cam.data.sensor_width/cam.data.lens
    dx=(u-.5+cam.data.shift_x)*w
    dy=((v-.5)*.5+cam.data.shift_y)*w
    centre=cam.location+cam.rotation_euler.to_quaternion()@V((dx*depth,dy*depth,-depth))
    t=w*size
    radius=t/sqrt(1+t*t)*depth
    shade=Shader('Basalt' if small else 'Water and cloud')
    sphere('Satellite' if small else 'Ocean',centre,radius,shade.surface(sun,moon=small))
    if not small:
        sphere('Atmosphere',centre,1.022*radius,Shader('Atmosphere').surface(sun,halo=True))


def take(label):
    for obj in list(stage.objects):
        obj.hide_render=True
    if label=='passage':
        cam=frame('Passage',(-1.622,-1,.35),114,-.079,1.164,2)
        key=(.85,.768,-.31)
        worlds=((.037,1.233,.396),(.843,.212,.038))
    elif label=='return':
        cam=frame('Departure',(1.751,-1,.483),125,-.033,1.12,2)
        key=(-.45,.779,-.46)
        worlds=((.878,-.426,.533),(.719,.82,.025))
    elif label=='horizon':
        cam=facade('Panorama',(62.884,-1.607,3.084),(59.718,4.837,3.004),19.04)
        key=(-.68,-.296,.27)
        worlds=((.777,.773,.164),(.563,.586,.019))
    elif label=='watch':
        cam=facade('Watch',(75.83,-.133,10.023),(69.868,.053,9.864),18.67)
        key=(.97,.501,-.042)
        worlds=((.271,.747,.245),(.549,.614,.026))
    elif label=='window':
        cam=facade('Nadir',(81.67,-.512,-8.431),(82.319,.039,-12.15),15.89)
        key=(-.655,-.41,.47)
        worlds=((.618,.743,.18),(.396,.397,.026))
    else:
        raise ValueError(label)
    sun=cam.rotation_euler.to_quaternion()@V(key).normalized()
    cam.data.clip_end=2900
    for i,values in enumerate(worlds):
        planet(cam,*values,sun,small=bool(i))
    outer=label in ('passage','return')
    original={'Solar key':.24,'Forward fill':.17,'Starboard strip':.38,
              'Rim':.817,'Drive fill':.55,'Reflected blue':.95}
    for light in bpy.data.lights:
        if light.name in original:
            light.energy=brightness[light.name]*(original[light.name] if outer else .58)
    source=bpy.data.lights.new('Sun','SUN')
    source.angle=.046
    source.energy=3.97 if outer else 2.041
    source.color=(1,.905,.783)
    obj=bpy.data.objects.new('Sun',source)
    stage.objects.link(obj)
    obj.rotation_euler=sun.to_track_quat('Z','Y').to_euler()
    scene.camera=cam
    scene.world.node_tree.nodes.get('Background').inputs[1].default_value=.14 if outer else .21
    scene.render.resolution_x=w=1200 if draft else 3840 if outer else 2560
    scene.render.resolution_y=w//2
    scene.render.filepath=str(HERE/('drafts' if draft else '')/(label.title()+'.png'))
    scene.frame_set(1)
    bpy.ops.render.render(write_still=True)


brightness={light.name:light.energy for light in bpy.data.lights}
for item in args[1:] or ['passage','return','watch','horizon','window']:
    take(item)
