#!/usr/bin/env python3
"""The wagon item models are what tools/make_wagons.py writes now, and CaravanWagon.java places them with the same numbers.

check-all runs every tools/check_*.py; this one is `make_wagons.py --check` (the eight models and the plain item's overrides
list are compared with the files on disk, every element is inside -16..32, and TIP_Z / FRONT_Z in CaravanWagon.java agree with the
drawing) plus the lang line of the item and the registration of the item.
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
    if bad:
        print("check_wagons FAILED:")
        for b in bad:
            print("  " + b)
        return 1
    print("check_wagons: ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
