"""Does every line the Caravan Post's windows show fit the pane it is drawn in?

BlockUI never lets a text pane spill over its neighbours: it cuts. A pane without wrap shows only
the first line that fits its width and drops the rest of the sentence; a wrapping pane shows as
many lines as its height holds and drops the others. Both look fine in the layout file and in the
lang file, and both turn up only in a client - the Guards line that lost "fit in the War Room",
the By bird line that never said why it was grey.

So this lays the text out the way BlockUI and Minecraft do it, and fails when a line loses words:

  * every glyph is as wide as the vanilla font draws it, read from ascii.png in the client jar
    (WAR_LIBS) - a space is 4, an "i" 2, most letters 6;
  * a pane wraps at int(width / textscale) font pixels, word by word, like Font.split;
  * a wrapping pane holds (int(height / textscale) + 1) // 9 lines; one without wrap holds one;
  * a pane wraps when its layout says wrap="true" or its window calls setTextWrap(true) on it.

The sentences come from en_us.json, filled in with the widest values a player is likely to see:
two-digit counts, the longest of the test colonies' names, the wider of the two birds.

Run from the repo root or tools/:  python tools/check_fit.py
"""
import glob
import io
import json
import os
import pathlib
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

_here = pathlib.Path.cwd()
ROOT = _here.parent if _here.name == "tools" else _here
if not (ROOT / "src").is_dir():
    ROOT = pathlib.Path(__file__).resolve().parent.parent
GUI = ROOT / "resources/assets/colonies_at_war/gui"
CLIENT = ROOT / "src/me/lovkar/war/client"
LANG = json.loads((ROOT / "resources/assets/colonies_at_war/lang/en_us.json").read_text(encoding="utf-8"))
LIBS = os.environ.get("WAR_LIBS", str(ROOT / "libs"))

P = "com.colonies_at_war."
PLACE = "Millbrook"                                  # the longest name among the test colonies
BIRDS = [LANG[P + "bird.pigeon"], LANG[P + "bird.eagle"]]
SPAN = "45 seconds"                                  # Caravans.span: a bird's time in words


def font():
    """Advance of every character the vanilla default font draws from a bitmap, plus the space."""
    from PIL import Image
    for jar in sorted(glob.glob(os.path.join(LIBS, "*.jar"))):
        with zipfile.ZipFile(jar) as z:
            if "assets/minecraft/font/include/default.json" not in z.namelist():
                continue
            advance = dict(json.loads(z.read("assets/minecraft/font/include/space.json"))["providers"][0]["advances"])
            for p in json.loads(z.read("assets/minecraft/font/include/default.json"))["providers"]:
                if p["type"] != "bitmap":
                    continue
                ns, path = p["file"].split(":")
                img = Image.open(io.BytesIO(z.read(f"assets/{ns}/textures/{path}"))).convert("RGBA")
                rows = p["chars"]
                cw, ch = img.width // len(rows[0]), img.height // len(rows)
                scale = p.get("height", 8) / ch
                px = img.load()
                for r, row in enumerate(rows):
                    for c, cp in enumerate(row):
                        if cp == "\u0000" or cp in advance:
                            continue
                        w = next((x + 1 for x in range(cw - 1, -1, -1)
                                  if any(px[c * cw + x, r * ch + y][3] for y in range(ch))), 0)
                        advance[cp] = int(0.5 + w * scale) + 1
            return advance
    return None


ADVANCE = font()


def width(text):
    return sum(ADVANCE.get(c, 6) for c in text)


def lines(text, limit):
    """Word wrap as Font.split does it: as many words as fit, a word that fits nowhere on its own line."""
    out, cur = [], ""
    for word in text.split(" "):
        joined = word if not cur else cur + " " + word
        if not cur or width(joined) <= limit:
            cur = joined
        else:
            out.append(cur)
            cur = word
    out.append(cur)
    return out


def fill(key, *args):
    """A lang line with its %s / %1$s filled in, as Component.translatable does it."""
    text = LANG[key]
    seq = iter(args)

    def one(m):
        if m.group(0) == "%%":
            return "%"
        return str(args[int(m.group(1)) - 1]) if m.group(1) else str(next(seq))
    return re.sub(r"%%|%(?:(\d+)\$)?s", one, text)


def panes(layout):
    """id -> (width, height, textscale, wrap) of every text pane in a layout."""
    out = {}
    for el in ET.parse(GUI / layout).getroot().iter():
        if el.tag != "text" or "id" not in el.attrib:
            continue
        w, h = (int(v) for v in el.attrib["size"].split())
        out[el.attrib["id"]] = (w, h, float(el.attrib.get("textscale", "1")), el.attrib.get("wrap") == "true")
    return out


def wrapped_in_code(window):
    """Ids of the text panes the window's code turns wrap on for."""
    text = (CLIENT / window).read_text(encoding="utf-8")
    bound = dict((var, pid) for var, pid in re.findall(r'Text\s+(\w+)\s*=\s*(?:\w+\.)?findPaneOfTypeByID\("(\w+)",\s*Text\.class\)', text))
    return {bound[var] for var in re.findall(r"(\w+)\.setTextWrap\(true\)", text) if var in bound}


# layout, window class, and for each pane the lines it can be given (key without the prefix, args)
WINDOWS = [
    ("caravanbay.xml", "CaravanBayWindow.java", {
        "escort": [("gui.caravan.escort", 10, 10, 12)],
        "birdinfo": [("gui.caravan.bird_ready", b, 12, 3, 2) for b in BIRDS] + [
            ("bird.no.too_much", 128, 3, 16, 2), ("bird.no.too_much", 1024, 16, 16, 2),
            ("bird.no.birds",), ("bird.no.off",), ("bird.no.away", SPAN),
            ("caravan.no.off",), ("caravan.no.post",), ("caravan.no.manifest", PLACE), ("caravan.no.loaded", PLACE),
            ("caravan.no.war", PLACE), ("caravan.no.notice", PLACE), ("caravan.no.not_ally", PLACE),
            ("caravan.no.dimension", PLACE), ("gui.caravan.no_places",)],
        "why": [("gui.caravan.ready", 16, PLACE), ("caravan.no.off",), ("caravan.no.post",), ("caravan.no.carter",),
                ("caravan.no.carter_busy",), ("caravan.no.manifest", PLACE), ("caravan.no.loaded", PLACE),
                ("caravan.no.war", PLACE), ("caravan.no.notice", PLACE), ("caravan.no.not_ally", PLACE),
                ("caravan.no.dimension", PLACE), ("gui.caravan.no_places",)],
        "where": [(k, b, PLACE, 45) for b in BIRDS for k in ("gui.caravan.bird.out", "gui.caravan.bird.back",
                                                               "gui.caravan.bird.incoming")]
                 + [(k, b, PLACE) for b in BIRDS for k in ("gui.caravan.bird.leaving", "gui.caravan.bird.arrived")],
        "how": [("gui.caravan.bird.load", 128), ("gui.caravan.bird.load_robbed", 128, 64, 128)],
    }),
    ("loft.xml", "LoftWindow.java", {
        "status": [("gui.loft.status", 5), ("gui.loft.unbuilt",), ("gui.loft.off",)],
        "pigeons": [("gui.loft.pigeons", 3, 3)],
        "pigeonnote": [("gui.loft.pigeon_note", 16)],
        "eagles": [("gui.loft.eagles", 2, 2)],
        "eaglenote": [("gui.loft.eagle_note", 2), ("gui.loft.no_eagle", 4), ("gui.loft.no_eagle_falconry", 4)],
        "where": [(k, b, PLACE, 45) for b in BIRDS for k in ("gui.loft.away.out", "gui.loft.away.back")],
        "what": [("gui.loft.away.load", 128), ("gui.loft.away.empty",)],
    }),
]


def main():
    if ADVANCE is None:
        print(f"  FAIL  no client jar with the vanilla font in {LIBS} - set WAR_LIBS")
        return 1
    bad = 0
    count = 0
    for layout, window, table in WINDOWS:
        known = panes(layout)
        wraps = wrapped_in_code(window)
        for pane, said in table.items():
            if pane not in known:
                print(f"  FAIL  {layout}: no text pane '{pane}'")
                bad += 1
                continue
            w, h, scale, wrap = known[pane]
            wrap = wrap or pane in wraps
            limit = int(w / scale)
            room = (int(h / scale) + 1) // 9 if wrap else 1
            for key, *args in said:
                count += 1
                text = fill(P + key, *args)
                laid = lines(text, limit)
                if len(laid) > room:
                    bad += 1
                    print(f"  FAIL  {layout} '{pane}' ({w}x{h} at {scale}, {'wraps, ' if wrap else 'no wrap, '}"
                          f"{room} line(s) of {limit} px) cannot hold {key}: {len(laid)} line(s), "
                          f"{width(text)} px\n        \"{text}\"\n        shows: \"{' / '.join(laid[:room])}\"")
    print(f"  {count} line(s) laid out in {sum(len(t) for _, _, t in WINDOWS)} pane(s); {bad} do not fit")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
