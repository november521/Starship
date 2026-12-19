"""Blender 5.x, run blender -b --factory-startup -P Gungnir/build.py -- [preview|model|render|all]."""
from collections import defaultdict
from pathlib import Path
import sys
import bpy
from math import tau
from mathutils import Vector as V, Matrix

OUT = Path(__file__).resolve().parent
sys.path.insert(0, str(OUT))
from hull import PALETTE, solids, zones, decals, carved
from sections import polyhedra
from layout import LEVELS
from forms import SPIN
import atlas

atlas.arrange(decals)

args = sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else ['all']
mode = args[0]
if mode not in ('all','model','render','preview','deck','plate'):
    raise ValueError(mode)
draft = mode in ('preview','deck')
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.name='Gungnir'
scene.unit_settings.system = 'METRIC'
scene['reference']='Gungnir class | BV1Gs4y1B7ZS | SuperNova | original ship by 霍伯'
scene['scale']='Custom reconstruction in game metres. D1 bridge, D2 habitat, D3 engineering, D4 observatory.'
scene['axis']='Bow toward -X. Origin at station 60.'
bpy.context.preferences.filepaths.save_version = 0
scene.render.fps=24
scene.frame_start,scene.frame_end=1,481


def folder(label, parent):
    node = bpy.data.collections.new(label)
    parent.children.link(node)
    return node


ship = folder('GUNGNIR   /   120 m', scene.collection)
studio = folder('STUDIO   /   views and lighting', scene.collection)
materials = {}
for key, (name, hexcode, metal, rough, emission, alpha) in PALETTE.items():
    rgb = tuple((c/255)**2.2 for c in bytes.fromhex(hexcode))
    mat = bpy.data.materials.new(name)
    if mat.node_tree is None: mat.use_nodes=True
    mat.diffuse_color = (*rgb,alpha)
    node = mat.node_tree.nodes.get('Principled BSDF')
    node.inputs['Base Color'].default_value = (*rgb,1)
    node.inputs['Roughness'].default_value = rough
    node.inputs['Metallic'].default_value = metal
    node.inputs['Alpha'].default_value = alpha
    if emission:
        node.inputs['Emission Color'].default_value = (*rgb,1)
        node.inputs['Emission Strength'].default_value = emission
    materials[key] = mat


# The same packed surface graphics are present in the editable project and the GLB.
atlas.write(OUT/'Panels.png')
art=bpy.data.images.load(str(OUT/'Panels.png'))
art.name='Gungnir | Instruments and paint'
art.pack()
for key,label in (('paint','Hull stencil'),('pixel','Display phosphor')):
    mat=bpy.data.materials.new(label)
    if mat.node_tree is None: mat.use_nodes=True
    mat.diffuse_color=(.12,.21,.28,1)
    node=mat.node_tree.nodes.get('Principled BSDF')
    graph=mat.node_tree
    tile=graph.nodes.new('ShaderNodeTexImage')
    tile.image=art
    tile.interpolation='Closest'
    tile.location=(-470,405)
    graph.links.new(tile.outputs['Color'],node.inputs['Base Color'])
    graph.links.new(tile.outputs['Alpha'],node.inputs['Alpha'])
    node.inputs['Roughness'].default_value=.38
    if key=='pixel':
        graph.links.new(tile.outputs['Color'],node.inputs['Emission Color'])
        node.inputs['Emission Strength'].default_value=1.34
    materials[key]=mat


def mesh_object(name,key,pieces,dest,bevel=False):
    verts,faces,uv=[],[],[]
    for polygons,tile in pieces:
        indices={}
        for polygon in polygons:
            ring=[]
            for co in polygon:
                if co not in indices:
                    indices[co]=len(verts)
                    verts.append((co[0]-60,co[1],co[2]))
                ring.append(indices[co])
            faces.append(tuple(ring))
            if tile:
                u0,v0,u1,v1=atlas.rect(tile,flip=True)
                uv.extend((u0,v0,u1,v0,u1,v1,u0,v1))
    mesh=bpy.data.meshes.new(name)
    mesh.from_pydata(verts,[],faces)
    mesh.materials.append(materials[key])
    if uv:
        layer=mesh.uv_layers.new(name='Panel UV')
        layer.data.foreach_set('uv',uv)
    if mesh.validate():
        raise ValueError(f'Invalid mesh: {name}')
    mesh.update()
    obj=bpy.data.objects.new(name,mesh)
    dest.objects.link(obj)
    if bevel:
        edge=obj.modifiers.new('Edge glints | studio only','BEVEL')
        edge.width,edge.segments=bevel,1
        edge.use_clamp_overlap=False
        edge.harden_normals=True
        edge.limit_method='ANGLE'
    return obj


def rotate(obj,label):
    if label not in SPIN:
        return obj
    station,turns=SPIN[label]
    obj.location=(station-60,0,0)
    obj.data.transform(Matrix.Translation(-obj.location))
    for frame,angle in ((1,0),(481,tau*turns)):
        obj.rotation_euler.z=angle
        obj.keyframe_insert(data_path='rotation_euler',index=2,frame=frame)
    # Explicitly set interpolation on the F-curves. In background Blender 5.x
    # keyframe_insert can use BEZIER despite keyframe_new_interpolation_type.
    action = obj.animation_data.action
    for layer in action.layers:
        for strip in layer.strips:
            for bag in strip.channelbags:
                for curve in bag.fcurves:
                    for key in curve.keyframe_points:
                        key.interpolation='LINEAR'
                    curve.update()
    return obj


groups=defaultdict(list)
batches=defaultdict(list)
for label,key,faces,extent in polyhedra(solids,carved):
    size=min(high-low for low,high in zip(*extent))
    chamfer=0 if key in 'GLACJEZ' or size<.034 else .008 if size<.12 else .019
    groups[label,key,chamfer].append((faces,None))
    batches[zones[label],key,label if label in SPIN else ''].append((faces,None))
for label,tile,quad,lit in decals:
    key='pixel' if lit else 'paint'
    groups[label,key,0].append(([quad],tile))
    batches[zones[label],key,label if label in SPIN else ''].append(([quad],tile))

zone_names=['00   Hull','01   Bridge','02   Habitat','03   Engineering','04   Observatory']
layers=[folder(n,ship) for n in zone_names]
assemblies={}
for (label,key,chamfer),pieces in groups.items():
    if label not in assemblies:
        assemblies[label]=folder(label,layers[zones[label]])
    rotate(mesh_object(label.split('   /')[0]+'   '+materials[key].name,key,pieces,
                       assemblies[label],chamfer),label)
scene.frame_set(1)
print('Gungnir:',len(solids),'solids,',len(decals),'markings,',len(ship.all_objects),'editor parts')
coords = [V((x-60,y,z)) for _,_,rings in solids for ring in rings for x,y,z in ring]
scene.render.engine='CYCLES'
scene.cycles.device='CPU'
scene.cycles.samples=5 if draft else 40
scene.cycles.use_denoising=True
scene.cycles.max_bounces=4
scene.cycles.transparent_max_bounces=10
scene.cycles.sample_clamp_indirect=2
scene.view_settings.view_transform='Khronos PBR Neutral'
scene.render.resolution_percentage=100
scene.render.resolution_x,scene.render.resolution_y=2400,1200
world=bpy.data.worlds.new('Cold orbit')
scene.world=world
if world.node_tree is None: world.use_nodes=True
nodes=world.node_tree.nodes
link=world.node_tree.links.new
env=nodes.get('Background')
env.inputs[0].default_value=(.64,.76,1,1)
env.inputs[1].default_value=.45
bg=nodes.new('ShaderNodeBackground')
sky=nodes.new('ShaderNodeTexVoronoi')
sky.inputs['Scale'].default_value=72.
color=nodes.new('ShaderNodeValToRGB')
color.color_ramp.elements[0].position=.002
color.color_ramp.elements[0].color=(1.85,2.19,2.92,1)
color.color_ramp.elements[1].position=.041
color.color_ramp.elements[1].color=(.004,.009,.022,1)
tex=nodes.new('ShaderNodeTexCoord')
link(tex.outputs['Window'],sky.inputs[0])
link(sky.outputs[0],color.inputs[0])
link(color.outputs[0],bg.inputs[0])
mix=nodes.new('ShaderNodeMixShader')
link(nodes.new('ShaderNodeLightPath').outputs[0],mix.inputs[0])
link(env.outputs[0],mix.inputs[1])
link(bg.outputs[0],mix.inputs[2])
link(mix.outputs[0],nodes.get('World Output').inputs[0])


def softbox(name,p,look,size,width,power,color):
    lamp=bpy.data.lights.new(name,'AREA')
    lamp.shape='RECTANGLE'
    lamp.size,lamp.size_y=size,width
    lamp.energy,lamp.color=power,color
    obj=bpy.data.objects.new(name,lamp)
    studio.objects.link(obj)
    obj.location=V(p)
    obj.rotation_euler=(V(look)-obj.location).to_track_quat('-Z','Y').to_euler()


softbox('Solar key',(-43,-30,72),(-18,0,0),81,17,48600,(1,.968,.905))
softbox('Forward fill',(-79,-39,7),(-27,0,2),38,21,12300,(.68,.83,1))
softbox('Starboard strip',(37,-60,11),(32,0,0),46,26,23300,(.71,.84,1))
softbox('Rim',(21,36,34),(12,0,0),85,12,54300,(.63,.81,1))
softbox('Drive fill',(94,18,15),(44,0,0),22,22,14500,(.83,.89,1))
softbox('Reflected blue',(18,-25,-36),(22,0,0),60,16,9100,(.38,.65,1))
softbox('Warm aperture',(-61,0,3.38),(-60,0,3.4),1.3,1.1,6,(1,.38,.07))
softbox('Bridge wash',(13.79,0,11.13),(12,0,8.55),5.1,4.23,172,(.86,.93,1))
for d,positions,power,color in (
        (2,(51.7,60.4,69.3,76.3,82.4,89.8),224,(1,.911,.785)),
        (3,(50.6,57.1,64.3,70.9,76,81.4,86.7,92.4),289,(.69,.85,1)),
        (4,(76.9,81.8,85.1),142,(.64,.84,1))):
    deck=LEVELS[d]
    for x in positions:
        softbox(deck.name+' wash',(x-60,0,deck.ceiling-.32),(x-60,0,deck.floor),
                5.31,5.41,power,color)
softbox('Holograph bounce',(-8.4,0,3.73),(-8.4,0,1.6),1.6,1.6,23,(.05,.65,1))
for s in (-1,1):
    softbox('Plasma bounce',(29,s*1.34,-1.33),(29,s*4,-1.56),2.6,2.2,41,(.03,.57,1))
    softbox('Drive glow',(59.87,s*6.15,0),(57.1,s*6.15,0),4.3,3.8,131,(.15,.66,1))


def camera(name,direction,ratio,margin=1.105,distance=0):
    data=bpy.data.cameras.new(name)
    obj=bpy.data.objects.new(name,data)
    studio.objects.link(obj)
    data.clip_end=700
    q=V(direction).to_track_quat('Z','Y')
    obj.rotation_euler=q.to_euler()
    obj.location=q@V((0,0,distance or 175))
    uv=[q.inverted()@(p-obj.location) for p in coords]
    if distance:
        uv=[-v/v.z for v in uv]
    (x,X),(y,Y)=[(min(p[i] for p in uv),max(p[i] for p in uv)) for i in (0,1)]
    width=max(X-x,(Y-y)*ratio)*margin
    if distance:
        data.lens=data.sensor_width/width
    else:
        data.type='ORTHO'
        data.ortho_scale=width
    data.shift_x=(x+X)/(2*width)
    data.shift_y=(y+Y)/(2*width)
    return obj


hero=camera('01   Spearhead',(-1.27,-1,.445),2,1.115,143)
aft=camera('02   Drive yards',(1.47,-1,.565),2,1.12,143)
side=camera('03   Starboard',(0,-1,0),3.35)
top=camera('04   Dorsal',(0,0,1),3.35)
belly=camera('05   Ventral',(-1,-1,-.54),2,1.1,150)

def view(name,eye,target,lens):
    data=bpy.data.cameras.new(name)
    obj=bpy.data.objects.new(name,data)
    studio.objects.link(obj)
    obj.location=V(eye)-V((60,0,0))
    obj.rotation_euler=(V(eye)-V(target)).to_track_quat('Z','Y').to_euler()
    data.type='PERSP'
    data.lens=lens
    data.clip_start=.04
    data.clip_end=500
    return obj


views={
    'hero':hero,'aft':aft,'side':side,'top':top,'belly':belly,
    'bridge':view('06   Bridge',(76.56,-.21,10.14),(70,.12,9.59),16.4),
    'helm':view('07   Helm',(73.07,-.52,10.19),(69,.14,9.66),17.3),
    'chart':view('08   Astrometry',(55.06,-.8,3.26),(50.39,.22,2.94),15.8),
    'lounge':view('09   Panorama',(64.4,-1.01,3.16),(59.92,2.27,2.68),17.1),
    'crew':view('10   Quarters',(65.6,1.02,3.17),(70.99,-1.46,2.82),16.6),
    'studio':view('11   Studio',(79.97,-.77,3.28),(88.25,.71,2.54),19),
    'hangar':view('12   Tender bay',(46.947,-2.813,-.828),(53.52,.063,-2.109),14.9),
    'tender':view('22   Tender stern',(60.915,-1.295,-1.561),(55.351,.09,-1.875),14.32),
    'diagnostics':view('23   Diagnostics',(80.47,-2.088,-1.707),(81.57,3.88,-1.729),18.6),
    'freight':view('13   Freight',(72.43,.62,-1.63),(65,-.65,-2.04),19.6),
    'reactor':view('14   Power plant',(84.33,-.88,-1.68),(89.64,.46,-1.52),15.7),
    'lookout':view('15   Observation well',(76.47,-.31,-8.54),(82,.36,-9.91),16.9),
    'lift':view('16   Transfer pad',(74.03,1.32,3.21),(76.6,-3.32,2.48),18.4),
    'nose':view('17   Lance',(-10.54,-8.17,5.29),(4,0,1.408),23.52),
    'drives':view('18   Drives',(138,-9,5.52),(117,-.11,.22),29),
    'tower':view('19   Conning tower',(51.2,-16.1,15.47),(73.76,-.35,8.7),28),
    'gallery':view('20   Gallery',(59.76,-28.04,6.77),(77,-8.33,.82),29),
    'dome':view('21   Ventral array',(67,-16,-23.3),(82.3,0,-8.74),32),
}
deck_views={}
for level in (1,2,3,4):
    d=LEVELS[level]
    cam=view('D'+str(level)+'   Plan',((d.front+d.back)/2,0,d.ceiling+32),
             ((d.front+d.back)/2,0,d.floor),40)
    cam.data.type='ORTHO'
    cam.rotation_euler=(0,0,0)
    cam.data.ortho_scale=(d.back-d.front)+2
    cam.data.clip_start=33.287 if level==3 else 32.76
    deck_views[level]=cam
scene.camera=hero
bpy.context.view_layer.update()
for obj in studio.objects:
    obj.hide_set(True)
for screen in bpy.data.screens:
    for area in screen.areas:
        if area.type=='VIEW_3D':
            v=area.spaces.active
            v.overlay.show_overlays=False
            v.shading.color_type='MATERIAL'
            v.shading.show_cavity=True
            v.shading.cavity_type='BOTH'
            v.region_3d.view_rotation=hero.rotation_euler.to_quaternion()
            v.region_3d.view_distance=63
            v.region_3d.view_location=(0,0,1)
            v.region_3d.view_perspective='ORTHO'



def export():
    # Keep decks independently addressable in exchange files.
    target=folder('Exchange',scene.collection)
    bpy.ops.object.select_all(action='DESELECT')
    for (zone,key,motion),pieces in batches.items():
        name=zone_names[zone]+' | '+materials[key].name
        if motion: name+=' | '+motion.split('   /   ')[1]
        rotate(mesh_object(name,key,pieces,target),motion).select_set(True)
    scene.frame_set(1)
    bpy.ops.export_scene.gltf(filepath=str(OUT/'Gungnir.glb'),export_format='GLB',use_selection=True,
        export_apply=True,export_animations=True,export_animation_mode='SCENE',export_frame_range=True,
        export_anim_scene_split_object=False,export_anim_slide_to_zero=True,
        export_frame_step=4,export_yup=True,export_texcoords=True)


def render(cam,file,w,h):
    scene.camera=cam
    scene.render.resolution_x=w
    scene.render.resolution_y=h
    scene.render.filepath=str(OUT/(file+'.png'))
    bpy.ops.render.render(write_still=True)


if mode in ('preview','all','render'):
    files={'hero':'Gungnir','side':'Profile','aft':'Aft','belly':'Ventral','top':'Plan'}
    selection=args[1:] or (['hero','side','aft','bridge'] if draft else list(views))
    for label in selection:
        w=1200 if draft else 3400 if label in files else 2560
        h=round(w/(3.35 if label in ('top','side') else 2))
        file='drafts/'+label if draft else files.get(label,label.title())
        render(views[label],file,w,h)
if mode in ('deck','plate','all'):
    # Ceiling-off plan views use real mesh cross sections and orthographic cameras.
    for layer in layers:
        layer.hide_render=True
    for level in (1,2,3,4):
        d=LEVELS[level]
        layers[level].hide_render=False
        cam=deck_views[level]
        w=1460 if draft else 3600 if level in (2,3) else 1920
        h=round(w*(17.93 if level==2 else d.half*2+1.96)/cam.data.ortho_scale)
        render(cam,('drafts/' if draft else '')+'Deck'+str(level),w,h)
        layers[level].hide_render=True
    for layer in layers:
        layer.hide_render=False

if mode in ('all','model'):
    scene.camera=hero
    scene.render.resolution_x,scene.render.resolution_y=3400,1700
    scene.render.filepath='//Gungnir.png'
    # Keep the main assembly editable. Each secondary view layer is a ready-made
    # isolation of one deck. By default only the complete assembly renders.
    bpy.context.view_layer.name='Gungnir   /   Complete'
    for level in LEVELS:
        drawing=scene.view_layers.new(layers[level].name)
        for i,lay in enumerate(layers):
            drawing.layer_collection.children[ship.name].children[lay.name].exclude=i!=level
        drawing.use=False
    scene.frame_set(1)
    bpy.ops.wm.save_as_mainfile(filepath=str(OUT/'Gungnir.blend'))
    export()
