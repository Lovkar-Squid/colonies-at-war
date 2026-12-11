"""The Allies tab (Colonies and Letters pages) and the Market tab (Propose page, Ask mode) as layout pictures:
python tools/mock_tabs.py [out.png]   - drawn from allies.xml and market.xml by mockwindow.py, with the
longest lines the panes are meant to hold. Not a game capture.

The letters are stored the way the server stores them (a lang key and its arguments, a keyed word such as a
bird's kind or a deal joined by the same separator as Terms.reason) and read the way the window reads them
(Letters.text: a keyed argument is translated with its own words), so the picture shows what the page shows.
"""
import os
import sys

import check_fit as cf
import mockwindow as mw

fill = cf.fill
SEP = "\x1f"


def reason(key, *args):
    """A keyed word as Terms.reason stores it: the full key, then each argument after the separator."""
    return cf.P + key + "".join(SEP + str(a) for a in args)


def word(arg):
    """One stored argument as Letters.word reads it: a key of ours with its words translated, other text as it is."""
    arg = str(arg)
    parts = arg.split(SEP)
    key = parts[0]
    if not key.startswith(cf.P) or " " in key:
        return arg
    return fill(key[len(cf.P):], *parts[1:])


def letter(key, *args):
    """A letter as the Letters page reads it."""
    return fill(key, *[word(a) for a in args])


def allies():
    rows = [
        {"name": ("Millbrook", "black"),
         "state": (fill("gui.allies.state", fill("gui.allies.word.allied"), 52, 400), "dark_green"),
         "detail": (fill("gui.allies.allied_terms"), "dark_green"),
         "road": (fill("gui.allies.road_out_one", 1, cf.items(32), 3) + "; " + fill("gui.allies.road_loading", 1)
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
         "road": (fill("gui.allies.road_in", 2, cf.items(40), 5), "black"),
         "b1": "Accept", "b2": "Refuse"},
    ]
    texts = {"status": (fill("gui.allies.status_offers", 1, 1), "dark_blue")}
    return mw.draw("allies.xml", page="coloniespage", texts=texts, lists={"colonies": rows},
                   buttons={"pagecolonies": (fill("gui.allies.page_colonies"), False),
                            "pageletters": (fill("gui.allies.page_letters_new", 3), True)}, hide=("letterspage",))


def when(minutes, sender, unread):
    """The small line over a letter, as AlliesWindow.fillLetter writes it."""
    ago = (fill("gui.allies.just_now") if minutes < 1 else fill("gui.allies.minutes_ago", minutes) if minutes < 120
           else fill("gui.allies.hours_ago", minutes // 60))
    line = (fill("gui.allies.new") + " " if unread else "") + (fill("gui.allies.from", ago, sender) if sender else ago)
    return line, "dark_blue" if unread else "dark_gray"


def letters_page():
    # newest first, three unread; each with the keyed word the verify pass found printed raw on this page
    rows = [
        {"when": when(0, "Millbrook", True),
         "line": (letter("bird.letter.delivered", "Millbrook", "24 Bread", reason("bird.pigeon")), "black")},
        {"when": when(12, "Millbrook", True),
         "line": (letter("market.letter.trade_no_post", "Millbrook", reason("market.deal", "8 Iron Ingot", "8 Bread"),
                         "Millbrook"), "black")},
        {"when": when(41, "", True),
         "line": (letter("market.letter.help_sent", "20 Oak Planks", "Tamsin Reed",
                         reason("market.and", "Millbrook", "Farrow")), "black")},
        {"when": when(190, "Farrow", False),
         "line": (letter("ally.letter.notice", "Farrow", 46), "dark_red")},
    ]
    texts = {"status": (fill("gui.allies.status_offers", 1, 1), "dark_blue"),
             "unreadinfo": (fill("gui.allies.unread", 3), "dark_blue")}
    return mw.draw("allies.xml", page="letterspage", texts=texts, lists={"letters": rows},
                   buttons={"pagecolonies": (fill("gui.allies.page_colonies"), True),
                            "pageletters": (fill("gui.allies.page_letters_new", 3), False)})


def market_ask():
    # in Ask mode the window hides every row's Give button (MarketWindow.fillShelf): only Want is drawn
    texts = {"status": (fill("gui.market.status_waiting", 2, 3, 1), "black"),
             "pickhint": (fill("gui.market.pick_hint_ask"), "black"),
             "ally": ("Millbrook", "black"),
             "wantname": ("Cooked Chicken", "black"),
             "why": (fill("gui.market.ready_ask", 64, "Cooked Chicken", "Millbrook"), "dark_green")}
    lists = {"items": [{"icon": "bread", "name": ("Bread", "black"), "pickwant": "Want"},
                       {"icon": "cooked_chicken", "name": ("Cooked Chicken", "black"), "pickwant": "Want"},
                       {"icon": "apple", "name": ("Apple", "black"), "pickwant": "Want"}]}
    return mw.draw("market.xml", page="proposepage", texts=texts, lists=lists, inputs={"wantcount": "64", "search": ""},
                   buttons={"pagepropose": (fill("gui.market.page_propose"), False), "modeask": (fill("gui.market.mode_ask"), False),
                            "propose": (fill("gui.market.ask_button"), True)},
                   hide=("giverow", "builderspage", "dealspage"))


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "tabs.png"
    mw.sheet([("Allies - Colonies", allies()), ("Allies - Letters", letters_page()), ("Market - Propose, Ask mode", market_ask())],
             "Caravan Post, Allies and Market tabs - layout mock from allies.xml and market.xml (not a game capture)", out)
    print("wrote", os.path.abspath(out))
