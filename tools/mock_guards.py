"""The Caravan Post's Guards tab as layout pictures:
python tools/mock_guards.py [out.png]   - drawn from caravanguards.xml by mockwindow.py, filled the way
CaravanGuardsWindow fills it (the same lang keys, colours and button rules). Not a game capture.

Three views: a level-2 post that is full (its Assign buttons grey), a level-3 post with nobody assigned (the
War Room lends), and a post lowered below its count (nobody sent away, no new guard).
"""
import os
import sys

import check_fit as cf
import mockwindow as mw

fill = cf.fill

HOME, CARAVAN, WOUNDED, AWAY = "home", "caravan", "wounded", "away"
COLOUR = {HOME: "dark_gray", CARAVAN: "dark_blue", WOUNDED: "dark_red", AWAY: "dark_gray"}


def row(name, job, hut, level, state, here=False, elsewhere=False, room=True):
    """One guard's row, as CaravanGuardsWindow.fill writes it."""
    words = fill("gui.guards.state." + state)
    if elsewhere and not here:
        words = fill("gui.guards.state_elsewhere", words)
    label = fill("gui.guards.unassign") if here else fill("gui.guards.move") if elsewhere else fill("gui.guards.assign")
    return {"name": (name, "dark_green" if here else "black"),
            "what": (fill("gui.guards.what", job, hut, level), "dark_gray"),
            "state": (words, COLOUR[state]),
            "act": (label, here or room)}


def view(level, slots, guards, lent=0):
    assigned = sum(1 for g in guards if g["name"][1] == "dark_green")
    status = (fill("gui.guards.status", assigned, slots, level), "dark_red" if assigned > slots else "black")
    if assigned > slots:
        note = (fill("gui.guards.over", assigned, slots), "dark_red")
    elif assigned == 0:
        note = (fill("gui.guards.none", lent, slots), "dark_gray")
    else:
        note = (fill("gui.guards.hint"), "dark_gray")
    return mw.draw("caravanguards.xml", texts={"status": status, "note": note}, lists={"guards": guards})


def full():
    room = False
    return view(2, 2, [
        row("Isaac Cripps", "Knight", "Guard Tower", 1, CARAVAN, here=True, room=room),
        row("Cameron LaClair", "Ranger", "Guard Tower", 2, HOME, here=True, room=room),
        row("Katie Cushing", "Knight", "War Room", 2, HOME, room=room),
        row("Sean Bathurst", "Ranger", "Barracks Tower", 3, WOUNDED, room=room),
        row("Tatiana Chester", "Knight", "War Room", 2, HOME, elsewhere=True, room=room),
        row("Gunner Annesley", "Druid", "Guard Tower", 1, AWAY, room=room),
    ])


def none_assigned():
    return view(3, 4, [
        row("Katie Cushing", "Knight", "War Room", 2, HOME),
        row("Gunner Annesley", "Ranger", "War Room", 2, HOME),
        row("Isaac Cripps", "Knight", "Guard Tower", 1, HOME),
        row("Tatiana Chester", "Knight", "War Room", 2, HOME, elsewhere=True),
        row("Sean Bathurst", "Ranger", "Barracks Tower", 3, CARAVAN, elsewhere=True),
    ], lent=2)


def lowered():
    return view(1, 1, [
        row("Isaac Cripps", "Knight", "Guard Tower", 1, HOME, here=True, room=False),
        row("Cameron LaClair", "Ranger", "Guard Tower", 2, HOME, here=True, room=False),
        row("Katie Cushing", "Knight", "War Room", 2, HOME, room=False),
    ])


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "guards.png"
    mw.sheet([("Level 2, full", full()), ("Level 3, none assigned", none_assigned()), ("Lowered to level 1", lowered())],
             "Caravan Post, Guards tab - layout mock from caravanguards.xml (not a game capture)", out)
    print("wrote", os.path.abspath(out))
