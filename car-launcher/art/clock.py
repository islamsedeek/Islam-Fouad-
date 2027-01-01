"""The wall clock above the radio, after the owner's photos. room.py builds it in the "clock" picture.

Its hands, the swinging of its pendulum, and the white pattern of its lower glass are drawn by the app (Clock.kt).
Numbers are design pixels of the picture, as in room.py.
"""
import math
import bpy

LEFT, RIGHT, LOW, TOP = -192, 192, 552, 1207
FRONT, WALL = 195, 290  # depths
FACE, FACE_R = (0, 1004), 136
WINDOW = (-139, 614, 139, 788)  # the lower glass
PIVOT, BOB, BOB_R = 1004, 678, 40


def build(room):
    """[room] is the module-like dict of room.py: its helpers and materials."""
    P, EYE, FAR = room["P"], room["EYE"], room["FAR"]
    add, lathe, material, textured = room["add"], room["lathe"], room["material"], room["textured"]
    collection = bpy.context.scene.collection

    def spot(x, z, depth):  # where a point of the picture is in the room, at that depth
        n = FAR / (FAR + depth)
        return x / n * P, depth * P, (EYE + (z - EYE) / n) * P

    def panel(name, box, front, back, mat, bevel=1.5):
        l, b, r, t = box
        pts = [spot(l, b, front), spot(r, b, front), spot(r, t, front), spot(l, t, front)]
        v = pts + [(x, back * P, z) for x, _, z in pts]
        f = [(0, 1, 2, 3), (7, 6, 5, 4)] + [(i, i + 4, (i + 1) % 4 + 4, (i + 1) % 4) for i in range(4)]
        return add(name, v, f, mat, bevel=bevel * P)

    # Strong straight grain with arches in the middle, stained orange-brown.
    oak = material("oak", (.3, .12, .03), .38, 0, Coat_Weight=.35)
    t = oak.node_tree; n = t.nodes; l = t.links; p = n["Principled BSDF"]
    co = n.new("ShaderNodeTexCoord"); m1 = n.new("ShaderNodeMapping"); m1.inputs["Scale"].default_value = (1, 1, .16)
    rings = n.new("ShaderNodeTexWave"); rings.wave_type = "RINGS"; rings.rings_direction = "SPHERICAL"
    rings.inputs["Scale"].default_value = 6.5; rings.inputs["Distortion"].default_value = 7
    rings.inputs["Detail"].default_value = 4; rings.inputs["Detail Scale"].default_value = 1.6
    m1.inputs["Location"].default_value = (0, 0, -1.55)
    fine = n.new("ShaderNodeTexNoise"); fine.inputs["Scale"].default_value = 46; fine.inputs["Detail"].default_value = 8
    m2 = n.new("ShaderNodeMapping"); m2.inputs["Scale"].default_value = (1.5, 1, .05)
    mix = n.new("ShaderNodeMath"); mix.operation = "MULTIPLY_ADD"; mix.inputs[1].default_value = .30
    half = n.new("ShaderNodeMath"); half.operation = "MULTIPLY"; half.inputs[1].default_value = .80
    ramp = n.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = .36; ramp.color_ramp.elements[0].color = (.075, .025, .006, 1)
    ramp.color_ramp.elements[1].position = .74; ramp.color_ramp.elements[1].color = (.40, .155, .032, 1)
    bump = n.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = .25; bump.inputs["Distance"].default_value = .02
    l.new(co.outputs["Object"], m1.inputs[0]); l.new(m1.outputs[0], rings.inputs["Vector"])
    l.new(co.outputs["Object"], m2.inputs[0]); l.new(m2.outputs[0], fine.inputs["Vector"])
    l.new(fine.outputs[0], half.inputs[0]); l.new(rings.outputs["Fac"], mix.inputs[0]); l.new(half.outputs[0], mix.inputs[2])
    l.new(mix.outputs[0], ramp.inputs[0]); l.new(ramp.outputs[0], p.inputs["Base Color"])
    l.new(mix.outputs[0], bump.inputs["Height"]); l.new(bump.outputs[0], p.inputs["Normal"])

    black = material("lacquer", (.012, .010, .009), .32, 0, Coat_Weight=.4)
    back = textured(material("mahogany", (.13, .035, .015), .5), (.085, .02, .009), (.20, .058, .024), 7, (1.4, 1, .1), .3, .7)
    silver = material("silver", (.60, .58, .54), .42, .2)
    inner = material("silver inner", (.74, .72, .67), .36, .3)
    coal = material("coal", (.008, .007, .006), .25, 0, Coat_Weight=.6)
    steel = material("steel", (.80, .78, .74), .24, 1)

    # The case: black sides, the wooden front with a round opening, and a plank at the foot.
    wl, wb, wr, wt = WINDOW
    for a, b in ((LEFT, wl), (wr, RIGHT)): panel("post", (a, LOW + 4, b, TOP), FRONT + 9, WALL, black)
    panel("box", (wl - 4, wt + 6, wr + 4, TOP - 2), FRONT + 42, WALL, black)
    panel("foot", (LEFT + 4, LOW, RIGHT - 4, wb - 4), FRONT + 9, WALL, black)
    panel("back", (wl - 30, wb - 20, wr + 30, wt + 30), FRONT + 76, WALL, back)
    wood_l, wood_r = LEFT + 17, RIGHT - 17
    cx, cz = FACE; r = FACE_R
    hole, rim = [], []
    for i in range(160):
        a = 2 * math.pi * (i + .5) / 160; c, s = math.cos(a), math.sin(a)
        k = min((wood_r - cx if c > 0 else cx - wood_l) / max(abs(c), 1e-6), (TOP + 1 - cz if s > 0 else cz - wt) / max(abs(s), 1e-6))
        hole.append((cx + r * c, cz + r * s)); rim.append((cx + k * c, cz + k * s))
    corners = [(wood_l, wt), (wood_r, wt), (wood_r, TOP + 1), (wood_l, TOP + 1)]
    for q in corners: rim[min(range(160), key=lambda i: math.dist(rim[i], q))] = q
    v = [spot(x, z, FRONT) for x, z in hole + rim] + [spot(x, z, FRONT)[:1] + ((FRONT + 16) * P,) + spot(x, z, FRONT)[2:] for x, z in hole + rim]
    f = []
    for i in range(160):
        j = (i + 1) % 160
        f += [(i, j, 160 + j, 160 + i)[::-1], (i, j, 320 + j, 320 + i), (160 + i, 160 + j, 480 + j, 480 + i)[::-1]]
    add("wood", v, f, oak)
    arch = [(wood_l + (wood_r - wood_l) * i / 24, wb + 7 * (1 - (i / 12 - 1) ** 2)) for i in range(25)]
    edge = [(wood_r, LOW + 7), (wood_l, LOW + 7)]
    pts = edge[::-1] + arch[::-1]; k = len(pts)
    v = [spot(x, z, FRONT) for x, z in pts]; v += [(x, (FRONT + 16) * P, z) for x, _, z in v]
    add("plank", v, [tuple(range(k))] + [(i, (i + 1) % k, (i + 1) % k + k, i + k) for i in range(k)], oak)

    # The face.
    d = FRONT + 13; near = FAR / (FAR + d); u = P / near
    at = spot(cx, cz, d)
    lathe("face", [(r * u, 0), (r * 1.0 * u, 0), (0, .002)], at, silver, "y", 160)
    lathe("face inner", [(r * .635 * u, .004), (0, .006)], at, inner, "y", 160)
    lathe("face ring", [(r * 1.03 * u, .0), (r * 1.0 * u, .06), (r * .975 * u, .07), (r * .955 * u, .03), (r * .95 * u, .004)], at, steel, "y", 160)

    def mark(angle, a, b, wide, tall):
        c, s = math.sin(math.radians(angle)), math.cos(math.radians(angle))
        q = [(a, -wide), (b, -wide), (b, wide), (a, wide)]
        pts = [(at[0] + (m * c + w * s) * r * u, at[2] + (m * s - w * c) * r * u) for m, w in q]
        v = [(x, at[1] - .006, z) for x, z in pts] + [(x, at[1] - .006 - tall, z) for x, z in pts]
        add("mark", v, [(4, 5, 6, 7), (7, 6, 5, 4)] + [(i, (i + 1) % 4, (i + 1) % 4 + 4, i + 4) for i in range(4)], coal)

    for i in range(60):
        if i % 5: mark(i * 6, .855, .905, .0035, .002)
        else: mark(i * 6, .885, .91, .011, .002)
        if i % 5 == 0 and i % 15: mark(i * 6, .655, .84, .026, .05)
    font = bpy.data.fonts.load(room["FONT"])
    for text, angle in (("12", 0), ("3", 90), ("6", 180), ("9", 270)):
        cu = bpy.data.curves.new(text, "FONT"); cu.body = text; cu.font = font; cu.size = r * .36 * u
        cu.extrude = .025; cu.bevel_depth = .006; cu.offset = .008; cu.align_x = "CENTER"; cu.align_y = "CENTER"
        ob = bpy.data.objects.new(text, cu); collection.objects.link(ob); cu.materials.append(coal)
        ob.rotation_euler = (math.radians(90), 0, 0)
        ob.location = (0, 0, 0); bpy.context.view_layer.update()
        xs = [c[0] for c in ob.bound_box]; ys = [c[1] for c in ob.bound_box]
        c, s = math.sin(math.radians(angle)), math.cos(math.radians(angle))
        ob.location = (at[0] + c * r * .74 * u - (max(xs) + min(xs)) / 2, at[1] - .035, at[2] + s * r * .735 * u - (max(ys) + min(ys)) / 2)
    for x in (-.33, .31):
        q = (at[0] + x * r * u, at[1] - .006, at[2] - .165 * r * u)
        lathe("arbor ring", [(.068 * r * u, 0), (.066 * r * u, .018), (.052 * r * u, .02), (.05 * r * u, .004)], q, steel, "y", 48)
        lathe("arbor", [(.051 * r * u, .003), (0, .003)], q, coal, "y", 48)
        lathe("arbor pin", [(.018 * r * u, .004), (.018 * r * u, .012), (0, .012)], q, steel, "y", 4)

    # The hook it hangs on.
    hx, hy, hz = spot(0, TOP + 9, WALL - 12)
    bpy.ops.mesh.primitive_torus_add(location=(hx, hy, hz), major_radius=.1, minor_radius=.03, rotation=(math.radians(90), 0, 0))
    bpy.context.object.data.materials.append(room["brass"])

    # The pendulum, rendered alone: it swings in the app.
    d = FRONT + 45; near = FAR / (FAR + d); u = P / near
    bx, by, bz = spot(0, BOB, d); top = spot(0, PIVOT, d)[2]
    parts = [lathe("bob", [(BOB_R * u, -.03), (BOB_R * u, .0), (BOB_R * .97 * u, .035), (BOB_R * .9 * u, .055), (BOB_R * .66 * u, .075), (BOB_R * .64 * u, .05), (BOB_R * .61 * u, .05), (BOB_R * .58 * u, .07), (0, .085)], (bx, by, bz), steel, "y", 128)]
    bpy.ops.mesh.primitive_cylinder_add(radius=4.2 * u, depth=top - bz, location=(bx, by + .01, (top + bz) / 2)); parts.append(bpy.context.object)
    bpy.ops.mesh.primitive_cylinder_add(radius=3.2 * u, depth=11 * u, location=(bx, by, bz - (BOB_R + 4) * u)); parts.append(bpy.context.object)
    parts[1].data.materials.append(steel); parts[2].data.materials.append(room["brass"])
    return parts
