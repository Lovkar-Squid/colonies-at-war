#!/usr/bin/env bash
# Renders the Mantle wagon (style 3) from the production models and sprites, see render_mantle.py:
#   bash tools/render/render_mantle.sh [what, default "levels night gif"]
#     levels -> docs/renders/wagon-mantle-level2..5.png (by day, still) and wagon-mantle-sheet.png
#     night  -> docs/renders/wagon-mantle-night.png (level 5 at night, mid-reach, eyes on a screen, particles)
#     gif    -> docs/renders/wagon-mantle.gif (level 5 at night: 6 seconds of motion and the three particles)
# Environment: OUT=<dir> (default docs/renders), FRAMES (gif, default 60), STEP (ticks a frame, default 2).
# One Blender at a time: it takes the lock the designers share (mkdir D:/Claude/caw-040/wagon-design/render.lock) and gives it back.
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HERE="$REPO/tools/render"
WHAT="${*:-levels night gif}"
OUT="${OUT:-$REPO/docs/renders}"
LOCK="D:/Claude/caw-040/wagon-design/render.lock"
BLENDER="C:/Program Files/Blender Foundation/Blender 5.1/blender.exe"
# scratch outside the repo, reused by every run
WORK="D:/Claude/caw-040/render/out/mantle-work"
mkdir -p "$OUT" "$WORK/f"
n=0
until mkdir "$LOCK" 2>/dev/null; do
  n=$((n+1)); [ $n -gt 80 ] && { echo "lock timeout"; exit 1; }
  sleep 15
done
trap 'rmdir "$LOCK" 2>/dev/null' EXIT
# at night the camera stands ahead of the wagon on the side away from the reach, low: the reaching tentacle is seen in
# profile against the dark ground, clear of the front wheel, its lit tip curling up; the eyes from ahead
FRONT="ANGLE=-22 PITCH=14 ZOOM=4.6 SHIFT=0.12,0.06"
run() {   # run <log name> VAR=value ...
  local log="$WORK/$1.log"; shift
  env "$@" "$BLENDER" -b --factory-startup --python "$HERE/render_mantle.py" > "$log" 2>&1 || { tail -25 "$log"; exit 1; }
  grep RENDERED "$log" || { tail -25 "$log"; exit 1; }
}
for w in $WHAT; do
  case "$w" in
    levels)
      for L in 2 3 4 5; do run "l$L" LEVEL=$L OUT="$OUT/wagon-mantle-level$L.png" T=12; done
      python "$HERE/make_sheet.py" "$OUT" "wagon-mantle"
      ;;
    night)
      run night LEVEL=5 MODE=night CUBE=0 PARTS=1 T=50 $FRONT OUT="$WORK/night.png"
      python "$HERE/mantle_post.py" grade "$WORK/night.png" "$OUT/wagon-mantle-night.png"
      ;;
    gif)
      run gif LEVEL=5 MODE=night CUBE=0 PARTS=1 $FRONT FRAMES="${FRAMES:-60}" STEP="${STEP:-2}" W=800 H=640 OUT="$WORK/f/f{k}.png"
      python "$HERE/mantle_post.py" gif "$WORK/f" "$OUT/wagon-mantle.gif" 100 560 "${FRAMES:-60}"
      ;;
    *) echo "unknown: $w"; exit 1;;
  esac
done
exit 0
