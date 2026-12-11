#!/usr/bin/env bash
# Renders the production wagon models (resources/assets/colonies_at_war/models/item/wagon_s<style>_l<level>_p0.json) off-screen.
#   bash tools/render/render_wagon.sh [levels, default "2 3 4 5"]      -> docs/renders/wagon-level<N>.png, then wagon-sheet.png
# Environment: STYLE=0|1|2 (B Merchant, A Country, C Painted; default 0; styles 1 and 2 write wagon-a-level<N>.png / wagon-c-... and
#              wagon-a-sheet.png / wagon-c-sheet.png),
#              OUT=<dir> (default docs/renders), POSE=0|1, SUFFIX=<text added to the file names>, ANGLE, PITCH, ZOOM, BG=r,g,b (backdrop), SHEET=0 (no sheet),
#              STANDIN=horse|donkey|pair HITCH=<blocks> (hitch check only, see render_wagon.py).
# One Blender at a time: it takes the lock the designers share (mkdir D:/Claude/caw-040/wagon-design/render.lock) and gives it back.
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HERE="$REPO/tools/render"
LV="${*:-2 3 4 5}"
STYLE="${STYLE:-0}"
# A and C are longer than B and show their best side at the designers' angle; A's pale canvas needs a darker backdrop
case "$STYLE" in 0) PFX="wagon";; 1) PFX="wagon-a"; export ZOOM="${ZOOM:-5.6}" ANGLE="${ANGLE:-55}" BG="${BG:-0.66,0.69,0.71}";; 2) PFX="wagon-c"; export ZOOM="${ZOOM:-5.6}" ANGLE="${ANGLE:-145}" BG="${BG:-0.66,0.69,0.71}";; *) echo "STYLE must be 0, 1 or 2"; exit 1;; esac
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
  MODEL="$REPO/resources/assets/colonies_at_war/models/item/wagon_s${STYLE}_l${L}_p${POSE:-0}.json" OUT="$OUT/${PFX}-level${L}${SUFFIX:-}.png" \
  MC_JAR="D:/Claude/voyager-libs/client-1.21.1-20240808.144430-extra.jar" MC_TEX_DIR="D:/Claude/caw-040/render/out/tex" \
  "C:/Program Files/Blender Foundation/Blender 5.1/blender.exe" -b --factory-startup --python "$HERE/render_wagon.py" > "$OUT/.last$L.log" 2>&1 || { tail -20 "$OUT/.last$L.log"; exit 1; }
  grep RENDERED "$OUT/.last$L.log"
  rm -f "$OUT/.last$L.log"
done
trap - EXIT
rmdir "$LOCK" 2>/dev/null
[ "${SHEET:-1}" = 1 ] && [ "$LV" = "2 3 4 5" ] && python "$HERE/make_sheet.py" "$OUT" "$PFX"
exit 0
