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

It also fails when any pane of any layout reaches past the paper the window is drawn on. The paper is
MineColonies' builder_paper.png, drawn stretched to the window's size; its painted part (the opaque
run down the middle column and across the middle row, less the dark edge line) is measured from the
texture, so a button laid out at y 242 of a 244-high window - on the shadow under the page, where it
once sat - is found without opening a client. Views and list rows are containers and are not counted;
a list's own box is.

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
CARTER = "Gwendolyn Whitfield"                    # a long name for a carter
SPAN = "45 seconds"                                  # Caravans.span: a bird's time in words
GOODS = "1024 Cooked Chicken, 640 Bread, 320 Baked Potato and more"  # Plunder.inWords: a load in words, the longest shape
GUARD_JOBS = ["Knight", "Ranger", "Druid", "Marksman", "Huscarl"]    # MineColonies' guard jobs, as its lang names them
GUARD_HUTS = ["Guard Tower", "Barracks Tower", "War Room", "Wall Tower"]  # the guard huts a post's guard may work in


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
    """A lang line with its %s / %1$s filled in, as Component.translatable does it. A "key" that is
    not in the lang file is a literal line, such as a name."""
    text = LANG[P + key] if P + key in LANG else key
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


PAPER = "assets/minecolonies/textures/gui/builderhut/builder_paper.png"

# The tab strip of a building window (the tabs on the left of the paper, y 12 to 176 of the 244-high window) is drawn
# OVER the paper: in the 0.4.0 in-game test it reached x 12.9 of the 190-wide window, so a pane at x 11 lost the first
# letter of its text. Everything must start at FREE_LEFT or further right; the free paper is FREE_LEFT to the paper's
# right edge.
TAB_STRIP_RIGHT = 13
FREE_LEFT = 14


def paper_box():
    """The painted part of the paper in texture pixels: (x0, y0, x1, y1), x1 and y1 exclusive, and the texture size."""
    from PIL import Image
    for jar in sorted(glob.glob(os.path.join(LIBS, "*.jar"))):
        with zipfile.ZipFile(jar) as z:
            if PAPER not in z.namelist():
                continue
            img = Image.open(io.BytesIO(z.read(PAPER))).convert("RGBA")
            px = img.load()
            w, h = img.size
            col = [y for y in range(h) if px[w // 2, y][3] == 255]
            row = [x for x in range(w) if px[x, h // 2][3] == 255]
            # one pixel in: the outermost opaque pixel is the page's dark edge line
            return (row[0] + 1, col[0] + 1, row[-1], col[-1]), (w, h)
    return None, None


def leaves(el, ox, oy):
    """(tag, id, x0, y0, x1, y1) of every pane that is not a container, in window pixels."""
    for c in el:
        if c.tag in ("view", "box", "image") or "size" not in c.attrib:
            if c.tag == "view" and "pos" in c.attrib and "size" in c.attrib:
                x, y = (int(v) for v in c.attrib["pos"].split())
                yield from leaves(c, ox + x, oy + y)
            continue
        w, h = (int(v) for v in c.attrib["size"].split())
        x, y = (int(v) for v in c.attrib.get("pos", "0 0").split())
        yield c.tag, c.attrib.get("id", "?"), ox + x, oy + y, ox + x + w, oy + y + h


def past_the_paper():
    """Panes that reach beyond the painted paper of their window; returns how many and prints them."""
    box, tex = paper_box()
    if box is None:
        print(f"  FAIL  no client jar with builder_paper.png in {LIBS} - set WAR_LIBS")
        return 1
    bad = 0
    seen = 0
    for path in sorted(GUI.glob("*.xml")):
        root = ET.parse(path).getroot()
        image = next((i for i in root.findall("image") if i.attrib.get("source", "").endswith("builder_paper.png")), None)
        if image is None:
            continue
        w, h = (int(v) for v in image.attrib["size"].split())
        sx, sy = w / tex[0], h / tex[1]
        x0, y0, x1, y1 = box[0] * sx, box[1] * sy, box[2] * sx, box[3] * sy
        for tag, ident, ax, ay, bx, by in leaves(root, 0, 0):
            seen += 1
            if ax < TAB_STRIP_RIGHT + 1 and ay < 176 and bx > 0 and ident not in ("paper",) and tag != "image":
                bad += 1
                print(f"  FAIL  {path.name} {tag} '{ident}' ({ax},{ay})-({bx},{by}) is under the tab strip "
                      f"(free paper starts at x {FREE_LEFT})")
                continue
            if ax < x0 or ay < y0 or bx > x1 or by > y1:
                bad += 1
                print(f"  FAIL  {path.name} {tag} '{ident}' ({ax},{ay})-({bx},{by}) reaches past the paper "
                      f"({x0:.1f},{y0:.1f})-({x1:.1f},{y1:.1f})")
    print(f"  {seen} pane(s) in the windows' layouts checked against the paper; {bad} reach past it")
    return bad


def pages(el, ox, oy, name):
    """Groups of panes that are on screen together: the window's own, and each page view with the window's own."""
    own = []
    for c in el:
        if c.tag == "view" and "pos" in c.attrib and "id" in c.attrib and c.attrib["id"].endswith("page"):
            x, y = (int(v) for v in c.attrib["pos"].split())
            yield (c.attrib["id"], list(leaves(c, ox + x, oy + y)))
    for item in leaves(el, ox, oy):
        own.append(item)
    yield ("", own)


def solid(a, b):
    """Two panes that must not overlap: not two texts (a text pane is a box, its words are shorter) and not the title."""
    return not (a[0] == "text" and b[0] == "text") and "title" not in (a[1], b[1])


def overlapping():
    """Panes of one page that overlap each other; returns how many and prints them."""
    bad = 0
    for path in sorted(GUI.glob("*.xml")):
        root = ET.parse(path).getroot()
        base = [t for t in leaves(root, 0, 0)]
        groups = {}
        for page, items in pages(root, 0, 0, path.name):
            groups.setdefault(page, items)
        window = [i for i in groups.get("", []) if not any(i in g for k, g in groups.items() if k)]
        for page, items in groups.items():
            if not page:
                continue
            check = window + items
            for i, a in enumerate(check):
                for b in check[i + 1:]:
                    if solid(a, b) and a[2] < b[4] and b[2] < a[4] and a[3] < b[5] and b[3] < a[5]:
                        bad += 1
                        print(f"  FAIL  {path.name} '{a[1]}' ({a[2]},{a[3]})-({a[4]},{a[5]}) overlaps '{b[1]}' "
                              f"({b[2]},{b[3]})-({b[4]},{b[5]})")
        if not any(groups.get(k) for k in groups if k):
            for i, a in enumerate(window):
                for b in window[i + 1:]:
                    if solid(a, b) and a[2] < b[4] and b[2] < a[4] and a[3] < b[5] and b[3] < a[5]:
                        bad += 1
                        print(f"  FAIL  {path.name} '{a[1]}' ({a[2]},{a[3]})-({a[4]},{a[5]}) overlaps '{b[1]}' "
                              f"({b[2]},{b[3]})-({b[4]},{b[5]})")
    print(f"  panes of one page checked against each other; {bad} overlap")
    return bad


def items(n):
    """A count with its noun, as Count.of writes it: "128 items"."""
    return fill("count.item" + (".one" if n == 1 else ""), n)


def stacks(n):
    return fill("count.stack" + (".one" if n == 1 else ""), n)


def guards(n):
    return fill("count.guard" + (".one" if n == 1 else ""), n)


# layout, window class, and for each pane the lines it can be given (key without the prefix, args)
WINDOWS = [
    ("caravanbay.xml", "CaravanBayWindow.java", {
        "status": [("gui.caravan.status", 5, stacks(20), guards(10)), ("gui.caravan.unbuilt",)],
        "dest": [("gui.caravan.dest_ally", PLACE), ("gui.caravan.no_places",)],
        "destinfo": [("gui.caravan.dest_info", 3000, 15), ("gui.caravan.dest_closed",)],
        "loadinfo": [("gui.caravan.loaded", 120, items(128), PLACE), ("gui.caravan.loaded_all", stacks(16), PLACE)],
        "have": [("gui.caravan.here",), ("gui.caravan.coming", 128, 128)] + [
            (k, 99, 128, 128) for k in ("gui.caravan.line_trade", "gui.caravan.line_help", "gui.caravan.line_ask")],
        "porch": [("gui.caravan.porch", items(128))],
        "how": [("gui.caravan.trip.load", guards(10), items(128)), ("gui.caravan.trip.load_robbed", guards(10), items(128), 64, items(128)),
                ("gui.caravan.bird.load", items(128)), ("gui.caravan.bird.load_robbed", items(128), 64, items(128))],
        "who": [(CARTER,)],
        "doing": [("caravan.status." + k, PLACE) for k in ("waiting", "loading", "walking", "escort", "road", "home")]
                 + [("caravan.status." + k,) for k in ("axles", "harness", "pins")],
        "escort": [("gui.caravan.escort", 10, 10, 12), ("gui.caravan.escort_post", 16, 16, 16), ("gui.caravan.escort_short", 10, 12),
                   ("gui.caravan.escort_none", 10)],
        "birdinfo": [("gui.caravan.bird_ready", b, 12, 3, 2) for b in BIRDS] + [
            ("bird.no.too_much", items(128), stacks(3), items(16), stacks(2)), ("bird.no.too_much", items(1024), stacks(16), items(16), stacks(2)),
            ("bird.no.birds",), ("bird.no.off",), ("bird.no.away", SPAN),
            ("caravan.no.off",), ("caravan.no.post",), ("caravan.no.manifest", PLACE), ("caravan.no.loaded", PLACE),
            ("caravan.no.war", PLACE), ("caravan.no.notice", PLACE), ("caravan.no.not_ally", PLACE),
            ("caravan.no.dimension", PLACE), ("gui.caravan.no_places",)],
        "why": [("gui.caravan.ready", stacks(16), PLACE), ("gui.caravan.part", 128, items(128)), ("gui.caravan.load_first",), ("caravan.no.off",), ("caravan.no.post",), ("caravan.no.carter",),
                ("caravan.no.carter_busy",), ("caravan.no.manifest", PLACE), ("caravan.no.loaded", PLACE),
                ("caravan.no.war", PLACE), ("caravan.no.notice", PLACE), ("caravan.no.not_ally", PLACE),
                ("caravan.no.dimension", PLACE), ("gui.caravan.no_places",)],
        "where": [(k, b, PLACE, 45) for b in BIRDS for k in ("gui.caravan.bird.out", "gui.caravan.bird.back",
                                                               "gui.caravan.bird.incoming")]
                 + [(k, b, PLACE) for b in BIRDS for k in ("gui.caravan.bird.leaving", "gui.caravan.bird.arrived")]
                 + [(k, PLACE, 45) for k in ("gui.caravan.trip.out", "gui.caravan.trip.back", "gui.caravan.trip.incoming")]
                 + [(k, PLACE) for k in ("gui.caravan.trip.leaving", "gui.caravan.trip.incoming_leaving",
                                         "gui.caravan.trip.arrived")],
    }),
    ("allies.xml", "AlliesWindow.java", {
        "status": [("gui.allies.status", 9, 63), ("gui.allies.status_offers", 9, 9)],
        "state": [("gui.allies.state", LANG[P + "gui.allies.word." + w], -100, 4000)
                  for w in ("allied", "war", "truce", "tense", "warm", "peace")],
        "detail": [("gui.allies.notice_mine", 48), ("gui.allies.notice_theirs", 48), ("gui.allies.offer_mine", 48),
                   ("gui.allies.offer_theirs", 48), ("gui.allies.peace_mine",), ("gui.allies.peace_theirs",),
                   ("gui.allies.betrayed_you", 168), ("gui.allies.untrusted", 168), ("gui.allies.allied_terms",),
                   ("gui.allies.may_offer",), ("ally.no.war", PLACE), ("ally.no.vassal", PLACE),
                   ("ally.no.cooldown", PLACE, 12), ("ally.no.warm", 35, 40)],
        "road": [(fill("gui.allies.road_out_one", 1, items(128), 30) + "; " + fill("gui.allies.road_in_one", 1, items(128), 30)
                  + fill("gui.allies.deals", 3),),
                 (fill("gui.allies.road_out", 3, items(128), 30) + fill("gui.allies.deals", 3),),
                 (fill("gui.allies.road_in_one", 1, items(128), 30) + "; " + fill("gui.allies.road_loading", 2),),
                 (fill("gui.allies.road_none") + fill("gui.allies.deals", 3),)],
        "unreadinfo": [("gui.allies.unread", 30), ("gui.allies.all_read",)],
        # the Letters page reads a keyed word (a deal, "A and B", a bird) translated, as Letters.text does
        "when": [(fill("gui.allies.new") + " " + fill("gui.allies.from", fill("gui.allies.minutes_ago", 119), PLACE),)],
        "line": [("market.letter." + k, PLACE, fill("market.deal", "4096 Cooked Chicken", "4096 Enchanted Golden Apple"),
                  PLACE) for k in ("trade_cancelled", "trade_war", "trade_gone", "trade_no_post", "trade_alliance",
                                   "trade_offer_expired", "trade_expired")]
                + [("market.letter.help_sent", "4096 Cooked Chicken", CARTER, fill("market.and", "Millbrook, Ashgrove", "Farrow"))]
                + [(k, b, PLACE, GOODS, SPAN) for b in BIRDS for k in ("bird.letter.left", "bird.letter.coming")]
                + [("bird.letter.delivered", PLACE, GOODS, b) for b in BIRDS],
    }),
    ("market.xml", "MarketWindow.java", {
        "title": [(k, 99, "Oakford-on-the-Marsh") for k in ("gui.market.trade_title", "gui.market.help_title_out", "gui.market.help_title_in",
                                           "gui.market.ask_title_out", "gui.market.ask_title_in")],
        "status": [("gui.market.no_allies",), ("gui.market.status", 9, 9), ("gui.market.status_waiting", 9, 9, 9)],
        "buildershint": [("gui.market.builders_hint",)],
        "givelabel": [("gui.market.you_give",)],
        "wantlabel": [("gui.market.you_want",)],
        "pickhint": [("gui.market.pick_hint",), ("gui.market.pick_hint_ask",)],
        "why": [("gui.market.pick_both",), ("gui.market.pick_want",), ("gui.market.no_allies",),
                ("gui.market.ready_trade", 4096, "Cooked Chicken", 4096, "Enchanted Golden Apple"),
                ("gui.market.ready_ask", 4096, "Enchanted Golden Apple", PLACE),
                ("market.no.notice", PLACE), ("market.no.count", 4096), ("market.no.their_post", PLACE),
                ("market.no.too_big", "4096 Cooked Chicken", 16),
                ("market.no.too_big_theirs", "4096 Cooked Chicken", PLACE, 16), ("caravan.no.post",), ("caravan.no.off",)],
    }),
    ("convoy.xml", "ConvoyWindow.java", {
        "status": [("gui.convoy.nothing", 128), ("gui.convoy.ready", 9), ("gui.convoy.loading", 9, 9, 9)],
        "hint": [("gui.convoy.hint",)],
        "posthint": [("gui.convoy.post_hint",)],
        "have": [("gui.convoy.here",), ("gui.convoy.coming", 128, 128)],
    }),
    ("caravanguards.xml", "CaravanGuardsWindow.java", {
        "status": [("gui.guards.status", 16, 16, 5), ("gui.guards.unbuilt",)],
        "note": [("gui.guards.hint",), ("gui.guards.none", 16, 16), ("gui.guards.over", 16, 16)],
        "name": [(CARTER,)],
        "what": [("gui.guards.what", job, hut, 5) for job in GUARD_JOBS for hut in GUARD_HUTS],
        "state": [("gui.guards.state." + k,) for k in ("home", "caravan", "wounded", "away")]
                 + [("gui.guards.state_elsewhere", fill("gui.guards.state." + k)) for k in ("home", "caravan", "wounded", "away")],
    }),
    ("caravanlook.xml", "CaravanLookWindow.java", {
        "status": [("gui.wagon.status", look, 5) for look in ("Merchant", "Country", "Painted", "Mantle")] + [("gui.wagon.unbuilt",), ("gui.wagon.level1",)],
        "note": [("gui.wagon.hint",), ("gui.wagon.hint_level1",), ("gui.wagon.thanks",), ("gui.wagon.lapsed",), ("gui.wagon.off",)],
        "name": [("wagon.style." + k,) for k in ("merchant", "country", "painted", "mantle")],
        "who": [("gui.wagon.for_all",)] + [("gui.wagon.for_tier", t) for t in ("Waker", "Colossus", "Titan")],
        "what": [("wagon.desc." + k,) for k in ("merchant", "country", "painted", "mantle")],
    }),
    ("loft.xml", "LoftWindow.java", {
        "status": [("gui.loft.status", 5), ("gui.loft.unbuilt",), ("gui.loft.off",)],
        "pigeons": [("gui.loft.pigeons", 3, 3)],
        "pigeonnote": [("gui.loft.pigeon_note", items(16))],
        "eagles": [("gui.loft.eagles", 2, 2)],
        "eaglenote": [("gui.loft.eagle_note", 2), ("gui.loft.no_eagle", 4), ("gui.loft.no_eagle_falconry", 4)],
        "where": [(k, b, PLACE, 45) for b in BIRDS for k in ("gui.loft.away.out", "gui.loft.away.back")],
        "what": [("gui.loft.away.load", items(128)), ("gui.loft.away.empty",)],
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
                text = fill(key, *args)
                laid = lines(text, limit)
                if len(laid) > room:
                    bad += 1
                    print(f"  FAIL  {layout} '{pane}' ({w}x{h} at {scale}, {'wraps, ' if wrap else 'no wrap, '}"
                          f"{room} line(s) of {limit} px) cannot hold {key}: {len(laid)} line(s), "
                          f"{width(text)} px\n        \"{text}\"\n        shows: \"{' / '.join(laid[:room])}\"")
    print(f"  {count} line(s) laid out in {sum(len(t) for _, _, t in WINDOWS)} pane(s); {bad} do not fit")
    bad += past_the_paper()
    bad += overlapping()
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
