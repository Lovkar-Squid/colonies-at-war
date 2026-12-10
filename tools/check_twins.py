"""Does every window button have a command that does the same thing?

In-game tests cannot click a window: a synthetic click never reaches the game once the pointer is
grabbed. So every verb a window can send has a twin a test (or a player, or an operator) can type,
and tools/twins.json says which. This checks the two against each other and against the source:

  * every verb - a `public static final String` in src/**/network/*Message.java - has a row in
    twins.json under "twins", with one or more command paths. There is no way to excuse a verb:
    the ground rule is that every GUI action has a command twin, so an "exempt" section (or any
    other way of listing a verb without a command) fails the check;
  * no row names a verb that does not exist any more;
  * every command path in a row is registered: its literal words, in order, are a path in the
    brigadier tree built in WarCommands.java or CaravanCommands.java. Arguments (<colony>) and
    optional parts ([guards]) are not literals and are skipped.

The tree is read from the Java, not from a running game: a `Commands.literal("x")` is a child of
the nearest literal or argument it is nested inside, by parenthesis depth, which is how the
builder chains are written.

  python tools/check_twins.py [repo]
"""
import json
import pathlib
import re
import sys

COMMAND_FILES = ("WarCommands.java", "CaravanCommands.java")
VERB = re.compile(r'public\s+static\s+final\s+String\s+([A-Z][A-Z0-9_]*)\s*=\s*"[^"]*"\s*;')
NODE = re.compile(r'Commands\.(literal|argument)\(\s*"([^"]+)"')


def strip(text):
    """The Java with comments and string contents blanked, so parentheses can be counted.
    String literals keep their length and their quotes, so positions still line up."""
    out = []
    i = 0
    n = len(text)
    while i < n:
        c = text[i]
        if text.startswith("//", i):
            j = text.find("\n", i)
            j = n if j < 0 else j
            out.append(" " * (j - i))
            i = j
        elif text.startswith("/*", i):
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            out.append(re.sub(r"[^\n]", " ", text[i:j]))
            i = j
        elif c == '"':
            j = i + 1
            while j < n and text[j] != '"':
                j += 2 if text[j] == "\\" else 1
            out.append('"' + " " * (j - i - 1) + '"')
            i = j + 1
        elif c == "'":
            j = i + 1
            while j < n and text[j] != "'":
                j += 2 if text[j] == "\\" else 1
            out.append("'" + " " * (j - i - 1) + "'")
            i = j + 1
        else:
            out.append(c)
            i += 1
    return "".join(out)


def paths(java):
    """Every registered path, as a tuple of its literal words, e.g. ('caravan', 'ally', 'offer')."""
    text = java.read_text(encoding="utf-8")
    bare = strip(text)
    depth_at = []
    depth = 0
    for ch in bare:
        depth_at.append(depth)
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
    found = set()
    stack = []          # (depth, kind, name)
    for m in NODE.finditer(text):
        if bare[m.start():m.start() + 9] != "Commands.":
            continue    # inside a comment or a string
        d = depth_at[m.start()]
        while stack and stack[-1][0] >= d:
            stack.pop()
        stack.append((d, m.group(1), m.group(2)))
        found.add(tuple(name for _, kind, name in stack if kind == "literal"))
    return found


def literals(path):
    """'/war march at <x> <z> [guards]' -> ('war', 'march', 'at')."""
    words = path.strip().lstrip("/").split()
    return tuple(w for w in words if not (w.startswith("<") or w.startswith("[")))


def check(repo):
    repo = pathlib.Path(repo)
    bad = 0
    table = repo / "tools" / "twins.json"
    if not table.exists():
        print(f"  !! {table} is missing")
        return 1
    rows = json.loads(table.read_text(encoding="utf-8"))
    twins = rows.get("twins", {})
    for key in sorted(set(rows) - {"_about", "twins", "views"}):
        bad += 1
        print(f"  !! twins.json has a '{key}' section; every verb needs a command twin under 'twins'")

    verbs = set()
    for java in sorted(repo.rglob("src/**/network/*Message.java")):
        for name in VERB.findall(java.read_text(encoding="utf-8")):
            verbs.add(f"{java.stem}.{name}")

    registered = set()
    for name in COMMAND_FILES:
        for java in repo.rglob(f"src/**/{name}"):
            registered |= paths(java)
    if not registered:
        print("  !! found no command tree in " + " or ".join(COMMAND_FILES))
        return 1

    for verb in sorted(verbs):
        if verb in twins:
            continue
        bad += 1
        print(f"  !! {verb} has no row in twins.json - add its command twin")
    for verb in sorted(twins):
        if verb not in verbs:
            bad += 1
            print(f"  !! twins.json names {verb}, which no network/*Message.java declares")
    for verb, cmds in sorted(twins.items()):
        if isinstance(cmds, str):
            cmds = [cmds]
        if not cmds:
            bad += 1
            print(f"  !! {verb} has an empty row")
        for cmd in cmds:
            if literals(cmd) not in registered:
                bad += 1
                print(f"  !! {verb}: '{cmd}' is not registered in {' / '.join(COMMAND_FILES)}")
    for cmd in sorted(rows.get("views", {})):
        if literals(cmd) not in registered:
            bad += 1
            print(f"  !! view command '{cmd}' is not registered")
    print(f"  {repo.name}: {len(verbs)} verb(s), {len(twins)} with a twin, "
          f"{len(registered)} command path(s) registered")
    return bad


if __name__ == "__main__":
    here = pathlib.Path.cwd()
    default = here if (here / "src").is_dir() else pathlib.Path(__file__).resolve().parent.parent
    print("twins:")
    bad = sum(check(r) for r in (sys.argv[1:] or [default]))
    print("  every window verb has a command twin" if bad == 0 else f"  {bad} problem(s)")
    sys.exit(1 if bad else 0)
