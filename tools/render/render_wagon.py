"""Render one wagon item model off-screen (Blender, vanilla textures, same engine/settings as render_birds.py).

    MODEL=<repo>/resources/assets/colonies_at_war/models/item/wagon_s0_l3_p0.json OUT=level3.png [ANGLE=235] [PITCH=20] [ZOOM=..]
        blender -b --factory-startup --python render_wagon.py

The production models face -z (the item display turns them half a round, see tools/make_wagons.py), so the default
camera is the designers' 55 degrees plus 180: the same picture of the wagon as in wagon-design/b, front to the left.
A one-block cube outline stands beside the shafts for scale.

For checking the hitch only: STANDIN=horse|donkey|pair and HITCH=<blocks> add boxes the size of the animals, placed as
CaravanWagon.java places them (the shaft tip HITCH blocks behind the middle of the animal); not used for the docs renders.
"""
import json
import math
import os

HERE = os.path.dirname(os.path.abspath(__file__))
R = "D:/Claude/caw-040/render"
model_path = os.environ["MODEL"]
out = os.environ["OUT"]
angle = float(os.environ.get("ANGLE", "235"))
pitch = float(os.environ.get("PITCH", "20"))

ns = {"__name__": "mcrender"}
with open(os.path.join(R, "mcrender.py"), encoding="utf-8") as f:
    exec(compile(f.read(), "mcrender.py", "exec"), ns)
bpy = ns["bpy"]
Vector = ns["Vector"]
ns["clear_scene"]()

with open(model_path, encoding="utf-8") as fh:
    model = json.load(fh)
ns["build_model_meshes"](model)

# one-block cube outline for scale (12 thin black bars), beside the wagon
e = 0.35
cube_el = []
lo, hi = 24.0, 40.0
Z0 = -14.0   # model units, 16 = one block
def bar(a, b):
    return {"from": a, "to": b, "faces": {f: {"texture": "#b", "uv": [0, 0, 16, 16]} for f in ("north", "south", "east", "west", "up", "down")}}
for y in (0, 16 - e):
    cube_el.append(bar([lo, y, Z0], [hi, y + e, Z0 + e]))
    cube_el.append(bar([lo, y, Z0 + 16 - e], [hi, y + e, Z0 + 16]))
    cube_el.append(bar([lo, y, Z0], [lo + e, y + e, Z0 + 16]))
    cube_el.append(bar([hi - e, y, Z0], [hi, y + e, Z0 + 16]))
for x in (lo, hi - e):
    for z in (Z0, Z0 + 16 - e):
        cube_el.append(bar([x, 0, z], [x + e, 16, z + e]))
ns["build_model_meshes"]({"textures": {"b": "minecraft:block/black_concrete"}, "elements": cube_el})

STANDIN = os.environ.get("STANDIN")
if STANDIN:
    def animal(cx_u, fc, scale, tag):
        """a horse-sized block animal: body, four legs, neck and head, tail; cx_u = x centre (units), fc = z centre (units)."""
        def bx(x0, y0, z0, x1, y1, z1):
            return {"from": [cx_u + x0 * scale, y0 * scale, fc + z0 * scale], "to": [cx_u + x1 * scale, y1 * scale, fc + z1 * scale],
                    "faces": {f: {"texture": "#" + tag, "uv": [0, 0, 16, 16]} for f in ("north", "south", "east", "west", "up", "down")}}
        # units: the front of the animal is -z here; body f from +0.625 to -0.875 blocks = z from -10 to +14
        return [bx(-5, 11, -10, 5, 21, 14), bx(-4.5, 0, -9, -1.5, 11, -6), bx(1.5, 0, -9, 4.5, 11, -6),
                bx(-4.5, 0, 9, -1.5, 11, 12), bx(1.5, 0, 9, 4.5, 11, 12), bx(-2.5, 17, -20, 2.5, 30, -9),
                bx(-2.5, 26, -30, 2.5, 33, -18), bx(-1.5, 16, 14, 1.5, 26, 18)]
    h = float(os.environ.get("HITCH", "0.5"))
    centre = 8.0 - 16.0 * (1.5 + h)
    els = []
    if STANDIN == "pair":
        els = animal(8 - 7.5, centre, 1.0, "h") + animal(8 + 7.5, centre, 1.0, "h")
    else:
        els = animal(8.0, centre, 0.87 if STANDIN == "donkey" else 1.0, "h")
    ns["build_model_meshes"]({"textures": {"h": "minecraft:block/brown_wool"}, "elements": els})

# neutral ground so the wagon is seated and casts a shadow
mesh = bpy.data.meshes.new("ground")
g = 14.0
mesh.from_pydata([(-g, -g, -0.004), (g, -g, -0.004), (g, g, -0.004), (-g, g, -0.004)], [], [(0, 1, 2, 3)])
obj = bpy.data.objects.new("ground", mesh)
bpy.context.scene.collection.objects.link(obj)
mat = bpy.data.materials.new("ground_mat")
mat.use_nodes = True
b = mat.node_tree.nodes["Principled BSDF"]
b.inputs["Base Color"].default_value = (0.80, 0.80, 0.77, 1.0)
b.inputs["Roughness"].default_value = 1.0
mesh.materials.append(mat)

bounds = ((-3 / 16, 0, -1.0), (41 / 16, 2.0, 2.0))
ns["setup_scene"](bounds, ground=False, angle_deg=angle, pitch_deg=pitch)
scene = bpy.context.scene
cam = scene.camera
cam.data.ortho_scale = float(os.environ.get("ZOOM", "4.3"))
bg = scene.world.node_tree.nodes.get("Background")
if bg:
    shade = [float(v) for v in os.environ.get("BG", "0.90,0.90,0.88").split(",")]     # a pale canvas needs a darker backdrop
    bg.inputs["Color"].default_value = (shade[0], shade[1], shade[2], 1.0)
    bg.inputs["Strength"].default_value = 1.0
scene.render.resolution_x = int(os.environ.get("W", "1000"))
scene.render.resolution_y = int(os.environ.get("H", "800"))
scene.render.filepath = out
scene.render.image_settings.file_format = "PNG"
bpy.ops.render.render(write_still=True)
print("RENDERED", out, len(model["elements"]), "elements")
