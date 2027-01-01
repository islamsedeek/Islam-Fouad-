"""Renders the radio's room with Blender (pip install bpy).

python room.py car|tall OUT_DIR [size] [samples] [knobs|front] [PICTURES]

With "knobs" it renders only their strip again and puts it in the pictures already in OUT_DIR
(PICTURES.npz, else car.npz or tall.npz). With "front" it renders
what a phone shows, at a larger size, and writes wide.npz; the wall above comes from the smaller pictures.

One design pixel is 0.01 units, and the radio's front stands where the picture is exactly 1:1, so the app can lay its
dial, columns and keys on it. Each lamp is rendered alone; the app mixes the pictures to make the light move.
"""
import math, sys, os
import bpy, numpy as np

mode, out = sys.argv[1], sys.argv[2]
name_out = sys.argv[6] if len(sys.argv) > 6 else mode
size = float(sys.argv[3]) if len(sys.argv) > 3 else 1
samples = int(sys.argv[4]) if len(sys.argv) > 4 else 96
CAR = mode in ("car", "clock")
# All in design pixels, from the bottom middle of the picture. Scene.kt holds the same numbers.
W, H = (1800, 1320) if mode == "clock" else (1600, 860) if CAR else (640, 1420)
HALF, LOW, TOP = (516, 56, 533) if CAR else (300, 56, 924)
DIAL = (-482, 256, 482, 501) if CAR else (-264, 652, 264, 888)
SPEAKER = (-310, 162, 310, 242) if CAR else (-264, 256, 264, 366)
KNOBS, KNOB = ([(-406, 164), (406, 164)], 76) if CAR else ([(-189, 167), (189, 167)], 75)
LAMPS, LAMP = ([(-580, 158), (580, 158)], 385) if CAR else ([(-190, 962), (190, 962)], 228)
EYE, FAR, WALL = (700, 2400, 290) if CAR else (1120, 2400, 290)

P = .01
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def material(name, color, rough=.5, metal=0., **more):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    for k, v in more.items():
        b.inputs[k.replace("_", " ")].default_value = v
    return m


def textured(m, a, b, scale, stretch=(1, 1, 1), low=.35, high=.65, bump=0., detail=8, metal=None, rough=None):
    """Mixes two colours by noise, with the same noise as relief."""
    t = m.node_tree; n = t.nodes; l = t.links; p = n["Principled BSDF"]
    co = n.new("ShaderNodeTexCoord"); mp = n.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = stretch
    no = n.new("ShaderNodeTexNoise"); no.inputs["Scale"].default_value = scale; no.inputs["Detail"].default_value = detail
    ra = n.new("ShaderNodeValToRGB")
    ra.color_ramp.elements[0].position = low; ra.color_ramp.elements[0].color = (*a, 1)
    ra.color_ramp.elements[1].position = high; ra.color_ramp.elements[1].color = (*b, 1)
    l.new(co.outputs["Object"], mp.inputs[0]); l.new(mp.outputs[0], no.inputs["Vector"]); l.new(no.outputs[0], ra.inputs[0])
    l.new(ra.outputs[0], p.inputs["Base Color"])
    for pair, name in ((metal, "Metallic"), (rough, "Roughness")):
        if pair:
            r = n.new("ShaderNodeMapRange")
            r.inputs[1].default_value = low; r.inputs[2].default_value = high
            r.inputs[3].default_value, r.inputs[4].default_value = pair
            l.new(no.outputs[0], r.inputs[0]); l.new(r.outputs[0], p.inputs[name])
    if bump:
        bu = n.new("ShaderNodeBump"); bu.inputs["Strength"].default_value = bump; bu.inputs["Distance"].default_value = .05
        l.new(no.outputs[0], bu.inputs["Height"]); l.new(bu.outputs[0], p.inputs["Normal"])
    return m


plaster = textured(material("plaster", (.3, .22, .14), .92), (.25, .185, .12), (.40, .305, .205), 5.5, (1, 1, .6), .3, .7, .9, 14)
wood = textured(material("wood", (.3, .15, .06), .42), (.12, .05, .016), (.50, .26, .105), 5, (.16, 2.5, 5), .36, .64, .3, 12)
case = material("case", (.17, .115, .075), .42, .35, Coat_Weight=.5, Coat_Roughness=.22)  # clean warm metal
plate = material("plate", (.045, .038, .032), .42, .4)
chrome = material("chrome", (.82, .78, .72), .16, 1)
copper = material("copper", (.72, .31, .14), .28, 1)
nickel = material("nickel", (.80, .77, .72), .2, 1)
ivory = material("ivory", (.84, .75, .58), .22, 0, Coat_Weight=.6)
hole = material("hole", (.02, .014, .01), .7)
brass = textured(material("brass", (.7, .42, .14), .3, 1), (.74, .45, .15), (.36, .18, .05), 3, low=.45, high=.75, rough=(.25, .5))
tin = material("tin", (.55, .5, .44), .3, 1)
amber = material("amber", (.16, .022, .004), .08, 0, Coat_Weight=1.)
glass = bpy.data.materials.new("glass"); glass.use_nodes = True
g = glass.node_tree.nodes; g.clear()
o = g.new("ShaderNodeOutputMaterial"); mix = g.new("ShaderNodeMixShader"); clear = g.new("ShaderNodeBsdfTransparent")
shine = g.new("ShaderNodeBsdfGlossy"); rim = g.new("ShaderNodeLayerWeight"); rim.inputs[0].default_value = .22
clear.inputs[0].default_value = (1, .93, .82, 1); shine.inputs["Roughness"].default_value = .03
glass.node_tree.links.new(rim.outputs["Facing"], mix.inputs[0]); glass.node_tree.links.new(clear.outputs[0], mix.inputs[1])
glass.node_tree.links.new(shine.outputs[0], mix.inputs[2]); glass.node_tree.links.new(mix.outputs[0], o.inputs[0])


def add(name, verts, faces, mat, smooth=False, bevel=0.):
    me = bpy.data.meshes.new(name); me.from_pydata(verts, [], faces); me.update(); me.validate()
    ob = bpy.data.objects.new(name, me); scene.collection.objects.link(ob); me.materials.append(mat)
    if smooth or bevel:
        me.polygons.foreach_set("use_smooth", [True] * len(me.polygons))
    if bevel:
        b = ob.modifiers.new("b", "BEVEL"); b.width = bevel; b.segments = 6; b.limit_method = "ANGLE"; b.angle_limit = math.radians(50)
        b.harden_normals = True
    return ob


def outline(l, b, r, t, radius, n=14):
    pts = []
    for cx, cz, a in ((r - radius, t - radius, 0), (l + radius, t - radius, 90), (l + radius, b + radius, 180), (r - radius, b + radius, 270)):
        for i in range(n + 1):
            q = math.radians(a + 90 * i / n)
            pts.append(((cx + radius * math.cos(q)) * P, (cz + radius * math.sin(q)) * P))
    return pts


def slab(name, box, radius, front, back, mat, bevel=0.):
    pts = outline(*box, radius); n = len(pts)
    v = [(x, front * P, z) for x, z in pts] + [(x, back * P, z) for x, z in pts]
    f = [tuple(range(n)), tuple(range(2 * n - 1, n - 1, -1))] + [(i, i + n, (i + 1) % n + n, (i + 1) % n) for i in range(n)]
    return add(name, v, f, mat, bevel=bevel * P)


def frame(name, box, radius, thick, depth, mat):
    cu = bpy.data.curves.new(name, "CURVE"); cu.dimensions = "3D"; cu.bevel_depth = thick * P; cu.bevel_resolution = 6
    s = cu.splines.new("POLY"); pts = outline(*box, radius); s.points.add(len(pts) - 1); s.use_cyclic_u = True
    for q, (x, z) in zip(s.points, pts): q.co = (x, depth * P, z, 1)
    ob = bpy.data.objects.new(name, cu); scene.collection.objects.link(ob); cu.materials.append(mat)
    return ob


def lathe(name, profile, at, mat, axis="z", n=96, teeth=0):
    """Turns a profile of (radius, height) around an axis through [at]."""
    v, f = [], []
    for r, h in profile:
        for i in range(n):
            a = 2 * math.pi * i / n
            q = r * (1 - (.035 if teeth and r and (i * teeth * 2 // n) % 2 else 0))
            x, y = q * math.cos(a), q * math.sin(a)
            v.append((at[0] + x, at[1] + y, at[2] + h) if axis == "z" else (at[0] + x, at[1] - h, at[2] + y))
    for j in range(len(profile) - 1):
        for i in range(n):
            q = (j * n + i, j * n + (i + 1) % n, (j + 1) * n + (i + 1) % n, (j + 1) * n + i)
            f.append(q if axis == "z" else q[::-1])
    return add(name, v, f, mat, smooth=not teeth)


# The wall and the shelf.
add("wall", [(-20, WALL * P, -6), (20, WALL * P, -6), (20, WALL * P, 24), (-20, WALL * P, 24)], [(0, 1, 2, 3)], plaster)
slab("shelf", (-2000, LOW - 44, 2000, LOW), 1, -40, WALL, wood, 5)

# The radio. Its front is at depth 0.
slab("body", (-HALF, LOW + 8, HALF, TOP), 46, 0, 235, case, 15)
for x in (-HALF + 100, HALF - 100): slab("foot", (x - 34, LOW, x + 34, LOW + 14), 4, 24, 200, hole, 2)
slab("plate", (-HALF + 20, LOW + 27, HALF - 20, TOP - 19), 30, -3, 20, plate, 3)
frame("trim", (-HALF + 20, LOW + 27, HALF - 20, TOP - 19), 30, 4.5, -3, chrome)
slab("dial", DIAL, 24, -4, 10, hole)
frame("dial trim", (DIAL[0] - 3, DIAL[1] - 3, DIAL[2] + 3, DIAL[3] + 3), 26, 6.5, -7, chrome)
slab("speaker", SPEAKER, 12, -4, 10, hole)
frame("speaker trim", (SPEAKER[0] - 2, SPEAKER[1] - 2, SPEAKER[2] + 2, SPEAKER[3] + 2), 14, 4, -5, copper)
for x, z in KNOBS:
    at = (x * P, 0, z * P); r = (KNOB - 5) * P
    lathe("knob", [(r, 0), (r, .12), (r, .22), (r * .992, .255), (r * .97, .285), (r * .935, .307), (r * .89, .32), (r * .80, .325), (0, .325)], at, nickel, "y", 192)
    lathe("cap", [(r * .79, .30), (r * .79, .44), (r * .77, .49), (r * .71, .525), (r * .5, .545), (0, .55)], at, ivory, "y")

# The lamps, standing off the wall on a hook. [u] is a hundredth of their height, as in the drawn lamp.
away = WALL - 95
near = FAR / (FAR + away)
flames = []
for side, (px, pz) in zip((-1, 1), LAMPS):
    x = px / near * P; z = (EYE + (pz - EYE) / near) * P; u = LAMP / near * P / 100; y = away * P
    at = (x, y, z)
    lathe("base", [(0, 0), (13.6, 0), (15, 1.2), (15, 6.2), (13.4, 8.4)], at, amber).scale = (1, 1, 1)
    flames.append((side, x, y, z, u))
    for ob in [scene.collection.objects[-1]]: bpy.data.objects.remove(ob)
    def part(name, profile, mat): return lathe(name, [(r * u, h * u) for r, h in profile], at, mat)
    part("base", [(0, 0), (13.4, 0), (14.6, .6), (15, 1.8), (15, 5.6), (14.4, 7.4), (13.4, 8.3)], amber)
    part("band", [(13.3, 7.8), (13.9, 8), (13.9, 12.6), (13.3, 12.8)], tin)
    part("oil", [(13.3, 12.4), (14.1, 13.4), (14.3, 15.4), (13.6, 17.6), (11.4, 19.6), (7.6, 20.8), (5.6, 21)], amber)
    part("neck", [(5.9, 20.6), (5.9, 22), (5, 22.4), (5, 26), (6, 26.6), (8.4, 27.2), (8.8, 28), (8.8, 30.4), (8.2, 31.2), (4.2, 31.6), (0, 31.6)], brass)
    chimney = part("chimney", [(7.6, 31), (9.6, 34), (11.9, 39), (12.7, 44), (12, 49), (10, 54), (7.6, 59), (6.2, 64), (5.5, 72), (5.2, 84), (5.2, 99)], glass)
    chimney.visible_shadow = False
    rim = bpy.ops.mesh.primitive_torus_add(location=(x, y, z + 99 * u), major_radius=5.2 * u, minor_radius=.22 * u)
    bpy.context.object.data.materials.append(chrome); bpy.context.object.visible_shadow = False
    wheel = lathe("wheel", [(0, -.5 * u), (2.3 * u, -.5 * u), (2.3 * u, .5 * u), (0, .5 * u)], (0, 0, 0), brass, n=60, teeth=15)
    wheel.rotation_euler = (0, math.radians(90), 0); wheel.location = (x + 11 * u, y, z + 24.2 * u)
    rod = lathe("rod", [(.45 * u, 0), (.45 * u, 7 * u)], (0, 0, 0), brass); rod.rotation_euler = (0, math.radians(90), 0); rod.location = (x + 4.5 * u, y, z + 24.2 * u)
    # The arm that holds it off the wall.
    bpy.ops.mesh.primitive_cylinder_add(radius=.9 * u, depth=(WALL - away) * P, location=(x, (WALL + away) / 2 * P, z + 23.4 * u), rotation=(math.radians(90), 0, 0))
    bpy.context.object.data.materials.append(brass)


def lamp_light(kind, name, at, power, color, size, aim=None):
    d = bpy.data.lights.new(name, kind); d.energy = power; d.color = color
    if kind == "AREA": d.size = size
    else: d.shadow_soft_size = size
    ob = bpy.data.objects.new(name, d); ob.location = at; scene.collection.objects.link(ob)
    if aim:
        from mathutils import Vector
        ob.rotation_euler = (Vector(aim) - Vector(at)).to_track_quat("-Z", "Y").to_euler()
    ob.visible_camera = False
    ob.visible_glossy = kind == "AREA"  # the app draws the flame, so the glass must not show another
    return ob


middle = (LOW + TOP) / 2 * P
FIRE = (1, .46, .14)
passes = {"room": [lamp_light("AREA", "day", (-5, -16, TOP * P + 9), 820 if CAR else 1150, (1, .86, .70), 9, (0, 0, middle))]}
for side, x, y, z, u in flames:
    passes["left" if side < 0 else "right"] = [
        lamp_light("POINT", "flame", (x, y, z + 40 * u), 215 if CAR else 100, FIRE, .13),
        # What the room throws back on the radio's front, so that it takes part in the movement.
        lamp_light("AREA", "bounce", (side * 11, -9, TOP * P + 1.5), 820 if CAR else 1000, FIRE, 3, (0, 0, middle)),
    ]

world = bpy.data.worlds.new("w"); scene.world = world; world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (.9, .8, .7, 1)

cam = bpy.data.cameras.new("cam"); eye = bpy.data.objects.new("cam", cam); scene.collection.objects.link(eye); scene.camera = eye
eye.location = (0, -FAR * P, EYE * P); eye.rotation_euler = (math.radians(90), 0, 0)
cam.sensor_fit = "HORIZONTAL"; cam.sensor_width = 36; cam.lens = 36 * FAR / W; cam.shift_y = (H / 2 - EYE) / W  # no tilt: the front stays a true rectangle
r = scene.render; r.engine = "CYCLES"; r.resolution_x = round(W * size); r.resolution_y = round(H * size); r.resolution_percentage = 100
r.image_settings.file_format = "OPEN_EXR"; r.image_settings.color_depth = "16"
c = scene.cycles; c.device = "CPU"; c.samples = samples; c.use_denoising = True; c.max_bounces = 6; c.transparent_max_bounces = 12; c.sample_clamp_indirect = 3

pendulum = []
if mode == "clock":
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import clock
    FONT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res/font/cairo_extrabold.ttf")
    pendulum = clock.build(globals())
    for ob in pendulum: ob.hide_render = True

from bpy_extras.object_utils import world_to_camera_view
from mathutils import Vector
bpy.context.view_layer.update()
q = world_to_camera_view(scene, eye, Vector((HALF * P, 0, TOP * P)))
print("front corner", round(q.x * W - W / 2, 2), HALF, round(q.y * H, 2), TOP)
for side, x, y, z, u in flames:
    q = world_to_camera_view(scene, eye, Vector((x, y, z + 32 * u))); print("wick", round(q.x * W - W / 2, 1), round(q.y * H, 1))

if mode == "clock":
    # Three pictures from one camera: the whole wall, and on it, sharper, the radio and the clock.
    def shoot(name, box, scale, count, extra=""):
        l, b, rr, t = box
        r.resolution_x, r.resolution_y = round(W * scale), round(H * scale); c.samples = count
        r.use_border = r.use_crop_to_border = True
        r.border_min_x, r.border_max_x, r.border_min_y, r.border_max_y = (l + W / 2) / W, (rr + W / 2) / W, b / H, t / H
        got = {}
        for part in passes:
            for other, lights in passes.items():
                for ob in lights: ob.hide_render = other != part
            world.node_tree.nodes["Background"].inputs[1].default_value = .11 if part == "room" else 0
            r.filepath = os.path.join(out, f"{name}_{part}.exr"); bpy.ops.render.render(write_still=True)
            im = bpy.data.images.load(r.filepath); im.colorspace_settings.name = "Linear Rec.709"
            px = np.empty(len(im.pixels), np.float32); im.pixels.foreach_get(px)
            got[part] = px.reshape(im.size[1], im.size[0], 4)[::-1]
        np.savez_compressed(os.path.join(out, name + ".npz"), **{k: v if name == "pendulum" else v[..., :3] for k, v in got.items()})
        print("shot", name, got[part].shape)

    wanted = sys.argv[5].split(",") if len(sys.argv) > 5 else ["wall", "front", "clock", "pendulum"]
    if "wall" in wanted: shoot("wall", (-W // 2, 0, W // 2, H), .8 * size, samples)
    if "front" in wanted: shoot("front", (-740, 0, 740, 670), 2 * size, samples)
    if "clock" in wanted: shoot("clock", (-230, 540, 230, 1240), 2 * size, samples)
    if "pendulum" in wanted:
        for ob in scene.collection.objects: ob.visible_camera = ob.type == "LIGHT" and False
        for ob in pendulum: ob.hide_render = False; ob.visible_camera = True
        r.film_transparent = True; r.image_settings.color_mode = "RGBA"
        shoot("pendulum", (-48, 620, 48, 1010), 2 * size, samples)
    sys.exit()

strip = len(sys.argv) > 5 and sys.argv[5] == "knobs"
front = len(sys.argv) > 5 and sys.argv[5] == "front"
if strip:
    low_edge, high_edge = (KNOBS[0][1] - KNOB - 6) / H, (KNOBS[0][1] + KNOB + 6) / H
    r.use_border = True; r.border_min_x, r.border_max_x, r.border_min_y, r.border_max_y = 0, 1, low_edge, high_edge
    old = dict(np.load(os.path.join(out, name_out + ".npz")))
if front:
    from PIL import Image
    r.use_border = True; r.border_min_x, r.border_max_x, r.border_min_y, r.border_max_y = .055, .945, 0, 640 / H
    def larger(x): return np.stack([np.asarray(Image.fromarray(x[..., i]).resize((r.resolution_x, r.resolution_y), Image.BICUBIC)) for i in range(3)], -1)
    old = {k: larger(v.astype(np.float32)) for k, v in np.load(os.path.join(out, mode + ".npz")).items()}
shots = {}
for name in passes:
    for other, lights in passes.items():
        for ob in lights: ob.hide_render = other != name
    world.node_tree.nodes["Background"].inputs[1].default_value = .11 if name == "room" else 0
    r.filepath = os.path.join(out, f"{mode}_{name}.exr"); bpy.ops.render.render(write_still=True)
    im = bpy.data.images.load(r.filepath); im.colorspace_settings.name = "Linear Rec.709"
    px = np.empty(len(im.pixels), np.float32); im.pixels.foreach_get(px)
    shots[name] = px.reshape(im.size[1], im.size[0], 4)[::-1, :, :3]
    if strip:
        rows = len(shots[name]); top, bottom = round(rows * (1 - high_edge)) + 3, round(rows * (1 - low_edge)) - 3
        old[name][top:bottom] = shots[name][top:bottom]; shots[name] = old[name]
    if front:
        hh, ww = shots[name].shape[:2]; top, left = round(hh * (1 - 640 / H)) + 4, round(ww * .055) + 4
        old[name][top:, left:ww - left] = shots[name][top:, left:ww - left]; shots[name] = old[name]
np.savez_compressed(os.path.join(out, ("wide" if front else name_out) + ".npz"), **shots)
