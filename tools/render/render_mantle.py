"""Render the Mantle wagon (style 3) off-screen from the production files: the body model, every part model placed and moved
as the server places and moves it (src/me/lovkar/war/campaign/MantleWagon.java, numbers from MantleLayout.java), and the
particles as the server sends them and the client draws them (client/MantleParticles.java), with the production sprites.

    LEVEL=5 OUT=x.png [MODE=day|night] [T=<tick>] [FRAMES=<n> STEP=<ticks> (OUT holds {k})] [PARTS=1] [CUBE=1]
    [ANGLE PITCH ZOOM W H] blender -b --factory-startup --python render_mantle.py

The scene is the display's own frame (the drawing's: front at +z, the wagon's display at (8, 8, 8)), so the camera angle is
the designers' 55 degrees. The motion is the server's, continuous (the client glides between the server's poses); one fixed
story is told, the same for every picture: a reach from tick 6, the eyes on the left screen from 36 to 58, a blink at 86, a
signal ring at 14, a spark at 60, the wagon rolling at 0.06 blocks a tick.
"""
import ast
import json
import math
import os
import random
import re
import shutil
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
ASSETS = os.path.join(REPO, "resources", "assets", "colonies_at_war")
R = "D:/Claude/caw-040/render"

# the mod's own textures next to the vanilla ones the renderer pulls from the jar
TEXD = os.path.join(tempfile.gettempdir(), "caw_mantle_tex")
os.makedirs(TEXD, exist_ok=True)
for f in os.listdir(os.path.join(ASSETS, "textures", "block")):
    if f.startswith("mantle_") and f.endswith(".png"):
        shutil.copy(os.path.join(ASSETS, "textures", "block", f), os.path.join(TEXD, f))
os.environ["MC_TEX_DIR"] = TEXD
os.environ["MC_JAR"] = "D:/Claude/voyager-libs/client-1.21.1-20240808.144430-extra.jar"

level = int(os.environ["LEVEL"])
out = os.environ["OUT"]
mode = os.environ.get("MODE", "day")
angle = float(os.environ.get("ANGLE", "55"))
pitch = float(os.environ.get("PITCH", "20"))
frames = int(os.environ.get("FRAMES", "0"))
step = float(os.environ.get("STEP", "2"))
t_still = float(os.environ.get("T", "12"))

# ---------------------------------------------------------------- the layout, read from the generated Java


def java_table(name):
    src = open(os.path.join(REPO, "src", "me", "lovkar", "war", "campaign", "MantleLayout.java"), encoding="utf-8").read()
    m = re.search(r"static final double(?:\[\])+ " + name + r" = (\{.*?\});", src, re.S)
    return ast.literal_eval(m.group(1).replace("{", "[").replace("}", "]"))


PARTS = java_table("PARTS")[level]
HOOD = java_table("HOOD")[level]
SCREENS = java_table("SCREENS")[level]
NAMES = {1: "glow", 2: "eye_l", 3: "eye_r", 4: "tent_a", 5: "tent_a_tip", 6: "tent_b", 7: "tent_c", 8: "tent_d", 9: "wheel_big",
         10: "wheel_small", 11: "eyes_screen_l", 12: "eyes_screen_r"}
WHEEL_R = {9: 8.0 / 16, 10: 6.0 / 16}

# ---------------------------------------------------------------- the motion (MantleWagon.java, continuous)

SWAY_PERIOD, REACH_OUT, REACH_HOLD, REACH_BACK = 60.0, 24.0, 44.0, 48.0
REACH_SIDE, REACH_FORWARD, REACH_TIP, REACH_LONGER, LOOK, LOOK_PERIOD = 80.0, -30.0, 45.0, 0.3, 7.0, 40.0
SHUT, PULSE = 0.12, 0.05
STORY = {"reach": 6.0, "screen": (36.0, 58.0), "blink": 86.0, "signal": 14, "spark": 60, "speed": 0.06}


def smooth(x):
    c = min(1.0, max(0.0, x))
    return c * c * (3 - 2 * c)


def reach(t):
    u = t - STORY["reach"]
    if level < 4 or u <= 0:
        return 0.0, u
    if u < REACH_OUT:
        return smooth(u / REACH_OUT), u
    if u < REACH_OUT + REACH_HOLD:
        return 1.0, u
    return smooth(1 - (u - REACH_OUT - REACH_HOLD) / REACH_BACK), u


def sway(kind, t):
    a = 4.0 if level <= 3 else 5.0
    ph = {7: 2.1, 6: 1.0, 8: 3.2}.get(kind, 0.0)
    w = 2 * math.pi * t / SWAY_PERIOD + ph
    return a * math.sin(w), 0.6 * a * math.sin(w + 1.3)


def eye_open(b):
    if b < 0 or b > 5:
        return 1.0
    if b < 1:
        return 1 + (SHUT - 1) * b
    if b < 3:
        return SHUT
    return SHUT + (1 - SHUT) * (b - 3) / 2


# ---------------------------------------------------------------- Blender

ns = {"__name__": "mcrender"}
with open(os.path.join(R, "mcrender.py"), encoding="utf-8") as f:
    exec(compile(f.read(), "mcrender.py", "exec"), ns)
bpy = ns["bpy"]
Vector = ns["Vector"]
import mathutils

ns["EMISSIVE"].update({"mantle_eye", "mantle_glow", "mantle_screen"})
ns["clear_scene"]()
AX = {"x": Vector((1, 0, 0)), "y": Vector((0, 0, 1)), "z": Vector((0, -1, 0))}


def mc(v):
    """a vector of the display's frame (x, y up, z front) in Blender's axes"""
    return Vector((v[0], -v[2], v[1]))


def turn(about_z, about_x):
    return mathutils.Quaternion(AX["z"], math.radians(about_z)) @ mathutils.Quaternion(AX["x"], math.radians(about_x))


def local(p):
    return Vector(((p[0] - 8) / 16, (p[1] - 8) / 16, (p[2] - 8) / 16))


def holder(name, model_file):
    """an empty that is the item display (its transformation) holding the production model, turned as the display turns it"""
    model = json.load(open(os.path.join(ASSETS, "models", "item", model_file), encoding="utf-8"))
    h = bpy.data.objects.new("h_" + name, None)
    bpy.context.scene.collection.objects.link(h)
    h.rotation_mode = "QUATERNION"
    a = bpy.data.objects.new("a_" + name, None)
    bpy.context.scene.collection.objects.link(a)
    a.parent = h
    # the display draws the model turned half a round about its centre: Ry180 . (p / 16 - 0.5)
    a.matrix_parent_inverse = mathutils.Matrix.Identity(4)
    a.matrix_basis = mathutils.Matrix.Rotation(math.pi, 4, "Z") @ mathutils.Matrix.Translation(Vector((-0.5, 0.5, -0.5)))
    for o in ns["build_model_meshes"](model):
        o.parent = a
        o.matrix_parent_inverse = mathutils.Matrix.Identity(4)
    return h


def place(h, t_mc, q, s):
    """the display's transformation (translation in blocks, left rotation, scale), the display standing at the drawing's (8, 8, 8)"""
    h.location = mc(Vector((t_mc[0] + 0.5, t_mc[1] + 0.5, t_mc[2] + 0.5)))
    h.rotation_quaternion = q
    h.scale = (s[0], s[2], s[1])


body = holder("body", f"wagon_s3_l{level}_p2.json")
place(body, (0, 0, 0), mathutils.Quaternion(), (1, 1, 1))
pieces = []
for row in PARTS:
    kind = int(row[0])
    pieces.append({"kind": kind, "pivot": local(row[1:4]), "h": holder(NAMES[kind] + str(len(pieces)), f"wagon_part_s3_l{level}_{NAMES[kind]}.json")})
root_a = next((p for p in pieces if p["kind"] == 4), None)

for _m in bpy.data.materials:
    if _m.name in ("mc_mantle_eye", "mc_mantle_glow", "mc_mantle_screen") and _m.use_nodes:
        for _n in _m.node_tree.nodes:
            if _n.type == "BSDF_PRINCIPLED":
                for _l in list(_m.node_tree.links):
                    if _l.to_socket == _n.inputs["Base Color"]:
                        _m.node_tree.links.remove(_l)
                _n.inputs["Base Color"].default_value = (0, 0, 0, 1)
                _n.inputs["Specular IOR Level"].default_value = 0.0
                _n.inputs["Emission Strength"].default_value = {"mc_mantle_eye": 0.95, "mc_mantle_glow": 0.7, "mc_mantle_screen": 0.9}[_m.name]


def full_bright(h):
    """A part the server draws at full brightness (MantleWagon.bright): its skin shows its own colour at night, not the
    world's dark; its own copy of the skin, lit from the texture (the glow, eyes and screens are emissive already)."""
    lit = {}
    for o in h.children_recursive:
        if o.type != "MESH":
            continue
        for slot in o.material_slots:
            m = slot.material
            if m is None or m.name != "mc_mantle_skin":
                continue
            if m.name not in lit:
                c = m.copy()
                c.name = m.name + "_lit"
                nt = c.node_tree
                b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
                src = next((l.from_socket for l in nt.links if l.to_socket == b.inputs["Base Color"]), None)
                if src is not None:
                    nt.links.new(src, b.inputs["Emission Color"])
                b.inputs["Emission Strength"].default_value = 0.6
                lit[m.name] = c
            slot.link = "OBJECT"
            slot.material = lit[m.name]


if mode == "night":
    for _p in pieces:
        if _p["kind"] == 5:
            full_bright(_p["h"])

# the screen's own animation (mantle_screen.png.mcmeta): which frame at tick t
_meta = json.load(open(os.path.join(ASSETS, "textures", "block", "mantle_screen.png.mcmeta"), encoding="utf-8"))["animation"]
_seq = [(fr["index"], fr.get("time", _meta.get("frametime", 1))) for fr in _meta["frames"]]
_cycle = sum(d for _, d in _seq)


def screen_frame(t):
    u = t % _cycle
    for idx, d in _seq:
        if u < d:
            return idx
        u -= d
    return _seq[-1][0]


def set_screen(t):
    m = bpy.data.materials.get("mc_mantle_screen")
    if not m:
        return
    for n in m.node_tree.nodes:
        if n.type == "MAPPING":
            img = next(x for x in m.node_tree.nodes if x.type == "TEX_IMAGE").image
            w, h = img.size
            n.inputs["Location"].default_value = (0.0, 1.0 - (screen_frame(t) + 1) * w / h, 0.0)


def pose(t):
    e, u = reach(t)
    held = 1.0 if REACH_OUT <= u < REACH_OUT + REACH_HOLD else 0.0
    look = math.sin(2 * math.pi * u / LOOK_PERIOD) * LOOK * e * held
    rolled = STORY["speed"] * t
    for p in pieces:
        k, pv, h = p["kind"], p["pivot"], p["h"]
        if k in (4, 5, 6, 7, 8):
            if k in (4, 5):
                sz, sx = sway(4, t)
                arm = turn(sz * (1 - e) + REACH_SIDE * e, sx * (1 - e) + REACH_FORWARD * e + look)
                longer = 1 + REACH_LONGER * e
                if k == 4 or root_a is None:
                    place(h, pv, arm_b(arm), (longer,) * 3)
                else:
                    # the tip: carried by the arm from its root, then curled about the joint
                    j = rot_mc(arm, (pv - root_a["pivot"]) * longer) + root_a["pivot"]
                    tip = arm @ turn(REACH_TIP * e + look * 0.85, 0)
                    place(h, j, arm_b(tip), (longer,) * 3)
            else:
                sz, sx = sway(k, t)
                place(h, pv, arm_b(turn(sz, sx)), (1, 1, 1))
        elif k in (2, 3):
            s = 1 + PULSE * 0.5 * (1 + math.sin(2 * math.pi * t / SWAY_PERIOD))
            o = eye_open(t - STORY["blink"] - (0 if k == 2 else 2))
            place(h, pv, mathutils.Quaternion(), (s, s * o, s))
        elif k in (11, 12):
            a, b = STORY["screen"]
            shown = k == 11 and a <= t < b
            g = min(1.0, (t - a) / 2) if shown else 0.0
            s = max(0.001, g)
            place(h, pv, mathutils.Quaternion(), (s, s, s))
        elif k in (9, 10):
            place(h, pv, mathutils.Quaternion(AX["x"], rolled / WHEEL_R[k]), (1, 1, 1))
        else:
            place(h, pv, mathutils.Quaternion(), (1, 1, 1))
    set_screen(t)


def arm_b(q):
    """turn() already builds the quaternion on Blender's axes"""
    return q


def rot_mc(q, v):
    """turn a display-frame vector by a Blender-axes quaternion, back in the display frame"""
    w = q @ mc(v)
    return Vector((w[0], w[2], -w[1]))


# ---------------------------------------------------------------- scale cube, ground, camera, light

if os.environ.get("CUBE", "1") == "1":
    e_ = 0.35
    lo, hi, Z0 = -24.0, -8.0, 14.0

    def bar(a, b):
        return {"from": a, "to": b, "faces": {f: {"texture": "#b", "uv": [0, 0, 16, 16]} for f in ("north", "south", "east", "west", "up", "down")}}
    cube = []
    for y in (0, 16 - e_):
        cube.append(bar([lo, y, Z0], [hi, y + e_, Z0 + e_]))
        cube.append(bar([lo, y, Z0 + 16 - e_], [hi, y + e_, Z0 + 16]))
        cube.append(bar([lo, y, Z0], [lo + e_, y + e_, Z0 + 16]))
        cube.append(bar([hi - e_, y, Z0], [hi, y + e_, Z0 + 16]))
    for x in (lo, hi - e_):
        for z in (Z0, Z0 + 16 - e_):
            cube.append(bar([x, 0, z], [x + e_, 16, z + e_]))
    ns["build_model_meshes"]({"textures": {"b": "minecraft:block/black_concrete"}, "elements": cube})

mesh = bpy.data.meshes.new("ground")
g = 14.0
mesh.from_pydata([(-g, -g, -0.004), (g, -g, -0.004), (g, g, -0.004), (-g, g, -0.004)], [], [(0, 1, 2, 3)])
gobj = bpy.data.objects.new("ground", mesh)
bpy.context.scene.collection.objects.link(gobj)
gmat = bpy.data.materials.new("ground_mat")
gmat.use_nodes = True
gb = gmat.node_tree.nodes["Principled BSDF"]
gb.inputs["Base Color"].default_value = (0.80, 0.80, 0.77, 1.0) if mode == "day" else (0.035, 0.05, 0.047, 1.0)
gb.inputs["Roughness"].default_value = 1.0
mesh.materials.append(gmat)

bounds = ((-25 / 16, 0, -1.0), (19 / 16, 2.0, 2.0))
ns["setup_scene"](bounds, ground=False, angle_deg=angle, pitch_deg=pitch)
scene = bpy.context.scene
cam = scene.camera
cam.data.ortho_scale = float(os.environ.get("ZOOM", "4.3"))
if os.environ.get("SHIFT"):
    cam.data.shift_x, cam.data.shift_y = [float(v) for v in os.environ["SHIFT"].split(",")]
bg = scene.world.node_tree.nodes.get("Background")
sun = [o for o in bpy.data.objects if o.type == "LIGHT"][0]
if mode == "day":
    bg.inputs["Color"].default_value = (0.90, 0.90, 0.88, 1.0)
    bg.inputs["Strength"].default_value = 1.0
else:
    bg.inputs["Color"].default_value = (0.004, 0.014, 0.012, 1.0)
    bg.inputs["Strength"].default_value = 1.0
    sun.data.energy = 0.0
    for rot, en in (((math.radians(62), 0, math.radians(215)), 2.6), ((math.radians(70), 0, math.radians(130)), 0.7)):
        sd = bpy.data.lights.new("rim", "SUN")
        sd.energy = en
        sd.color = (0.55, 1.0, 0.82)
        so = bpy.data.objects.new("rim", sd)
        bpy.context.scene.collection.objects.link(so)
        so.rotation_euler = rot
    for p in pieces:
        if p["kind"] in (2, 3):
            ld = bpy.data.lights.new("pl", "POINT")
            ld.energy = 16 if level == 5 else 10
            ld.color = (0.45, 1.0, 0.8)
            ld.shadow_soft_size = 0.12
            lo_ = bpy.data.objects.new("pl", ld)
            bpy.context.scene.collection.objects.link(lo_)
            pv = p["pivot"]
            lo_.location = mc(Vector((pv[0] + 0.5, pv[1] + 0.5 - 0.5 / 16, pv[2] + 0.5 + 4 / 16)))
scene.render.resolution_x = int(os.environ.get("W", "1000"))
scene.render.resolution_y = int(os.environ.get("H", "800"))
scene.render.image_settings.file_format = "PNG"

# ---------------------------------------------------------------- particles (MantleWagon.particles, MantleParticles.Glow)

SPRITES = os.path.join(ASSETS, "textures", "particle")
_mats = {}


def sprite_mat(name):
    if name in _mats:
        return _mats[name]
    path = os.path.join(SPRITES, name + ".png")
    if not os.path.exists(path):
        path = ns["texture_path"]("glow") or path
    m = bpy.data.materials.new("p_" + name)
    m.use_nodes = True
    nt = m.node_tree
    for n in list(nt.nodes):
        nt.nodes.remove(n)
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(path, check_existing=True)
    tex.image.colorspace_settings.name = "sRGB"
    tex.interpolation = "Closest"
    oi = nt.nodes.new("ShaderNodeObjectInfo")
    sep = nt.nodes.new("ShaderNodeSeparateColor")
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = "MULTIPLY"
    em = nt.nodes.new("ShaderNodeEmission")
    em.inputs["Strength"].default_value = 3.5
    tr = nt.nodes.new("ShaderNodeBsdfTransparent")
    mix = nt.nodes.new("ShaderNodeMixShader")
    o = nt.nodes.new("ShaderNodeOutputMaterial")
    L = nt.links.new
    L(tex.outputs["Color"], em.inputs["Color"])
    L(tex.outputs["Alpha"], mul.inputs[0])
    L(oi.outputs["Color"], sep.inputs["Color"])
    L(sep.outputs["Red"], mul.inputs[1])
    L(mul.outputs["Value"], mix.inputs["Fac"])
    L(tr.outputs["BSDF"], mix.inputs[1])
    L(em.outputs["Emission"], mix.inputs[2])
    L(mix.outputs["Shader"], o.inputs["Surface"])
    if hasattr(m, "surface_render_method"):
        m.surface_render_method = "BLENDED"
    m.use_backface_culling = False
    _mats[name] = m
    return m


class Sim:
    """The server's emission (rates, places, speeds, the sliding second) and the client's particles, tick by tick."""

    def __init__(self):
        self.rnd = random.Random(11)
        self.live = []
        self.recent = [-1000] * 6
        self.head = 0
        self.glyphs = 0
        self.sent = 0
        self.mote_next = -10 ** 6      # the first tick it is asked
        self.glyph_next = -10 ** 6

    def emit(self, t, kind, pos, vel):
        if t - self.recent[self.head] < 20:
            return
        self.recent[self.head] = t
        self.head = (self.head + 1) % 6
        self.sent += 1
        r = self.rnd
        p = {"kind": kind, "pos": [pos[0] / 16, pos[1] / 16, pos[2] / 16], "v": list(vel), "age": 0, "tw": r.randrange(4), "alpha": 0.0}
        if kind == "mote":
            p.update(life=60 + r.randrange(16), size=0.07 + r.random() * 0.03)
        elif kind == "glyph":
            p.update(life=36 + r.randrange(10), size=0.085, sprite=f"mantle_glyph_{r.randrange(6)}")
        elif kind == "signal":
            p.update(life=56, size=0.22)
        else:
            p.update(life=2 + r.randrange(2), size=0.1 * (r.random() * 0.5 + 0.5), alpha=1.0)
            p["v"] = [v * 0.25 for v in vel]
        self.live.append(p)

    def tick(self, t):
        r = self.rnd
        if t >= self.mote_next:
            self.mote_next = t + (7 if level >= 4 else 6) + r.randrange(5)
            phi = math.radians((r.random() * 2 - 1) * 100)
            rad = HOOD[3] + 1.5 + r.random() * 2
            z = HOOD[0] + 1 + r.random() * (HOOD[1] - HOOD[0] - 2)
            self.emit(t, "mote", (8 + rad * math.sin(phi), HOOD[2] + rad * math.cos(phi), z), (math.sin(phi) * 0.004, 0.012 + r.random() * 0.008, 0))
        if level >= 4 and t >= self.glyph_next:
            self.glyph_next = t + 8 + r.randrange(5)
            sides = [s for s in SCREENS if s[6] != 0]
            sc = sides[self.glyphs % len(sides)]
            along = ((self.glyphs // len(sides)) * 0.6180339887 + 0.13 * (self.glyphs % len(sides))) % 1.0
            self.glyphs += 1
            self.emit(t, "glyph", (sc[0] + sc[6] * 2, sc[1] + sc[4] * (r.random() * 2 - 1), sc[2] + sc[5] * (2 * along - 1)),
                      (sc[6] * 0.004, 0.014 + r.random() * 0.006, 0))
        if level >= 5 and t % 130 == STORY["signal"]:
            self.emit(t, "signal", (8, HOOD[4] + 2, (HOOD[0] + HOOD[1]) / 2), (0, 0.008, 0))
        if SCREENS and t % 150 == STORY["spark"]:
            sc = SCREENS[0]   # the left wall, the one the night camera sees
            self.emit(t, "spark", (sc[0] + sc[6] + sc[3] * (r.random() * 2 - 1), sc[1] + sc[4] * (r.random() * 2 - 1), sc[2] + sc[7] + sc[5] * (r.random() * 2 - 1)),
                      (sc[6] * 0.03, 0.01, sc[7] * 0.03))
        keep = []
        for p in self.live:
            p["age"] += 1
            if p["age"] >= p["life"]:
                continue
            for i in range(3):
                p["pos"][i] += p["v"][i]
                p["v"][i] *= 0.985
            v = p["age"] / p["life"]
            a = min(1.0, v * 6, (1 - v) * 2.2)
            if p["kind"] == "mote":
                p["v"][0] += math.sin(p["age"] * 0.15 + p["tw"]) * 0.0006
                p["v"][2] += math.cos(p["age"] * 0.15 + p["tw"]) * 0.0006
                p["sprite"] = f"mantle_mote_{(p['age'] // 5 + p['tw']) % 4}"
                a *= 0.65 + 0.35 * math.sin(p["age"] * 0.7 + p["tw"])
            elif p["kind"] == "glyph":
                a *= 0.9
            elif p["kind"] == "signal":
                p["sprite"] = f"mantle_signal_{p['age'] * 5 // p['life']}"
                p["quad"] = p["size"] * (1 + 2.6 * v)
                a = min(1.0, v * 8) * (1 - v) ** 0.9
            else:
                p["sprite"] = "glow"
                a = 1.0
            p["alpha"] = max(0.0, min(1.0, a))
            keep.append(p)
        self.live = keep


sim = Sim() if os.environ.get("PARTS") == "1" else None
_planes = []


def plane():
    me = bpy.data.meshes.new("pp")
    me.from_pydata([(-.5, -.5, 0), (.5, -.5, 0), (.5, .5, 0), (-.5, .5, 0)], [], [(0, 1, 2, 3)])
    uv = me.uv_layers.new()
    for l, c in zip(me.loops, [(0, 0), (1, 0), (1, 1), (0, 1)]):
        uv.data[l.index].uv = c
    o = bpy.data.objects.new("pp", me)
    bpy.context.scene.collection.objects.link(o)
    o.rotation_euler = cam.rotation_euler
    me.materials.append(sprite_mat("mantle_mote_0"))
    return o


def show_particles():
    while len(_planes) < len(sim.live):
        _planes.append(plane())
    for i, o in enumerate(_planes):
        if i >= len(sim.live):
            o.hide_render = True
            continue
        p = sim.live[i]
        o.hide_render = False
        m = sprite_mat(p.get("sprite", "mantle_mote_0"))
        if o.data.materials[0] is not m:
            o.data.materials[0] = m
        # the drawing's units in blocks; the display stands at the drawing's (8, 8, 8): blocks = units / 16 already
        o.location = mc(Vector(p["pos"]))
        q = 2 * p.get("quad", p["size"])
        o.scale = (q, q, q)
        c = p["alpha"]
        o.color = (c, c, c, 1)


PREROLL = 140


def run_to(t, clock):
    """advance the particles from the clock to tick t"""
    while clock < t:
        sim.tick(clock)
        clock += 1
    return clock


if frames:
    clock = -PREROLL
    for k in range(frames):
        t = k * step
        pose(t)
        if sim:
            clock = run_to(int(t), clock)
            show_particles()
        scene.render.filepath = out.replace("{k}", f"{k:02d}")
        bpy.ops.render.render(write_still=True)
    print("RENDERED", out, frames, "frames", "particles sent", sim.sent if sim else 0)
else:
    pose(t_still)
    if sim:
        run_to(int(t_still), -PREROLL)
        show_particles()
    scene.render.filepath = out
    bpy.ops.render.render(write_still=True)
    print("RENDERED", out, "live particles", {k: sum(1 for p in sim.live if p["kind"] == k) for k in ("mote", "glyph", "signal", "spark")} if sim else 0)
