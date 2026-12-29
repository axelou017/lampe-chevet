# Vues intérieures et calcul de la lumière, avec les composants des photos (cotes du ruban et du connecteur estimées).
# blender -b --factory-startup -P interieur.py
import os
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'boitier.py'), encoding='utf-8').read().split('for nom, pos in')[0])   # sans refaire les deux rendus extérieurs
SORTIE = f'{ICI}/simulation'; os.makedirs(SORTIE, exist_ok=True)
noir, blanc, vert, rouge = (mat(n, c) for n, c in (('noir', (.01,.01,.012)), ('blanc', (.85,.85,.85)), ('vert', (0,.25,.1)), ('rouge', (.7,.01,.01))))
metal = mat('metal', (.6,.6,.6)); metal.node_tree.nodes['Principled BSDF'].inputs['Metallic'].default_value = 1
gris = mat('gris', (.3,.33,.38)); cuivre = mat('cuivre', (.8,.35,.12))
def boite(l, p, z0, z1, x, y, m):
    o = prisme(rect(l, p, 0, x, y), z0, z1); o.data.materials.append(m); return o

# Carte vue de dessus, prise USB vers l'arrière (y+), donc 5V à droite (x+)
yc = Y_FOND - .1 - CARTE_P/2; zh = CARTE_Z + 1.2
carte = [boite(CARTE_L, CARTE_P, CARTE_Z, zh, 0, yc, noir), boite(9, 7.3, zh, zh+3.2, 0, Y_FOND+1.2-3.65, metal),
         boite(5, 5, zh, zh+.9, 0, yc-4, gris), boite(5, 2, zh, zh+1, 0, yc-CARTE_P/2+1.6, rouge)]
YPAD = [Y_FOND - .1 - 2.4 - 2.54*i for i in range(8)]
for s in (-1, 1):
    for y in YPAD: carte.append(boite(1.8, 1.7, zh, zh+.1, s*7.7, y, cuivre))
# contrôle : la carte ne touche ni le socle ni ses butées
for o in carte[:2]:
    t = o.copy(); t.data = o.data.copy(); bpy.context.collection.objects.link(t)
    m = t.modifiers.new('b', 'BOOLEAN'); m.operation = 'INTERSECT'; m.solver = 'MANIFOLD'; m.object = socle
    bpy.context.view_layer.update()
    bm = bmesh.new(); bm.from_mesh(t.evaluated_get(bpy.context.evaluated_depsgraph_get()).to_mesh())
    v = abs(bm.calc_volume()) if bm.faces else 0; bm.free(); bpy.data.objects.remove(t)
    assert v < .5, ('carte/socle', v)
print('CARTE OK')

ZS, YS, PAS = zc + MUR, 2, 16.7                 # plancher de la coque, axe du ruban, écart des LED (60/m)
XLED = [PAS*(i-1) for i in range(3)]
haut = [boite(58, 10, ZS, ZS+.4, 0, YS, noir), boite(20, 15, ZS+.1, ZS+5, 31, YS, gris)]
leds = [boite(5, 5, ZS+.4, ZS+2, x, YS, blanc) for x in XLED]
def fils(dz):
    objs = []
    for k, (pad, m) in enumerate(((0, blanc), (1, rouge), (3, vert))):   # 5V, G, 4
        d = (k-1)*1.9
        pts = [(7.7, YPAD[pad], zh+.6), (16, YPAD[pad], zh+4), (38, 12+d, 11), (55+d, 10.5, 17), (55+d, 10.5, ZS+6+dz), (47, YS+d, ZS+7+dz), (40, YS+d, ZS+2.6+dz)]
        cu = bpy.data.curves.new('f', 'CURVE'); cu.dimensions = '3D'; cu.bevel_depth = .8
        sp = cu.splines.new('NURBS'); sp.points.add(len(pts)-1); sp.order_u = 3; sp.use_endpoint_u = True
        for q, c in zip(sp.points, pts): q.co = (*c, 1)
        o = bpy.data.objects.new('f', cu); bpy.context.collection.objects.link(o); cu.materials.append(m)
        objs.append(o); print('FIL', k, round(sp.calc_length()), 'mm')
    return objs

def rendre(nom, pos, cible, focale, l, h, n):
    cam = bpy.data.objects.new('c', bpy.data.cameras.new('c')); bpy.context.collection.objects.link(cam)
    cam.data.lens = focale; cam.data.clip_end = 5000; cam.location = pos
    cam.rotation_euler = (Vector(cible) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
    sc.camera = cam; sc.render.resolution_x, sc.render.resolution_y = l, h; sc.cycles.samples = n
    sc.render.filepath = f'{SORTIE}/{nom}.png'; bpy.ops.render.render(write_still=True)
try:
    pr = bpy.context.preferences.addons['cycles'].preferences; pr.compute_device_type = 'OPTIX'; pr.get_devices()
    for d in pr.devices: d.use = True
    sc.cycles.device = 'GPU'
except Exception as e: print('CPU', e)
sc.view_settings.view_transform = 'Standard'
fond = w.node_tree.nodes['Background'].inputs
diffmat = diffuseur.data.materials[0].node_tree.nodes['Principled BSDF'].inputs
diffmat['Emission Strength'].default_value = 0; diffmat['Base Color'].default_value = (.85, .83, .8, 1)
# 1. Socle ouvert
f = fils(0)
for o in (couvercle, coque, diffuseur, *haut, *leds): o.hide_render = True
rendre('socle_ouvert', (45, -120, 245), (14, 1, 4), 58, 1200, 750, 64)
# 2. Éclaté
for o in f: bpy.data.objects.remove(o)
f = fils(75)
for o in (couvercle, coque, diffuseur, *haut, *leds): o.hide_render = False
couvercle.location.z += 32
for o in (coque, *haut, *leds): o.matrix_world = Matrix.Translation((0, 0, 75)) @ o.matrix_world
diffuseur.matrix_world = Matrix.Translation((0, -75, 75)) @ diffuseur.matrix_world
rendre('eclate', (230, -440, 270), (0, -12, 82), 55, 1100, 1100, 64)
# 3. Lumière : assemblé, une image par LED (blanc pur), à recombiner dans la simulation
for o in f: bpy.data.objects.remove(o)
f = fils(0); couvercle.location.z -= 32
for o in (coque, *haut, *leds): o.matrix_world = Matrix.Translation((0, 0, -75)) @ o.matrix_world
diffuseur.matrix_world = Matrix.Translation((0, 75, -75)) @ diffuseur.matrix_world
coque.data.materials.clear(); coque.data.materials.append(bleu); coque.data.materials.append(mat('papier', (.8,.8,.8)))
for poly in coque.data.polygons:   # intérieur garni de papier blanc
    x, y, z = poly.center
    if math.hypot(x, y) < R-1.5 and y > .5 and 1 < z < PROF-1.9: poly.material_index = 1
nt = diffuseur.data.materials[0].node_tree; nt.nodes.clear()
s = nt.nodes.new('ShaderNodeOutputMaterial'); mx = nt.nodes.new('ShaderNodeMixShader'); mx.inputs[0].default_value = .55
a = nt.nodes.new('ShaderNodeBsdfDiffuse'); b = nt.nodes.new('ShaderNodeBsdfTranslucent')
for n in (a, b): n.inputs['Color'].default_value = (.9, .89, .87, 1)
nt.links.new(a.outputs[0], mx.inputs[1]); nt.links.new(b.outputs[0], mx.inputs[2]); nt.links.new(mx.outputs[0], s.inputs[0])
mur = prisme(rect(3000, 10, 0, 0, 170), 0, 2000); mur.data.materials.append(mat('mur', (.55, .53, .5)))
sc.cycles.max_bounces = 24; sc.cycles.diffuse_bounces = 24; sc.cycles.transmission_bounces = 12
vue = ((120, -430, 120), (0, 0, 52), 50, 960, 720)
rendre('ambiance', *vue, 96)
soleil.hide_render = True; fond[1].default_value = 0
emis = []
for x in XLED:
    m = mat('e', (0,0,0), 1); m.node_tree.nodes['Principled BSDF'].inputs['Emission Color'].default_value = (1,1,1,1)
    e = boite(4, 4, ZS+2.05, ZS+2.1, x, YS, m); e.hide_render = True; emis.append((e, m))
for i, (e, m) in enumerate(emis):
    m.node_tree.nodes['Principled BSDF'].inputs['Emission Strength'].default_value = 400
    e.hide_render = False; rendre(f'led{i}', *vue, 384); e.hide_render = True
