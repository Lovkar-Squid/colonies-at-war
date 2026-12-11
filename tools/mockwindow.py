"""Draws a window layout the way BlockUI would, from the .xml, with the game's own textures and font.

Not a game capture - nobody has run a client on these windows - but everything is taken from the
files that decide the picture: the layout (positions, sizes, text scales, wrap), the lang file, the
vanilla font's bitmap (glyph shapes and advances), MineColonies' paper and button textures drawn
stretched to the pane's size, and a text pane's word wrap and line count by the rules check_fit.py
uses. What a list shows is whatever sample rows the caller gives, since the real rows come from a
colony.

    import mockwindow
    img = mockwindow.draw("caravanbay.xml", page="loadpage", texts={...}, lists={...})

Needs PIL and WAR_LIBS (the client jars), like check_fit.py.
"""
import glob
import io
import json
import os
import pathlib
import xml.etree.ElementTree as ET
import zipfile

from PIL import Image, ImageDraw

import check_fit as cf

ROOT = cf.ROOT
GUI = cf.GUI
LANG = cf.LANG
ZOOM = 4

COLORS = {
    "black": (0, 0, 0), "dark_gray": (85, 85, 85), "gray": (170, 170, 170), "dark_green": (0, 170, 0),
    "dark_red": (170, 0, 0), "dark_blue": (0, 0, 170), "red": (255, 85, 85), "white": (255, 255, 255),
}

_JARS = None


def _jars():
    global _JARS
    if _JARS is None:
        _JARS = [zipfile.ZipFile(j) for j in sorted(glob.glob(os.path.join(cf.LIBS, "*.jar")))]
    return _JARS


def asset(path):
    """The bytes of an asset from whichever client jar has it."""
    for z in _jars():
        if path in z.namelist():
            return z.read(path)
    raise FileNotFoundError(path)


def texture(res):
    """A "namespace:textures/..." resource as an RGBA image."""
    ns, path = res.split(":")
    return Image.open(io.BytesIO(asset(f"assets/{ns}/{path}"))).convert("RGBA")


_GLYPHS = None


def glyphs():
    """char -> (cell image, ink width, advance) from the vanilla default font's bitmaps."""
    global _GLYPHS
    if _GLYPHS is not None:
        return _GLYPHS
    out = {}
    for p in json.loads(asset("assets/minecraft/font/include/default.json"))["providers"]:
        if p["type"] != "bitmap":
            continue
        ns, path = p["file"].split(":")
        img = Image.open(io.BytesIO(asset(f"assets/{ns}/textures/{path}"))).convert("RGBA")
        rows = p["chars"]
        cw, ch = img.width // len(rows[0]), img.height // len(rows)
        scale = p.get("height", 8) / ch
        px = img.load()
        for r, row in enumerate(rows):
            for c, cp in enumerate(row):
                if cp == "\u0000" or cp in out:
                    continue
                w = next((x + 1 for x in range(cw - 1, -1, -1) if any(px[c * cw + x, r * ch + y][3] for y in range(ch))), 0)
                out[cp] = (img.crop((c * cw, r * ch, (c + 1) * cw, (r + 1) * ch)), w, int(0.5 + w * scale) + 1, scale)
    _GLYPHS = out
    return out


def text_at(img, x, y, text, scale, color, zoom=ZOOM):
    """One line of text, its top-left at window pixel (x, y), scaled and zoomed, nearest-neighbour like the game."""
    gl = glyphs()
    cx = x
    for ch in text:
        g = gl.get(ch)
        if g is None:
            cx += cf.ADVANCE.get(ch, 4) * scale
            continue
        cell, w, adv, gs = g
        adv = cf.ADVANCE.get(ch, adv)
        if w:
            piece = cell.crop((0, 0, w, cell.height))
            size = (max(1, round(piece.width * gs * scale * zoom)), max(1, round(piece.height * gs * scale * zoom)))
            piece = piece.resize(size, Image.NEAREST)
            tinted = Image.new("RGBA", piece.size, color + (255,))
            tinted.putalpha(piece.getchannel("A"))
            img.alpha_composite(tinted, (round(cx * zoom), round(y * zoom)))
        cx += adv * scale
    return cx


def _width(text):
    return cf.width(text)


def lang(label):
    """A "$(key)" label as the lang file says it, or the label as written."""
    if label and label.startswith("$(") and label.endswith(")"):
        return LANG.get(label[2:-1], label[2:-1])
    return label or ""


def draw_text_pane(img, ax, ay, w, h, scale, text, color, wrap, align):
    """BlockUI's text pane: wrapped to the pane's width, cut to the lines its height holds (one when it does not wrap)."""
    limit = int(w / scale)
    laid = cf.lines(text, limit)
    room = (int(h / scale) + 1) // 9 if wrap else 1
    laid = laid[:room]
    total = 9 * scale * len(laid) if align == "MIDDLE" else 0
    for i, line in enumerate(laid):
        lw = _width(line) * scale
        x = ax + (w - lw) / 2 if align == "MIDDLE" else ax
        y = ay + (h - total) / 2 + i * 9 * scale if align == "MIDDLE" else ay + i * 9 * scale
        text_at(img, x, y, line, scale, color)


def draw_button(img, ax, ay, w, h, source, disabled_src, label, scale, enabled=True, color=COLORS["black"]):
    src = source if enabled or not disabled_src else disabled_src
    if src:
        tex = texture(src).resize((w * ZOOM, h * ZOOM), Image.NEAREST)
        img.alpha_composite(tex, (ax * ZOOM, ay * ZOOM))
    if label:
        lw = _width(label) * scale
        text_at(img, ax + (w - lw) / 2, ay + (h - 8 * scale) / 2, label, scale, color if enabled else COLORS["dark_gray"])


def item_icon(img, ax, ay, name):
    folder = "item"
    try:
        tex = texture(f"minecraft:textures/{folder}/{name}.png")
    except FileNotFoundError:
        tex = texture(f"minecraft:textures/block/{name}.png")
    tex = tex.crop((0, 0, tex.width, tex.width)).resize((16 * ZOOM, 16 * ZOOM), Image.NEAREST)
    img.alpha_composite(tex, (ax * ZOOM, ay * ZOOM))


def draw(layout, page=None, texts=None, lists=None, buttons=None, inputs=None, hide=()):
    wraps = cf.wrapped_in_code(WINDOW_OF[layout]) if layout in WINDOW_OF else set()
    """Draw layout (a file in gui/) with one page (the id of a top-level view) showing.

    texts   id -> (text, colour name)       for text panes not in a list
    lists   id -> [row, ...] where a row is {pane id: (text, colour)} / {"icon": item, button id: label or (label, enabled)}
    buttons id -> (label, enabled)           to override a button's label or grey it
    inputs  id -> text typed in
    hide    ids of panes not drawn
    """
    texts, lists, buttons, inputs = texts or {}, lists or {}, buttons or {}, inputs or {}
    root = ET.parse(GUI / layout).getroot()
    w, h = (int(v) for v in root.attrib["size"].split())
    img = Image.new("RGBA", (w * ZOOM, h * ZOOM), (0, 0, 0, 0))

    def pane(el, ox, oy):
        for c in el:
            ident = c.attrib.get("id")
            if ident in hide:
                continue
            x, y = (int(v) for v in c.attrib.get("pos", "0 0").split())
            ax, ay = ox + x, oy + y
            sz = c.attrib.get("size")
            cw, ch = (int(v) for v in sz.split()) if sz and "%" not in sz else (0, 0)
            scale = float(c.attrib.get("textscale", "1"))
            if c.tag == "image":
                tex = texture(c.attrib["source"]).resize((cw * ZOOM, ch * ZOOM), Image.NEAREST)
                img.alpha_composite(tex, (ax * ZOOM, ay * ZOOM))
            elif c.tag == "view":
                if ident is None or page is None or ident == page or ident not in PAGES.get(layout, ()):
                    pane(c, ax, ay)
            elif c.tag == "text":
                if ident in texts:
                    text, colour = texts[ident]
                else:
                    text, colour = lang(c.attrib.get("label")), "black"
                if text:
                    draw_text_pane(img, ax, ay, cw, ch, scale, text, COLORS[colour],
                                   c.attrib.get("wrap") == "true" or ident in wraps, c.attrib.get("textalign"))
            elif c.tag == "button":
                label, enabled = buttons.get(ident, (lang(c.attrib.get("label")), True))
                draw_button(img, ax, ay, cw, ch, c.attrib.get("source"), c.attrib.get("disabled"), label, scale, enabled)
            elif c.tag == "input":
                d = ImageDraw.Draw(img)
                d.rectangle((ax * ZOOM, ay * ZOOM, (ax + cw) * ZOOM - 1, (ay + ch) * ZOOM - 1), fill=(60, 50, 40, 255),
                            outline=(20, 15, 10, 255))
                typed = inputs.get(ident, "")
                if typed:
                    text_at(img, ax + 3, ay + (ch - 8) / 2, typed, 1.0, COLORS["white"])
            elif c.tag == "list":
                box = c.find("box")
                rh = int(box.attrib["size"].split()[1])
                rows = lists.get(ident, [])
                if not rows:
                    text_at(img, ax + 2, ay + 2, lang(c.attrib.get("emptytext")), 1.0, COLORS["black"])
                for i, row in enumerate(rows):
                    ry = ay + i * rh
                    if ry + rh > ay + ch + 0.5:
                        break
                    for cc in box:
                        cid = cc.attrib.get("id")
                        cx, cy = (int(v) for v in cc.attrib.get("pos", "0 0").split())
                        csz = cc.attrib.get("size", "0 0").split()
                        ccw, cch = int(csz[0]), int(csz[1])
                        cscale = float(cc.attrib.get("textscale", "1"))
                        if cc.tag == "itemicon" and "icon" in row:
                            item_icon(img, ax + cx, ry + cy, row["icon"])
                        elif cc.tag == "text" and cid in row:
                            text, colour = row[cid]
                            draw_text_pane(img, ax + cx, ry + cy, ccw, cch, cscale, text, COLORS[colour],
                                           cc.attrib.get("wrap") == "true", cc.attrib.get("textalign"))
                        elif cc.tag == "button" and cid in row:
                            label = row[cid]
                            label, enabled = label if isinstance(label, tuple) else (label, True)
                            draw_button(img, ax + cx, ry + cy, ccw, cch, cc.attrib.get("source"), cc.attrib.get("disabled"),
                                        label, cscale, enabled)
    pane(root, 0, 0)
    strip(img)
    return img


def strip(img):
    """The building window's tab strip, drawn over the paper as the game does: the tabs reach x 13 of the window, from
    y 12 to y 176 (measured in the 0.4.0 in-game test; cf.TAB_STRIP_RIGHT). It is a band of brown with a line at
    the free paper's left edge, so that a pane drawn under it shows up."""
    band = Image.new("RGBA", (cf.TAB_STRIP_RIGHT * ZOOM, 164 * ZOOM), (120, 80, 40, 90))
    img.alpha_composite(band, (0, 12 * ZOOM))
    d = ImageDraw.Draw(img)
    d.line((cf.FREE_LEFT * ZOOM, 12 * ZOOM, cf.FREE_LEFT * ZOOM, 176 * ZOOM), fill=(200, 40, 40, 255), width=1)


WINDOW_OF = {layout: window for layout, window, _ in cf.WINDOWS}

# which top-level views of a layout are pages (only one is drawn at a time)
PAGES = {
    "caravanbay.xml": ("loadpage", "roadpage"),
    "allies.xml": ("coloniespage", "letterspage"),
    "market.xml": ("builderspage", "dealspage", "proposepage"),
}


def sheet(captions_and_images, title, path):
    """Dark sheet with a title, each image under its caption, side by side; saved as PNG."""
    pad = 40
    heads = 44
    foot = 34
    wmax = max(sum(i.width for _, i in captions_and_images) + pad * (len(captions_and_images) + 1),
               int(sum(cf.ADVANCE.get(c, 6) for c in title) * 1.5 * ZOOM) + 2 * pad)
    hmax = max(i.height for _, i in captions_and_images) + heads + foot + pad
    out = Image.new("RGBA", (wmax, hmax), (45, 45, 52, 255))
    text_at(out, pad / ZOOM, 10 / ZOOM * 1.5, title, 1.5, COLORS["white"])
    x = pad
    for caption, im in captions_and_images:
        out.alpha_composite(im, (x, heads + pad // 2))
        text_at(out, x / ZOOM, (heads + pad // 2 + im.height + 10) / ZOOM, caption, 1.5, COLORS["white"])
        x += im.width + pad
    out.convert("RGB").save(path)
    return out
