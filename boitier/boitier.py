# Boîtier "soleil levant", en mm. Chaque pièce est modélisée dans son sens d'impression, face plate en bas.
# blender -b --factory-startup -P boitier.py
import bpy, bmesh, math, os
from mathutils import Matrix, Vector
ICI = os.path.dirname(os.path.abspath(__file__))
R, PROF, MUR, JEU = 75, 45, 2.4, 0.25          # coque
L, P, H, COIN = 164, 66, 28, 8                 # socle
EP_COUV, POCHE = 5, 2.5
CREUX, PAS_CAN = 1.0, 5.2                       # cannelures : profondeur et largeur
CARTE_L, CARTE_P, CARTE_Z = 18, 22.5, 6.7        # ESP32-C3 Super Mini, dessous de la carte à CARTE_Z
Y_FOND = P/2 - 4                                # face intérieure de la paroi arrière

bpy.ops.wm.read_factory_settings(use_empty=True)

def prisme(pts, z0, z1):
    bm = bmesh.new()
    f = bm.faces.new([bm.verts.new((x, y, z0)) for x, y in pts])
    r = bmesh.ops.extrude_face_region(bm, geom=[f])
    bmesh.ops.translate(bm, verts=[v for v in r['geom'] if isinstance(v, bmesh.types.BMVert)], vec=(0, 0, z1 - z0))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new('p'); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new('p', me); bpy.context.collection.objects.link(o)
    return o

def rect(l, p, r=0, cx=0, cy=0):
    if not r: return [(cx+a*l/2, cy+b*p/2) for a, b in ((-1,-1),(1,-1),(1,1),(-1,1))]
    return [(cx+sx*(l/2-r)+r*math.cos(math.radians(a0+a)), cy+sy*(p/2-r)+r*math.sin(math.radians(a0+a)))
            for sx, sy, a0 in ((1,1,0),(-1,1,90),(-1,-1,180),(1,-1,270)) for a in range(0, 91, 6)]

def demi(r, bas):  # demi-disque de rayon r coupé à y = bas
    a = math.asin(bas / r)
    return [(r*math.cos(a+(math.pi-2*a)*i/160), r*math.sin(a+(math.pi-2*a)*i/160)) for i in range(161)]

def canneler(pts, ferme, centre=None):  # ondule un contour vers l'extérieur, un creux à chaque extrémité si ouvert
    P0 = [Vector(p) for p in pts] + ([Vector(pts[0])] if ferme else [])
    s = [0]
    for a, b in zip(P0, P0[1:]): s.append(s[-1] + (b-a).length)
    n = round(s[-1] / .35); pas = s[-1] / round(s[-1] / PAS_CAN); q = []; j = 0
    for i in range(n if ferme else n+1):
        d = s[-1]*i/n
        while j < len(s)-2 and s[j+1] < d: j += 1
        q.append((d, P0[j].lerp(P0[j+1], (d-s[j]) / (s[j+1]-s[j]))))
    d0 = min(q, key=lambda e: (e[1]-Vector(centre)).length)[0] + pas/2 if centre else 0
    out = []
    for i, (d, p) in enumerate(q):
        t = q[(i+1) % n][1] - q[i-1][1] if ferme else q[min(i+1, n)][1] - q[max(i-1, 0)][1]
        t.normalize()
        out.append(tuple(p + Vector((t.y, -t.x)) * CREUX * (1-math.cos(2*math.pi*(d-d0)/pas)) / 2))
    return out

def moins(o, *outils):
    for t in outils:
        m = o.modifiers.new('b', 'BOOLEAN'); m.operation = 'DIFFERENCE'; m.solver = 'MANIFOLD'; m.object = t
        bpy.context.view_layer.objects.active = o
        bpy.ops.object.modifier_apply(modifier='b')
        bpy.data.objects.remove(t)
    return o

def plus(o, *outils):
    for t in outils:
        m = o.modifiers.new('b', 'BOOLEAN'); m.operation = 'UNION'; m.solver = 'MANIFOLD'; m.object = t
        bpy.context.view_layer.objects.active = o
        bpy.ops.object.modifier_apply(modifier='b')
        bpy.data.objects.remove(t)
    return o

# Coque : dos sur le plateau, ouverte vers le haut (l'avant), avec une feuillure pour le diffuseur
coque = moins(prisme([(R, 0)] + canneler(demi(R, POCHE+.3), False) + [(-R, 0)], 0, PROF),   # lisse là où elle entre dans le couvercle
    prisme(demi(R-MUR, MUR), 2, PROF+1),
    prisme(demi(R-1.2, 1.2), PROF-1.8, PROF+1),
    prisme(rect(12, 6, 0, 55, 0), 6, 14))          # passage des fils dans le plancher
# Diffuseur : 0,6 mm là où passe la lumière, bord de 1,6 mm pour la tenue et le collage
diffuseur = moins(prisme(demi(R-1.2-JEU, 1.2+JEU), 0, 1.6), prisme(demi(R-4.2, 4.2), .6, 2))
# Socle : bac ouvert vers le haut, rebord pour poser le couvercle, prise USB de la carte et encoche à l'arrière (y+)
socle = moins(prisme(canneler(rect(L, P, COIN), True, (0, -P/2)), 0, H),
    prisme(rect(22, 4, 0, 0, P/2+2), -1, H+1),      # bande plate autour de la prise
    prisme(rect(L-8, P-8, COIN-4), 2.4, H+1),
    prisme(rect(L-4, P-4, COIN-2), H-EP_COUV, H+1),
    prisme(rect(14, 12, 0, 0, P/2), 5, 14),        # la fiche du câble entre ici, jusqu'à la prise de la carte
    prisme(rect(16, 12, 0, 0, P/2), H-3, H+1))     # encoche pour soulever le couvercle
# Support : la paroi retient la carte quand on débranche, la butée quand on branche. Côté 5V/G/4 libre pour les fils.
Y_BUTEE = Y_FOND - CARTE_P - .5
socle = plus(socle,
    prisme(rect(8, CARTE_P-4, 0, 0, Y_FOND-CARTE_P/2-1), 1, CARTE_Z),
    prisme(rect(CARTE_L+5, 2.4, 0, 0, Y_BUTEE-1.2), 1, CARTE_Z+3),
    prisme(rect(2, CARTE_P-2, 0, -CARTE_L/2-1.3, Y_BUTEE+CARTE_P/2-2), 1, CARTE_Z+3),
    prisme(rect(2, 5, 0, CARTE_L/2+1.3, Y_BUTEE+1), 1, CARTE_Z+3))
YP = -2                                             # la coque est un peu vers l'avant
couvercle = moins(prisme(rect(L-4-2*JEU, P-4-2*JEU, COIN-2-JEU), 0, EP_COUV),
    prisme(rect(2*R+2*JEU, PROF+2*JEU, 0, 0, YP), EP_COUV-POCHE, EP_COUV+1),
    prisme(rect(14, 10, 0, 55, YP+PROF/2-10), -1, EP_COUV+1))

# Cache en TPU : bouche le jour autour de la fiche USB-C. Il s'enfile sur la fiche, puis entre dans le trou de 14 x 9.
# La norme USB-C limite le plastique de la fiche à 12,35 x 6,5 mm : le manchon le laisse passer, les lèvres fendues s'y serrent.
cache = moins(plus(prisme(rect(20, 14, 4), 0, 1.4), prisme(rect(14.2, 9.2, .6), 1, 4.4)),   # 0,1 mm de serrage par côté
    prisme(rect(12.6, 6.9, 2.8), .8, 5),
    prisme(rect(10, 5.2, 2.5), -1, 1),
    *[prisme(rect(.5, 6.9, 0, x, 0), -1, .8) for x in (-3.2, 0, 3.2)],
    prisme(rect(12.6, .5), -1, .8))

pieces = dict(coque=coque, diffuseur=diffuseur, socle=socle, couvercle=couvercle, cache=cache)
for nom, o in pieces.items():
    o.name = nom
    bm = bmesh.new(); bm.from_mesh(o.data)
    ouvertes = sum(not e.is_manifold for e in bm.edges); vol = bm.calc_volume(); bm.free()
    assert ouvertes == 0 and vol > 0, (nom, ouvertes, vol)
    assert max(o.dimensions) <= 175 and abs(min(v.co.z for v in o.data.vertices)) < 1e-4, nom
    bpy.ops.object.select_all(action='DESELECT'); o.select_set(True)
    bpy.ops.wm.stl_export(filepath=f'{ICI}/{nom}.stl', export_selected_objects=True)
    print('PIECE', nom, [round(d, 1) for d in o.dimensions], f'{vol/1000*1.24:.0f} g plein')

# Assemblage : contrôle des collisions puis rendu
debout = Matrix.Rotation(math.radians(90), 4, 'X')
zc = H - POCHE
coque.matrix_world = Matrix.Translation((0, YP+PROF/2, zc)) @ debout
diffuseur.matrix_world = Matrix.Translation((0, YP+PROF/2-(PROF-1.8), zc)) @ debout
couvercle.location.z = H - EP_COUV
cache.matrix_world = Matrix.Translation((0, P/2+1.4, 9.5)) @ debout
bpy.context.view_layer.update()
noms = list(pieces)
for i, a in enumerate(noms):
    for b in noms[i+1:]:
        t = pieces[a].copy(); t.data = pieces[a].data.copy(); bpy.context.collection.objects.link(t)
        m = t.modifiers.new('b', 'BOOLEAN'); m.operation = 'INTERSECT'; m.solver = 'MANIFOLD'; m.object = pieces[b]
        bpy.context.view_layer.update()
        me = t.evaluated_get(bpy.context.evaluated_depsgraph_get()).to_mesh()
        bm = bmesh.new(); bm.from_mesh(me); v = abs(bm.calc_volume()) if bm.faces else 0; bm.free()
        if (a, b) == ('socle', 'cache'): assert 0 < v < 25, v; continue  # serrage voulu du TPU
        assert v < 1, f'collision {a}/{b} : {v:.1f} mm3'
        bpy.data.objects.remove(t)
print('PAS DE COLLISION')

def mat(nom, c, emi=0):
    m = bpy.data.materials.new(nom); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value = (*c, 1); b.inputs['Roughness'].default_value = .6
    if emi: b.inputs['Emission Color'].default_value = (1, .5, .2, 1); b.inputs['Emission Strength'].default_value = emi
    return m
bleu = mat('b', (.16, .17, .075))
for o in pieces.values(): o.data.materials.clear()   # les booléens laissent un emplacement vide
for o in (coque, socle, couvercle): o.data.materials.append(bleu)
diffuseur.data.materials.append(mat('d', (1, .8, .6), 2.5))
sol = prisme(rect(3000, 3000), -1, 0); sol.data.materials.append(mat('s', (.25, .14, .08)))
sc = bpy.context.scene
w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (.35, .35, .4, 1)
soleil = bpy.data.objects.new('l', bpy.data.lights.new('l', 'AREA')); bpy.context.collection.objects.link(soleil)
soleil.data.energy = 1.6e6; soleil.data.size = 150; soleil.location = (-420, -160, 330)
soleil.rotation_euler = (-soleil.location).to_track_quat('-Z','Y').to_euler()
sc.render.engine = 'CYCLES'; sc.cycles.samples = 48; sc.cycles.use_denoising = True
sc.render.resolution_x, sc.render.resolution_y = 1280, 860
for nom, pos in (('avant', (190, -400, 170)), ('arriere', (-230, 380, 230))):
    cam = bpy.data.objects.new('c', bpy.data.cameras.new('c')); bpy.context.collection.objects.link(cam)
    cam.data.lens = 60; cam.data.clip_end = 5000; cam.location = pos
    cam.rotation_euler = (Vector((0, 0, 48)) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
    sc.camera = cam; sc.render.filepath = f'{ICI}/rendu_{nom}.png'; bpy.ops.render.render(write_still=True)
