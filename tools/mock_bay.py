"""The Caravan Post's bay as a layout picture: python tools/mock_bay.py [out.png]

Load page and Road page drawn from caravanbay.xml (mockwindow.py), with the longest lines the
panes are meant to hold, so that anything that would spill, or sit off the paper, shows. Not a
game capture.
"""
import os
import sys

import check_fit as cf
import mockwindow as mw

fill = cf.fill


def load_page(empty=False):
    texts = {
        "status": (fill("gui.caravan.status", 3, cf.stacks(9), cf.guards(6)), "black"),
        "dest": (fill("gui.caravan.dest_ally", "Millbrook"), "black"),
        "destinfo": (fill("gui.caravan.dest_info", 400, 3), "dark_gray"),
        "loadinfo": (fill("gui.caravan.loaded", 44, cf.items(96), "Millbrook"), "black"),
        "birdinfo": (fill("bird.no.too_much", cf.items(160), cf.stacks(3), cf.items(16), cf.stacks(2)), "dark_gray"),
        "escort": (fill("gui.caravan.escort_short", 6, 4), "black"),
        "why": (fill("gui.caravan.part", 44, cf.items(96)), "black"),
    }
    if empty:
        texts["loadinfo"] = ("", "dark_gray")
        texts["escort"] = (fill("gui.caravan.escort_none", 4), "black")
        texts["birdinfo"] = ("", "dark_gray")
        texts["why"] = (fill("gui.caravan.load_first"), "dark_gray")
    lists = {
        "manifest": [
            {"icon": "iron_ingot", "what": ("64 Iron Ingot", "black"), "have": (fill("gui.caravan.here"), "dark_green"),
             "less": "-", "more": "+"},
            {"icon": "bread", "what": ("32 Bread", "black"), "have": (fill("gui.caravan.coming", 12, 32), "dark_gray"),
             "less": "-", "more": "+"},
            {"icon": "oak_planks", "what": ("16 Oak Planks", "black"), "have": (fill("gui.caravan.line_help", 6, 16, 16), "dark_blue")},
        ],
        "items": [
            {"icon": "bread", "name": ("Bread", "black"), "load": "Load"},
            {"icon": "cooked_beef", "name": ("Cooked Beef", "black"), "load": "Load"},
        ],
    }
    if empty:
        lists["manifest"] = []
    buttons = {"send": (fill("gui.caravan.send"), False), "sendbird": (fill("gui.caravan.send_bird"), False)}
    return mw.draw("caravanbay.xml", page="loadpage", texts=texts, lists=lists, buttons=buttons,
                   inputs={"search": "bre"}, hide=("roadpage",))


def road_page():
    texts = {
        "status": (fill("gui.caravan.status", 3, cf.stacks(9), cf.guards(6)), "black"),
        "porch": (fill("gui.caravan.porch", cf.items(20)), "dark_red"),
    }
    lists = {
        "carters": [
            {"who": ("Gwendolyn Whitfield", "black"), "doing": (fill("caravan.status.escort", "Millbrook"), "dark_blue")},
            {"who": ("Edmund Hale", "black"), "doing": (fill("caravan.status.axles"), "dark_green")},
        ],
        "trips": [
            {"where": (fill("gui.caravan.trip.out", "Millbrook", 3), "black"),
             "how": (fill("gui.caravan.trip.load", cf.guards(2), cf.items(90)), "dark_gray")},
            {"where": (fill("gui.caravan.bird.incoming", "pigeon", "Farrow", 20), "black"),
             "how": (fill("gui.caravan.bird.load", cf.items(12)), "dark_gray")},
            {"where": (fill("gui.caravan.trip.arrived", "Ashgrove"), "black"),
             "how": (fill("gui.caravan.trip.load_robbed", "no escort", cf.items(20), 8, cf.items(20)), "dark_red")},
            {"where": (fill("gui.caravan.trip.back", "Millbrook", 6), "black"),
             "how": (fill("gui.caravan.trip.load", cf.guards(10), cf.items(128)), "dark_gray")},
        ],
    }
    return mw.draw("caravanbay.xml", page="roadpage", texts=texts, lists=lists,
                   buttons={"pageroad": (fill("gui.caravan.page_road"), False)}, hide=("loadpage",))


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "bay.png"
    mw.sheet([("Load page", load_page()), ("Load, nothing loaded", load_page(True)), ("Road page", road_page())],
             "Caravan Post, the bay - layout mock from caravanbay.xml (not a game capture)", out)
    print("wrote", os.path.abspath(out))
