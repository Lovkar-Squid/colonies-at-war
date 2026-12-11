"""The windows the second in-game test's fixes touched, as layout pictures: python tools/mock_fix2.py [out.png]

Market -> Deals (long colony names: the whole title, "#id" included), the Loft (the eagle's wide icon and its
label), the War Table (Recall and Ransom apart) and the Walls tab with no wall. Drawn from the .xml files by
mockwindow.py with the longest lines the panes are meant to hold. Not a game capture.
"""
import os
import sys

import check_fit as cf
import mockwindow as mw

fill = cf.fill
LONG = "Oakford-on-the-Marsh"


def deals():
    lists = {"deals": [
        {"icon": "bread", "title": (fill("gui.market.trade_title", 12, LONG), "black"),
         "what": ("32 Bread for 32 Iron Ingot", "black"), "state": (fill("market.state.on_road"), "dark_gray"),
         "yes": "Accept", "no": "Refuse"},
        {"icon": "iron_ingot", "title": (fill("gui.market.ask_title_in", 7, LONG), "black"),
         "what": ("64 Iron Ingot", "black"), "state": (fill("market.state.coming", "Grafton"), "dark_gray"),
         "yes": "Send", "no": "Refuse"},
        {"icon": "oak_planks", "title": (fill("gui.market.ask_title_out", 8, "Grafton"), "black"),
         "what": ("16 Oak Planks", "black"), "state": (fill("market.state.on_road"), "dark_gray"),
         "no": "Cancel"},
    ]}
    return mw.draw("market.xml", page="dealspage", texts={"status": (fill("gui.market.status", 3, 2), "black")}, lists=lists,
                   buttons={"pagedeals": (fill("gui.market.page_deals"), False)},
                   hide=("builderspage", "proposepage"))


def loft():
    texts = {
        "status": (fill("gui.loft.status", 5), "black"),
        "pigeons": (fill("gui.loft.pigeons", 3, 3), "black"),
        "pigeonnote": (fill("gui.loft.pigeon_note", cf.items(16)), "dark_gray"),
        "eagles": (fill("gui.loft.eagles", 2, 2), "black"),
        "eaglenote": (fill("gui.loft.eagle_note", 2), "dark_gray"),
    }
    # the eagle's model is drawn wider than its 16 x 16 box: the sample icon is drawn 24 wide, centred on the box
    return mw.draw("loft.xml", texts=texts, lists={"away": []})


def wartable():
    texts = {"state": (fill("gui.wartable.state.warm"), "black")}
    lists = {"targets": [
        {"who": ("Millbrook", "black"), "detail": ("warm - an alliance may be offered", "dark_gray"),
         "march": "March", "deal": "Peace"},
    ], "log": [{"line": ("Oakford offered Millbrook an alliance", "black")}]}
    return mw.draw("wartable.xml", texts=texts, lists=lists)


def walls():
    texts = {"score": (fill("gui.walls.score_none", 13), "dark_gray")}
    return mw.draw("walls.xml", texts=texts, lists={"pieces": []})


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "fix2.png"
    mw.sheet([("Market - Deals", deals()), ("Loft", loft()), ("War Table", wartable()), ("Walls, no wall", walls())],
             "Windows changed by the second round of fixes - layout mock (not a game capture)", out)
    print("wrote", os.path.abspath(out))
