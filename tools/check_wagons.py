#!/usr/bin/env python3
"""The wagon item models are what tools/make_wagons.py writes now, and CaravanWagon.java places them with the same numbers.

check-all runs every tools/check_*.py; this one is `make_wagons.py --check` (the eight models and the plain item's overrides
list are compared with the files on disk, every element is inside -16..32, and TIP_Z / FRONT_Z in CaravanWagon.java agree with the
drawing) plus the lang line of the item and the registration of the item.

The Mantle wagon (style 3) adds: its part item and its three particle types are registered and named, each particle has its
description and sprites, the parts' mark is a mark of its own, and the client's particle provider is registered from the client
side alone and named by no class outside the client package (so a dedicated server never loads it).
"""
import json
import os
import pathlib
import re
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parent


def main():
    bad = []
    r = subprocess.run([sys.executable, str(HERE / "make_wagons.py"), "--check"], capture_output=True, text=True)
    print(r.stdout.strip())
    if r.returncode != 0:
        bad.append(r.stdout.strip() or r.stderr.strip())
    lang = json.loads((REPO / "resources/assets/colonies_at_war/lang/en_us.json").read_text(encoding="utf-8"))
    if "item.colonies_at_war.wagon" not in lang:
        bad.append("lang: item.colonies_at_war.wagon is missing")
    war = (REPO / "src/me/lovkar/war/Warfare.java").read_text(encoding="utf-8")
    if not re.search(r'ITEMS\.register\("wagon"', war):
        bad.append("Warfare.java does not register the item 'wagon'")
    tab = war[war.index("private static void addToCreativeTab"):]
    if "WAGON" in tab:
        bad.append("the wagon token must not be in a creative tab")
    wag = (REPO / "src/me/lovkar/war/campaign/CaravanWagon.java").read_text(encoding="utf-8")
    bird = (REPO / "src/me/lovkar/war/campaign/BirdFlight.java").read_text(encoding="utf-8")
    tag = re.search(r'String TAG = "([^"]+)"', wag).group(1)
    if tag == re.search(r'String TAG = "([^"]+)"', bird).group(1):
        bad.append("the wagon's mark must differ from the birds' mark")
    bad += mantle(lang, war, tag, re.search(r'String TAG = "([^"]+)"', bird).group(1))
    if bad:
        print("check_wagons FAILED:")
        for b in bad:
            print("  " + b)
        return 1
    print("check_wagons: ok")
    return 0


def code_only(text):
    """Java without its comments and strings: what the class really names."""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    text = re.sub(r"//[^\n]*", "", text)
    return re.sub(r'"(?:[^"\\\n]|\\.)*"', '""', text)


def mantle(lang, war, wagon_tag, bird_tag):
    bad = []
    assets = REPO / "resources/assets/colonies_at_war"
    if "item.colonies_at_war.wagon_part" not in lang:
        bad.append("lang: item.colonies_at_war.wagon_part is missing")
    if not re.search(r'ITEMS\.register\("wagon_part"', war):
        bad.append("Warfare.java does not register the item 'wagon_part'")
    for name in ("mantle_mote", "mantle_glyph", "mantle_signal"):
        if not re.search(r'PARTICLE_TYPES\.register\("' + name + '"', war):
            bad.append("Warfare.java does not register the particle type '" + name + "'")
        desc = assets / "particles" / (name + ".json")
        if not desc.is_file():
            bad.append("particles/" + name + ".json is missing")
            continue
        for sprite in json.loads(desc.read_text(encoding="utf-8")).get("textures", []):
            png = assets / "textures/particle" / (sprite.split(":", 1)[1] + ".png")
            if not png.is_file():
                bad.append("the sprite " + sprite + " of " + name + " has no picture")
    if "PARTICLE_TYPES.register(modEventBus)" not in war:
        bad.append("Warfare.java does not register PARTICLE_TYPES on the mod bus")
    # the reaching tentacle's tip wears a mint glow cap (levels 4 and 5), so the reach reads at night
    for n in (4, 5):
        tip = assets / "models/item" / ("wagon_part_s3_l" + str(n) + "_tent_a_tip.json")
        faces = [f.get("texture") for e in json.loads(tip.read_text(encoding="utf-8")).get("elements", []) for f in e["faces"].values()]
        if "#glow" not in faces:
            bad.append(tip.name + ": the reaching tip has no glow cap")
    part = (REPO / "src/me/lovkar/war/campaign/MantleWagon.java").read_text(encoding="utf-8")
    lit = re.search(r"boolean bright\(final int kind\) \{(.*?)\n    \}", part, re.S)
    if not lit or "MantleLayout.TENT_A_TIP" not in lit.group(1):
        bad.append("MantleWagon.bright must light the reaching tip (its glow cap)")
    ptag = re.search(r'String TAG = "([^"]+)"', part).group(1)
    if ptag in (wagon_tag, bird_tag):
        bad.append("the Mantle parts' mark must differ from the wagon's and the birds' marks")
    client = REPO / "src/me/lovkar/war/client/MantleParticles.java"
    head = client.read_text(encoding="utf-8")
    if not re.search(r"@EventBusSubscriber\([^)]*value\s*=\s*Dist\.CLIENT", head):
        bad.append("MantleParticles must be an @EventBusSubscriber with value = Dist.CLIENT")
    for java in (REPO / "src").rglob("*.java"):
        if "client" in java.relative_to(REPO / "src").parts:
            continue
        if re.search(r"\bMantleParticles\b", code_only(java.read_text(encoding="utf-8"))):
            bad.append(str(java.relative_to(REPO)) + " names the client-only MantleParticles")
    return bad


if __name__ == "__main__":
    sys.exit(main())
