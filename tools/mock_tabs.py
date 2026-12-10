"""The Allies tab (Colonies page) and the Market tab (Propose page, Ask mode) as layout pictures:
python tools/mock_tabs.py [out.png]   - drawn from allies.xml and market.xml by mockwindow.py, with the
longest lines the panes are meant to hold. Not a game capture.
"""
import os
import sys

import check_fit as cf
import mockwindow as mw

fill = cf.fill


def allies():
    rows = [
        {"name": ("Millbrook", "black"),
         "state": (fill("gui.allies.state", fill("gui.allies.word.allied"), 52, 400), "dark_green"),
         "detail": (fill("gui.allies.allied_terms"), "dark_green"),
         "road": (fill("gui.allies.road_out_one", 1, 32, 3) + "; " + fill("gui.allies.road_loading", 1)
                  + fill("gui.allies.deals", 3), "black"),
         "b1": "Leave"},
        {"name": ("Ashgrove", "black"),
         "state": (fill("gui.allies.state", fill("gui.allies.word.peace"), -100, 4000), "dark_gray"),
         "detail": (fill("ally.no.cooldown", "Ashgrove", 12), "dark_gray"),
         "road": (fill("gui.allies.road_none"), "dark_gray"),
         "b1": ("Offer", False)},
        {"name": ("Farrow", "black"),
         "state": (fill("gui.allies.state", fill("gui.allies.word.warm"), 35, 1200), "dark_blue"),
         "detail": (fill("gui.allies.offer_theirs", 41), "dark_blue"),
         "road": (fill("gui.allies.road_in", 2, 40, 5), "black"),
         "b1": "Accept", "b2": "Refuse"},
    ]
    texts = {"status": (fill("gui.allies.status_offers", 1, 1), "dark_blue")}
    return mw.draw("allies.xml", page="coloniespage", texts=texts, lists={"colonies": rows},
                   buttons={"pagecolonies": (fill("gui.allies.page_colonies"), False),
                            "pageletters": (fill("gui.allies.page_letters_new", 3), True)}, hide=("letterspage",))


def market_ask():
    texts = {"status": (fill("gui.market.status_waiting", 2, 3, 1), "black"),
             "pickhint": (fill("gui.market.pick_hint_ask"), "black"),
             "ally": ("Millbrook", "black"),
             "wantname": ("Cooked Chicken", "black"),
             "why": (fill("gui.market.ready_ask", 64, "Cooked Chicken", "Millbrook"), "dark_green")}
    lists = {"items": [{"icon": "bread", "name": ("Bread", "black"), "pickgive": "Give", "pickwant": "Want"},
                       {"icon": "cooked_chicken", "name": ("Cooked Chicken", "black"), "pickgive": "Give", "pickwant": "Want"},
                       {"icon": "apple", "name": ("Apple", "black"), "pickgive": "Give", "pickwant": "Want"}]}
    return mw.draw("market.xml", page="proposepage", texts=texts, lists=lists, inputs={"wantcount": "64", "search": ""},
                   buttons={"pagepropose": (fill("gui.market.page_propose"), False), "modeask": (fill("gui.market.mode_ask"), False),
                            "propose": (fill("gui.market.ask_button"), True)},
                   hide=("giverow", "builderspage", "dealspage"))


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "tabs.png"
    mw.sheet([("Allies - Colonies", allies()), ("Market - Propose, Ask mode", market_ask())],
             "Caravan Post, Allies and Market tabs - layout mock from allies.xml and market.xml (not a game capture)", out)
    print("wrote", os.path.abspath(out))
