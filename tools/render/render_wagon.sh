#!/usr/bin/env bash
# Renders the production wagon models (resources/assets/colonies_at_war/models/item/wagon_s0_l<level>_p0.json) off-screen.
#   bash tools/render/render_wagon.sh [levels, default "2 3 4 5"]      -> docs/renders/wagon-level<N>.png, then wagon-sheet.png
# Environment: OUT=<dir> (default docs/renders), POSE=0|1, SUFFIX=<text added to the file names>, ANGLE, PITCH, ZOOM, SHEET=0 (no sheet),
#              STANDIN=horse|donkey|pair HITCH=<blocks> (hitch check only, see render_wagon.py).
# One Blender at a time: it takes the lock the designers share (mkdir D:/Claude/caw-040/wagon-design/render.lock) and gives it back.
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HERE="$REPO/tools/render"
LV="${*:-2 3 4 5}"
OUT="${OUT:-$REPO/docs/renders}"
LOCK="D:/Claude/caw-040/wagon-design/render.lock"
mkdir -p "$OUT"
n=0
until mkdir "$LOCK" 2>/dev/null; do
  n=$((n+1)); [ $n -gt 80 ] && { echo "lock timeout"; exit 1; }
  sleep 15
done
trap 'rmdir "$LOCK" 2>/dev/null' EXIT
for L in $LV; do
  MODEL="$REPO/resources/assets/colonies_at_war/models/item/wagon_s0_l${L}_p${POSE:-0}.json" OUT="$OUT/wagon-level${L}${SUFFIX:-}.png" \
  MC_JAR="D:/Claude/voyager-libs/client-1.21.1-20240808.144430-extra.jar" MC_TEX_DIR="D:/Claude/caw-040/render/out/tex" \
  "C:/Program Files/Blender Foundation/Blender 5.1/blender.exe" -b --factory-startup --python "$HERE/render_wagon.py" > "$OUT/.last$L.log" 2>&1 || { tail -20 "$OUT/.last$L.log"; exit 1; }
  grep RENDERED "$OUT/.last$L.log"
  rm -f "$OUT/.last$L.log"
done
trap - EXIT
rmdir "$LOCK" 2>/dev/null
[ "${SHEET:-1}" = 1 ] && [ "$LV" = "2 3 4 5" ] && python "$HERE/make_sheet.py" "$OUT"
exit 0
