#!/usr/bin/env bash
# Pocket Hinge device regression. Run on an AYANEO Pocket DS before each release: it drives Hinge over adb
# and checks each area against the system state it should leave (settings, windows, input devices, logcat).
#
# Usage: tools/qa/regression.sh <adb-serial> [apk] [--fresh] [--watchdog]
#   apk         the build to test (default: the newest debug APK); the package follows its name (debug or not)
#   --fresh     clear Hinge's data first so the first-run flow is checked; a debug build's data is backed up
#               through run-as and put back at the end, a release build's is lost
#   --watchdog  also uninstall Hinge and check that the root watchdog puts its settings back (slow; the data
#               goes with the uninstall, a debug build's is put back as with --fresh)
# One command: it prepares the device, runs every area, puts everything back and ends by itself, also when an
# area fails or the run is cut (Ctrl-C). A failed area runs once more by itself (log area-*-again.log): a check
# that passes only the second time counts as unstable. The last lines are a summary of at most 20 lines, also
# saved as $OUT/summary.txt. Exit: 0 all passed, 1 a check failed, 2 could not start, 3 unstable only, 4 cut short.
# Before it starts it stops with one line if hinge_ui.py is missing or if the screen ignores injected taps (after a
# restart Android drops them until the screen gets one real touch).
# With a debug APK and the release build installed and enabled, the release build is disabled for the run and
# enabled again at the end, its accessibility entry put back as it was.
# Needs: adb, python3 (or python), root through AYANEO's xsu, RetroArch, a frontend (RetroHRAI, or FRONTEND=<package>)
# that has not been set to keep or give up the bottom in Hinge's Apps, and a dual-screen emulator
# (WatermelonDS or melonDS). Hinge's panel and helper must be set up (or use --fresh).
# It changes settings only through Hinge, reads every value it touches first and reports any that differ at
# the end. It never touches the volume. Screenshots and the log of each failure go to $OUT (default ./qa-out).
# RELEASE_APK=<path>: also install that release build once at the end, open it and check it starts and still has
# the root commands run by class name (R8 shrinks the release, the rest of the run uses the debug build).
# SMOKE_SCRIPT=<path>: a script run first as "<script> <serial> <apk>" (install and open checks shared by several
# apps); its exit code 0 counts as passed.
# COMMIT=<id>: the commit the APK was built from, for the summary (default: this checkout's HEAD).
# Not covered: physical buttons reaching a game, and how touch feels.
set -u
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*" PYTHONIOENCODING=utf-8 2>/dev/null || true
if command -v cygpath >/dev/null 2>&1; then NATIVE(){ cygpath -m "$1"; }; else NATIVE(){ echo "$1"; }; fi
PY=python3; command -v python3 >/dev/null 2>&1 || PY=python
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../.." && pwd)"
UIPY="$(NATIVE "$HERE/hinge_ui.py")"

SERIAL="${1:?usage: regression.sh <adb-serial> [apk] [--fresh] [--watchdog]}"; shift
APK=""; FRESH=0; WATCHDOG=0
for a in "$@"; do case "$a" in --fresh) FRESH=1 ;; --watchdog) WATCHDOG=1 ;; *) APK="$a" ;; esac; done
[ -n "$APK" ] || APK="$(ls -t "$ROOT"/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)"
[ -f "$APK" ] || { echo "No APK. Build with: ./gradlew assembleDebug"; exit 2; }
case "$(basename "$APK")" in *debug*) PKG=com.brumeh.pockethinge.debug ;; *) PKG=com.brumeh.pockethinge ;; esac
OUT="${OUT:-./qa-out}"; mkdir -p "$OUT"; TMP="$OUT/tmp"; mkdir -p "$TMP"; rm -f "$OUT/summary.txt"
exec > >(tee "$OUT/suite.log") 2>&1
RA=com.retroarch.aarch64
MAIN="$PKG/com.brumeh.pockethinge.MainActivity"
REL_PKG="${PKG%.debug}"

. "$HERE/suite-lib.sh"
suite_traps
[ -f "$HERE/hinge_ui.py" ] || suite_stop "hinge_ui.py is missing next to regression.sh (copy it from tools/qa/)"

A() { adb -s "$SERIAL" "$@"; }
S() { adb -s "$SERIAL" shell "$@" | tr -d '\r'; }
evidence() { shot "fail-$1"; S logcat -d -v time -t 4000 > "$OUT/fail-$1.log" 2>/dev/null; }

A get-state >/dev/null 2>&1 || suite_stop "device $SERIAL is not connected"
# Physical display ids for screencap: top first, bottom second.
read -r TOPID BOTID <<< "$(S dumpsys SurfaceFlinger --display-id | grep -oE 'Display [0-9]+' | awk '{print $2}' | tr '\n' ' ')"
shot() { A exec-out screencap -p -d "$TOPID" > "$OUT/$1-top.png"; A exec-out screencap -p -d "$BOTID" > "$OUT/$1-bottom.png"; }
batt() { S dumpsys battery | awk '/ level:/{l=$2} / temperature:/{t=$2} END{printf "%s %% %.1f C", l, t/10}'; }
apk_sha() { sha256sum "$1" 2>/dev/null | cut -c1-64 || "$PY" -c "import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],'rb').read()).hexdigest())" "$(NATIVE "$1")"; }
SUITE_INFO_PKG=$PKG
SUITE_INFO_SHA=$(apk_sha "$APK")
SUITE_INFO_COMMIT=${COMMIT:-$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || echo ?)}
SUITE_INFO_DEVICE="$(S getprop ro.product.model) $SERIAL"
SUITE_INFO_FIRMWARE=$(S getprop ro.build.display.id)
SUITE_INFO_BATT0=$(batt)

# --- the top screen through uiautomator (the bottom panel can't be dumped: its controls are tapped by place) ---
ui() { S uiautomator dump /sdcard/hinge_ui.xml >/dev/null 2>&1; A exec-out cat /sdcard/hinge_ui.xml > "$TMP/ui.xml"; }
at() { ui; "$PY" "$UIPY" find "$(NATIVE "$TMP/ui.xml")" "$1" | tr -d '\r'; }
# Tap a label on the top screen, scrolling the page down to find it.
tap() {
  local p i
  p=$(at "$1"); [ -n "$p" ] && { S input -d 0 tap $p; sleep "${2:-2}"; return 0; }
  for i in 1 2 3; do S input -d 0 swipe 1000 300 1000 950 200; done; sleep 1   # back to the page's top
  for i in 0 1 2 3 4 5; do
    p=$(at "$1"); [ -n "$p" ] && { S input -d 0 tap $p; sleep "${2:-2}"; return 0; }
    S input -d 0 swipe 1000 850 1000 350 300; sleep 1
  done
  echo "  (not found on the top screen: $1)"; return 1
}
seen() { ui; [ "$("$PY" "$UIPY" text "$(NATIVE "$TMP/ui.xml")" "$1" | tr -d '\r')" = 1 ]; }
section() { # a section from the rail; Hinge's page title then reads the same
  local p i; for i in 1 2 3; do p=$(at "$1"); [ -n "$p" ] && { S input -d 0 tap $p; sleep 2; return 0; }; hinge; done; return 1
}
hinge() { S am start -W --display 0 -n "$MAIN" >/dev/null; sleep 2; }
btap() { S input -d 2 tap "$1" "$2"; sleep "${3:-1.5}"; }
# The panel's places on the 1024x768 bottom screen (awake view).
WAKE="300 200"; TILE_TOUCHPAD="510 565"; TAB_HIDE="865 700"; PAD_TOUCH="320 700"; PAD_DONE="842 700"
# On the 1920x1080 top screen (853x480 dp, the game on the bottom): the live block, and Hide, the last of the tabs.
TOP_WAKE="600 400"; TOP_TAB_HIDE="1599 972"
# Bottom off from the panel: the Screens tile, Bottom off in its sheet, then Turn off; Undo of the countdown on top.
TILE_SCREENS="210 565"; SHEET_BOTTOM_OFF="510 562"; CONFIRM_OFF="738 700"; TOP_UNDO="1575 882"
# The panel on the top screen (a game on the bottom): Screens, Top off, Turn off; Undo of the countdown on the bottom.
TOP_TILE_SCREENS="1102 770"; TOP_SHEET_OFF="960 756"; TOP_CONFIRM_OFF="1392 971"; BOT_UNDO="902 643"
panel_on() { S dumpsys window windows > "$TMP/win.txt"; [ "$("$PY" "$UIPY" window "$(NATIVE "$TMP/win.txt")" "$PKG" "$1" | tr -d '\r')" = 1 ]; }
panel_up() { panel_on 2; }
# A Hinge window (the panel, or Keep/Undo) on display $1 within 8 s: screen off takes a second or two with root.
wait_on() { local i; for i in $(seq 1 8); do panel_on "$1" && return 0; sleep 1; done; return 1; }
wait_panel() { local i; for i in $(seq 1 "${2:-8}"); do if panel_up; then [ "$1" = up ] && return 0; else [ "$1" = down ] && return 0; fi; sleep 1; done; return 1; }
launch() { local c; c=$(S cmd package resolve-activity --brief "$1" | tail -1); S am start -W --display 0 -n "$c" >/dev/null; sleep 4; }
installed() { S pm path "$1" | grep -q package:; }
g() { S settings get "$1" "$2"; }
lock() { echo "$(g global locked_focus_display_id)/$(S getprop persist.tc.locked_focus_display_id)"; }
helper_on() { g secure enabled_accessibility_services | grep -q "$PKG/"; }
# The screens as mode/top panel/bottom panel power (SurfaceFlinger), e.g. 1/On/Off with the bottom panel off.
pmode() { S dumpsys SurfaceFlinger | grep -A3 "^Display $1 (internal" | grep -o 'powerMode=[A-Za-z]*' | cut -d= -f2 | tr -d '\r'; }
scr() { echo "$(g global dual_display_mode)/$(pmode "$TOPID")/$(pmode "$BOTID")"; }
B_WAS="1/On/On"
off_now() { tap "Bottom off…" && tap "Turn off bottom screen" 2; }

# --- before anything changes ---------------------------------------------------------------------------------
# After a restart Android drops injected taps until the screen gets one real touch, and every area that taps fails.
# Probe: a tap on the search field of Android's Settings must change the screen.
texts() { ui; grep -o 'text="[^"]*"' "$TMP/ui.xml" | sort -u; }
taps_work() {
  local p t0 i r=0
  S input keyevent KEYCODE_WAKEUP; S am start -W --display 0 -a android.settings.SETTINGS >/dev/null; sleep 2; ui
  p=$(grep -oE '<node [^>]*resource-id="[^"]*search[^"]*"[^>]*>' "$TMP/ui.xml" | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' |
      grep -oE '[0-9]+' | tr '\n' ' ' | awk '{if (NF==4) print int(($1+$3)/2), int(($2+$4)/2)}')
  if [ -z "$p" ]; then echo "  (taps not probed: no search field found in Settings)"
  else
    t0=$(texts); r=1
    for i in 1 2; do S input -d 0 tap $p; sleep 2; [ "$(texts)" != "$t0" ] && { r=0; break; }; done
  fi
  S input keyevent BACK; S am force-stop com.android.settings; S input -d 0 keyevent HOME; sleep 1
  return $r
}
taps_work || suite_stop "the screen ignores injected taps: it has had no real touch since it started; touch it once, then run again"

# Values this run may touch, read first and compared at the end.
KEYS="global:locked_focus_display_id global:dual_display_mode system:screen_brightness system:screen_brightness_mode secure:enabled_accessibility_services secure:default_input_method secure:enabled_input_methods secure:back_gesture_inset_scale_left secure:back_gesture_inset_scale_right"
# Android may rewrite an accessibility entry as pkg/.Class: always spelled pkg/pkg.Class here.
before() { local k; for k in $KEYS; do echo "$k=$(g "${k%%:*}" "${k#*:}")"; done | sed -E '/enabled_accessibility/s#([=:])([^/:]+)/\.#\1\2/\2.#g'; echo "locales=$(S cmd locale get-app-locales "$PKG" 2>/dev/null | sed -E 's/^Unknown package .*|^Locales for .* are \[\]$/none/')"; }   # not installed yet = none set
before > "$TMP/start.txt"   # the device as found, compared again after everything is put back
# Pocket Nuts' running services: a debug Hinge talks to Nuts through its companion provider and can start one. Only a
# service running at the end and not at the start counts. Processes are left out: Android starts and drops Nuts'
# cached process by itself.
nuts_state() { local p; for p in com.brumeh.pocketnuts com.brumeh.pocketnuts.debug; do
  S dumpsys activity services "$p" | tr -d '\r' | grep -oE 'ServiceRecord\{[^ ]+ u0 [^}]+' | sed 's/.* u0 //'; done | sort -u; }
nuts_state > "$TMP/nuts-start.txt"
A11Y_WAS=$(g secure enabled_accessibility_services); A11Y_ON_WAS=$(g secure accessibility_enabled)
PKG_WAS=0; installed "$PKG" && PKG_WAS=1
# A release build beside the debug one draws its own panel over the debug build's windows and takes their taps.
REL_OFF=0
if [ "$PKG" != "$REL_PKG" ] && S pm list packages -e "$REL_PKG" | grep -qx "package:$REL_PKG"; then
  echo "== $REL_PKG is enabled: disabled for the run, enabled again at the end"
  S pm disable-user --user 0 "$REL_PKG" >/dev/null && REL_OFF=1
fi

suite_restore() {
  [ $CUT = 1 ] && [ -f "$TMP/before.txt" ] && installed "$PKG" && { [ "${FRESH:-0}" = 1 ] && restore_data; setup_again; }
  [ -s "${DATA:-}" ] && restore_data
  installed "$PKG" && S cmd locale set-app-locales "$PKG" --locales "" >/dev/null 2>&1
  S am force-stop "$RA"; S input -d 0 keyevent HOME
  installed "$PKG" && SUITE_INFO_VERSION=$(S dumpsys package "$PKG" | grep -m1 versionName | cut -d= -f2)
  [ $PKG_WAS = 0 ] && [ "$PKG" != "$REL_PKG" ] && installed "$PKG" && { S pm uninstall "$PKG" >/dev/null; echo "  ($PKG uninstalled: it was not installed before the run)"; }
  if [ $REL_OFF = 1 ]; then
    S pm enable "$REL_PKG" >/dev/null
    # After a disable and enable Android may keep the accessibility service dead: take its entry out, then back.
    case "$A11Y_WAS" in *"$REL_PKG/"*)
      S settings put secure enabled_accessibility_services "$(echo "$A11Y_WAS" | tr ':' '\n' | grep -v "^$REL_PKG/" | paste -sd: -)"; sleep 3 ;; esac
    S settings put secure enabled_accessibility_services "$A11Y_WAS"; S settings put secure accessibility_enabled "$A11Y_ON_WAS"; sleep 5
    echo "  ($REL_PKG enabled again, its accessibility entry put back)"
  fi
  SUITE_INFO_BATT1=$(batt)
}
state_back() {
  local d c
  before > "$TMP/end.txt"; d=$(diff "$TMP/start.txt" "$TMP/end.txt" | grep '^>' | cut -c3- | cut -d= -f1 | tr '\n' ' ')
  c=$(S dumpsys accessibility | grep -m1 -o 'Crashed services:{[^}]*}')
  [ -n "$c" ] && [ "$c" != "Crashed services:{}" ] && d="$d$c "
  n=$(nuts_state | comm -13 "$TMP/nuts-start.txt" - | paste -sd, -)
  [ -n "$n" ] && d="${d}Nuts left running: $n "
  [ -z "$d" ] && echo yes || echo "no: $d"
}

echo "== Pocket Hinge regression on $(S getprop ro.product.model), $PKG from $(basename "$APK") =="
before > "$TMP/before.txt"
A logcat -c; rm -f "$TMP/crash-seen.txt"
# A crash or ANR of Hinge counts as failed whatever a retry says: the log is read after every attempt of an area and
# before every clear (a clear would hide a crash from area 11), each hit kept once with the area it was found in.
crash_scan() {
  local k
  A logcat -d -v time > "$TMP/crash-log.txt" 2>/dev/null
  { grep -A2 "FATAL EXCEPTION" "$TMP/crash-log.txt" | grep -E "Process: $PKG(,| |$)" | sed 's/^/crash: /'
    grep -E "ANR in $PKG( |\(|$)" "$TMP/crash-log.txt" | sed 's/^/ANR: /'; } > "$TMP/crash-hits.txt"
  while IFS= read -r k; do
    grep -qxF "$k" "$TMP/crash-seen.txt" 2>/dev/null && continue
    echo "$k" >> "$TMP/crash-seen.txt"
    hard_fail "$1: $(echo "$k" | sed -E 's/^(crash|ANR): [0-9-]+ ([0-9:]+)\.[0-9]+ [^)]*\): /\1: \2 /' | cut -c1-120)"
  done < "$TMP/crash-hits.txt"
}
after_attempt() { crash_scan "$1 (attempt $2)"; }
logclear() { crash_scan "$AREA (attempt $ATTEMPT)"; S logcat -c; }

# A debug build's data through run-as, kept on this computer: the app can't write to /data/local/tmp, but it can read a
# file pushed there. The first backup of the run is kept.
DATA="$TMP/hinge-data.tar"; rm -f "$DATA"   # never a backup from an earlier run
backup() {
  [ -s "$DATA" ] && return
  A exec-out "run-as $PKG sh -c 'cd /data/data/$PKG && tar cf - files shared_prefs databases 2>/dev/null'" > "$DATA"
  [ -s "$DATA" ] && echo "  (Hinge's data backed up: $(wc -c < "$DATA") bytes)" || { rm -f "$DATA"; echo "  (no backup: a release build can't be read)"; }
}
restore_data() {
  [ -s "$DATA" ] || return
  S am force-stop "$PKG"
  A push "$(NATIVE "$DATA")" /data/local/tmp/hinge-qa-data.tar >/dev/null; S chmod 644 /data/local/tmp/hinge-qa-data.tar
  S "run-as $PKG sh -c 'cd /data/data/$PKG && tar xf /data/local/tmp/hinge-qa-data.tar'"; S rm /data/local/tmp/hinge-qa-data.tar
  rm -f "$DATA"
  echo "  (Hinge's data put back)"
}
T=""; command -v timeout >/dev/null 2>&1 && T="timeout ${INSTALL_TIMEOUT:-180}"

# ---------------------------------------------------------------------------------------------------------------
area_smoke() {
  "$SMOKE_SCRIPT" "$SERIAL" "$APK" > "$OUT/smoke.log" 2>&1 && ok "shared install and open script" || no "shared install and open script (see smoke.log)"
}

# ---------------------------------------------------------------------------------------------------------------
area_1() {   # Install and first run
if [ $FRESH = 1 ] && installed "$PKG"; then backup; S pm clear "$PKG" >/dev/null; fi
INST=$($T adb -s "$SERIAL" install -r "$(NATIVE "$APK")" 2>&1)
echo "$INST" | grep -q Success && ok "APK installs" || no "APK installs ($INST)"
S input keyevent KEYCODE_WAKEUP; hinge; sleep 2
if [ -n "$(at ob_continue)" ] || seen "Continue"; then
  tap Continue 3
  seen "Turn on Hinge helper" && { tap "Turn on Hinge helper…"; tap "Agree and turn on" 3; }
  for i in 1 2 3; do seen "Go to home" && break; tap Continue 3 || break; done
  tap "Go to home" 3
fi
seen "Both screens" && ok "Hinge reaches Home on the top screen" || no "Hinge reaches Home"
S dumpsys activity activities | grep -A2 "^Display #0" | grep -q "$PKG" && ok "launched on display 0" || no "launched on display 0"
helper_on && ok "Hinge helper on" || no "Hinge helper on (the panel rules need it)"
}

# ---------------------------------------------------------------------------------------------------------------
area_2() {   # Panel rules
section Panel
seen "Bottom panel while playing" || no "Panel page"
PANEL_WAS=$(S run-as "$PKG" cat shared_prefs/panel.xml 2>/dev/null | grep -o 'name="on" value="[a-z]*"' | grep -o 'true\|false')
[ "$PANEL_WAS" = true ] || tap "Bottom panel while playing"
installed "$RA" || no "RetroArch is installed"
launch "$RA"
wait_panel up && ok "an app on top: panel on the bottom" || no "an app on top: panel on the bottom"
DUAL=""; for p in me.magnum.melondualds me.magnum.melonds; do installed $p && { DUAL=$p; break; }; done
if [ -n "$DUAL" ]; then
  launch "$DUAL"
  wait_panel down && ok "dual-screen emulator ($DUAL) on top: no panel" || no "dual-screen emulator on top: no panel"
  S am force-stop "$DUAL"
else no "a dual-screen emulator is installed (WatermelonDS or melonDS)"; fi
ra_other true || no "Can use the other screen on for RetroArch"
launch "$RA"
wait_panel down && ok "an app allowed the bottom: no panel" || no "an app allowed the bottom: no panel"
ra_other false || no "Can use the other screen off again for RetroArch"
launch "$RA"; wait_panel up
btap $WAKE; btap $TAB_HIDE 2
wait_panel down && ok "Hide: the panel goes" || no "Hide: the panel goes"
S am start -W --display 0 -a android.settings.SETTINGS >/dev/null; sleep 2
wait_panel up && ok "after Hide, another app on top: the panel is back" || no "after Hide, another app on top: the panel is back"
hinge; section Panel; tap "Bottom panel while playing"; launch "$RA"
wait_panel down 5 && ok "panel off: no panel window" || no "panel off: no panel window"
hinge; section Panel; tap "Bottom panel while playing"   # on again for the rest of the run; put back at the end
}
# "Can use the other screen" on RetroArch's page in Apps, then off again.
# Set by the saved value, not by blind taps: a missed tap would otherwise leave it on for the rest of the run.
ra_val() { local v; v=$(S run-as "$PKG" cat shared_prefs/games.xml 2>/dev/null | tr -d '\r'); case "$v" in *"<map"*) ;; *) echo unknown; return ;; esac
  v=$(echo "$v" | grep -o "keeps_bottom.$RA\" value=\"[a-z]*" | grep -o "true\|false"); echo "${v:-false}"; }  # absent = off
ra_other() { local i v; for i in 1 2 3; do v=$(ra_val)
  [ "$v" = "$1" ] && return 0
  hinge; section Apps; tap "RetroArch (AArch64)" && tap "Can use the other screen"; S input keyevent BACK; sleep 1
  [ "$v" = unknown ] && return 0; done   # a release build can't be read: one tap, as before
  [ "$(ra_val)" = "$1" ]; }

# ---------------------------------------------------------------------------------------------------------------
# Your own games on the SD card, in folders the emulators can read: SD_CARD (the volume id, as in /storage/XXXX-XXXX),
# NDS_ROM and N3DS_ROM (paths on that volume, e.g. ROMs/nds/game.nds). Without them this area is skipped.
doc() { "$PY" -c "import sys,urllib.parse as u;d=sys.argv[2].rsplit('/',1)[0];q=lambda x:u.quote(x,safe='');print('content://com.android.externalstorage.documents/tree/'+q(sys.argv[1]+':'+d)+'/document/'+q(sys.argv[1]+':'+sys.argv[2]))" "$SD" "$1" | tr -d '\r'; }
top_pkg() { S dumpsys activity activities | grep -A1 "^Display #0" | grep -oE 'A=[0-9]+:[a-z0-9_.]+' | head -1 | cut -d: -f2; }
both_own() { # $1 package: on top, a window of its own on the bottom, no Hinge panel there
  S dumpsys window windows > "$TMP/win.txt"
  [ "$("$PY" "$UIPY" window "$(NATIVE "$TMP/win.txt")" "$1" 2 | tr -d '\r')" = 1 ] && ! panel_up
}
emu_case() { # name package start-command
  if ! installed "$2"; then no "$1 is installed"; return; fi
  S "$3" >/dev/null; sleep 25
  case "$(top_pkg)" in "$2"*) ;; *) no "$1: the game on top (top is $(top_pkg))"; S am force-stop "$2"; return ;; esac
  both_own "$2" && { ok "$1: its own views on both screens, no panel"; shot "emu-$2"; } || no "$1: its own views on both screens, no panel"
  S am force-stop "$2"
}
area_12() {   # Dual-screen emulators with a game
SD="${SD_CARD:-$(S ls /storage | tr -d '\r' | grep -E '^[0-9A-F]{4}-[0-9A-F]{4}$' | head -1)}"
NDS_ROM="${NDS_ROM:-}"; N3DS_ROM="${N3DS_ROM:-}"
if [ -z "$SD" ] || [ -z "$NDS_ROM" ] || [ -z "$N3DS_ROM" ]; then skip "set SD_CARD, NDS_ROM and N3DS_ROM to run it"; else
emu_case WatermelonDS me.magnum.melondualds "am start --display 0 -a me.magnum.melondualds.LAUNCH_ROM -n me.magnum.melondualds/me.magnum.melonds.ui.emulator.EmulatorActivity --es uri '$(doc "$NDS_ROM")'"
emu_case Azahar org.azahar_emu.azahar "am start --display 0 -a android.intent.action.VIEW -t application/octet-stream -d '$(doc "$N3DS_ROM")' -n org.azahar_emu.azahar/org.citra.citra_emu.activities.EmulationActivity"
fi
}

# ---------------------------------------------------------------------------------------------------------------
area_13() {   # A game from a dual-screen frontend
FE=com.retrohrai.launcher
if installed $FE; then
  S am force-stop $FE; launch $FE; sleep 2
  # Its first list, then its first game: how many presses depends on where RetroHRAI opens and how long its list takes.
  # RetroHRAI opens its bottom window after the top one, which takes the key focus for a while: a key then goes to
  # the bottom, so each press waits for the top screen to have the focus again.
  for i in 1 2 3 4 5 6; do
    for w in $(seq 1 10); do S dumpsys input | grep -m1 -q "FocusedDisplayId: 0" && break; sleep 1; done
    S input -d 0 keyevent BUTTON_A; started=0
    # A game can take several seconds to come up: wait for it before the next press, which would go to the frontend.
    for w in $(seq 1 12); do sleep 1; case "$(top_pkg)" in $FE*|"") ;; *) started=1; break ;; esac; done
    [ $started = 1 ] && break
  done; sleep 6
  case "$(top_pkg)" in $FE*|"") no "RetroHRAI started a game on top (top is $(top_pkg))" ;;
    *) wait_panel up && { ok "game from RetroHRAI on top ($(top_pkg)): panel on the bottom"; shot frontend-game; } || no "game from RetroHRAI on top: panel on the bottom" ;; esac
  G=$(top_pkg); [ -n "$G" ] && [ "$G" != $FE ] && S am force-stop "$G"; S am force-stop $FE
else skip "RetroHRAI is not installed"; fi
}

# ---------------------------------------------------------------------------------------------------------------
area_14() {   # A frontend: browse, launch, back
# A launcher or frontend (it declares HOME or SECONDARY_HOME) keeps the bottom while it is on top; the game it starts
# gets the panel; back on top, the panel leaves. The game here is RetroArch started over it, as a frontend would.
FE="${FRONTEND:-com.retrohrai.launcher}"
if installed "$FE" && installed "$RA"; then
  S am force-stop "$FE"; S am force-stop "$RA"; launch "$FE"; sleep 2
  wait_panel down && ok "$FE on top: no panel" || no "$FE on top: no panel"
  launch "$RA"
  # A frontend still starting can bring itself back over the game: start the game again once.
  case "$(top_pkg)" in "$FE"*) echo "  (the frontend came back over the game: started again)"; sleep 2; launch "$RA" ;; esac
  wait_panel up && ok "a game started over it: panel on the bottom" || no "a game started over it: panel on the bottom"
  S am force-stop "$RA"; sleep 3
  case "$(top_pkg)" in "$FE"*) wait_panel down && ok "$FE back on top: the panel leaves" || no "$FE back on top: the panel leaves" ;;
    *) no "$FE back on top after the game (top is $(top_pkg))" ;; esac
  S am force-stop "$FE"
else skip "$FE or RetroArch is not installed"; fi
}

# ---------------------------------------------------------------------------------------------------------------
area_15() {   # A game on the bottom: the panel on top
# With only the home screen on top, an app opened on the bottom is the game and the panel takes the top screen.
if installed "$RA"; then
  S am force-stop "$RA"; S input -d 0 keyevent HOME; sleep 2
  S am start -W --display 2 -n "$(S cmd package resolve-activity --brief "$RA" | tail -1)" >/dev/null; sleep 4
  up=0; for i in $(seq 1 8); do panel_on 0 && { up=1; break; }; sleep 1; done
  [ $up = 1 ] && { ok "RetroArch on the bottom: panel on the top screen"; shot panel-top; } || no "RetroArch on the bottom: panel on the top screen"
  panel_on 2 && no "no panel on the bottom over the game" || ok "no panel on the bottom over the game"
  # Screen off from the panel on top turns the top off; Keep and Undo show on the bottom, over the game.
  logclear
  S input -d 0 tap $TOP_WAKE; sleep 1.5; S input -d 0 tap $TOP_TILE_SCREENS; sleep 1.5
  S input -d 0 tap $TOP_SHEET_OFF; sleep 1.5; S input -d 0 tap $TOP_CONFIRM_OFF; sleep 2
  check "$(scr)" "1/Off/On" "panel on top: Top off powers the top panel off"
  wait_on 2 && { ok "panel on top: Keep and Undo on the bottom screen"; shot countdown-panel-top; } || no "panel on top: Keep and Undo on the bottom screen"
  btap $BOT_UNDO 2; check "$(scr)" "$B_WAS" "Undo on the bottom screen: both screens on"
  check "$(S logcat -d | grep -ciE 'reopening input devices' | tr -d '\r')" 0 "panel on top, top off and on: no input devices reopened"
  up=0; for i in $(seq 1 8); do panel_on 0 && { up=1; break; }; sleep 1; done
  S input -d 0 tap $TOP_WAKE; sleep 1.5; S input -d 0 tap $TOP_TAB_HIDE; sleep 2
  panel_on 0 && no "Hide on top: the panel goes" || ok "Hide on top: the panel goes"
  S am force-stop "$RA"
else skip "RetroArch is not installed"; fi
}

# ---------------------------------------------------------------------------------------------------------------
area_3() {   # Controller lock
LOCK_WAS=$(g global locked_focus_display_id)
hinge; section Input
tap Top; check "$(lock)" "0/0" "Top: locked_focus_display_id and its prop"
tap Bottom; check "$(lock)" "2/2" "Bottom"
tap "Follow touch"; check "$(lock)" "none/none" "Follow touch"
case "$LOCK_WAS" in 0) tap Top ;; 2) tap Bottom ;; *) tap "Follow touch" ;; esac
check "$(g global locked_focus_display_id)" "$LOCK_WAS" "put back to $LOCK_WAS through Hinge"
}

# ---------------------------------------------------------------------------------------------------------------
area_4() {   # Bottom off
hinge; section Home
# With root a screen goes off by its panel's power (SurfaceFlinger), without a mode change: a mode change reopens every
# input device and a running emulator loses the pad.
check "$(scr)" "$B_WAS" "both panels on at the start"
logclear
off_now; check "$(scr)" "1/On/Off" "Bottom off: bottom panel off, dual_display_mode unchanged"
seen "Undo" && ok "countdown with Undo on the top screen" || no "countdown with Undo on the top screen"
tap Undo; check "$(scr)" "$B_WAS" "Undo: both screens on"
off_now; sleep 18
check "$(scr)" "$B_WAS" "both screens on again after the countdown"
# The top off from Screens: Hinge's page goes dark with it, so Keep and Undo show on the bottom screen.
hinge; section Screens; tap "Screen off"; tap "Top off…" && tap "Turn off top screen" 2
check "$(scr)" "1/Off/On" "Top off: top panel off, dual_display_mode unchanged"
wait_on 2 && { ok "top off: Keep and Undo on the bottom screen"; shot countdown-bottom; } || no "top off: Keep and Undo on the bottom screen"
btap $BOT_UNDO 2; check "$(scr)" "$B_WAS" "Undo on the bottom screen: both screens on"
check "$(S logcat -d | grep -ciE 'reopening input devices' | tr -d '\r')" 0 "no input devices reopened"
# From the panel over a game: Keep and Undo on the top screen (their window; uiautomator does not dump it).
if installed "$RA"; then
  # The panel's overlay is made again after uiautomator reconnects the helper: give it time.
  launch "$RA"; wait_panel up 15 && ok "panel up over RetroArch" || no "panel up over RetroArch"
  sleep 4   # uiautomator above makes the helper reconnect, and the panel is made again: that closes an open sheet
  btap $WAKE; btap $TILE_SCREENS; btap $SHEET_BOTTOM_OFF; btap $CONFIRM_OFF 2
  wait_on 0 && { ok "bottom off from the panel over a game: Keep and Undo on the top screen"; shot countdown-top; } ||
    no "bottom off from the panel over a game: Keep and Undo on the top screen"
  S input -d 0 tap $TOP_UNDO; sleep 2
  check "$(scr)" "$B_WAS" "Undo on the top screen: both screens on"
  S am force-stop "$RA"
fi
# Copy diagnostics: the screens' facts for a report (Hinge also keeps the copy in its files, read here).
hinge; section Settings; tap "Copy diagnostics" 3
DIAG=$(S run-as "$PKG" cat files/diagnostics.txt 2>/dev/null | tr -d '\r')
for k in "Hinge: " "Firmware: " "Access: " "dual_display_mode: 1" "Panels (top, bottom): ($TOPID, $BOTID)" "powerMode=" "Shell used: " "Last screen commands" "via "; do
  echo "$DIAG" | grep -qF "$k" && ok "diagnostics: $k" || no "diagnostics: $k"
done
# Wrong panel ids (a debug build reads them from a file in its own data): the panel power fails, and the bottom goes
# off through AYANEO's mode switch instead; Undo brings it back.
if [ "$PKG" = com.brumeh.pockethinge.debug ]; then
  S "run-as $PKG sh -c 'echo 1,2 > files/test_panel_ids'"
  hinge; section Home; off_now
  check "$(g global dual_display_mode)" 3 "wrong panel ids: bottom off through AYANEO's mode instead"
  tap Undo 3; check "$(g global dual_display_mode)" 1 "wrong panel ids: Undo, both screens on"
  S "run-as $PKG rm -f files/test_panel_ids"
fi
}

# ---------------------------------------------------------------------------------------------------------------
area_5() {   # Safety
# A temporary state outlives no Hinge process: bottom off, kept, then the process is killed (no crash handler runs).
hinge; section Home; off_now; tap Keep 1
check "$(scr)" "1/On/Off" "bottom off and kept"
S "xsu -c 'kill -9 \$(pidof $PKG)'" >/dev/null 2>&1 || S "kill -9 \$(pidof $PKG)"
for i in $(seq 1 15); do [ "$(scr)" = "$B_WAS" ] && break; sleep 1; done
check "$(scr)" "$B_WAS" "after kill -9 of Hinge: both screens on (watchdog)"
# Put everything back: every setting Hinge changed goes to its before value.
LEDGER=$(S run-as "$PKG" cat shared_prefs/safety.xml 2>/dev/null)
CTL_BEFORE=$(echo "$LEDGER" | grep -o 'name="before.controller">[^<]*' | sed 's/.*>//')
hinge; section Input; tap Bottom
hinge; section Settings
tap "Put everything back" && tap "Put back" 3
if [ -n "$CTL_BEFORE" ]; then check "$(g global locked_focus_display_id)" "$CTL_BEFORE" "Put everything back: controller to $CTL_BEFORE"
else [ "$(g global locked_focus_display_id)" != 2 ] && ok "Put everything back: controller changed back" || no "Put everything back: controller"; fi
# Put back leaves the page scrolled past that line: back to the page's top first.
for i in 1 2 3; do S input -d 0 swipe 1000 300 1000 950 200; done; sleep 1
seen "Hinge hasn't changed any setting." && ok "Safety lists nothing changed" || no "Safety lists nothing changed"
# No root process Hinge started (the watchdog and its checks, the panel power command) keeps a core busy.
S ps -A -o PID,PPID,USER,%CPU,ARGS > "$TMP/ps.txt"
HOT=$("$PY" "$UIPY" hot "$(NATIVE "$TMP/ps.txt")" 10 | tr -d '\r')
[ -z "$HOT" ] && ok "no Hinge root process above 10 % CPU" || no "Hinge root processes above 10 % CPU: $(echo "$HOT" | tr '\n' ';')"
}

# ---------------------------------------------------------------------------------------------------------------
# Put back through Hinge what the run started with (the helper, the controller lock, the keyboard, edge Back).
setup_again() {
  hinge
  if grep -q "$PKG/" "$TMP/before.txt" && ! helper_on; then section Settings; tap "Turn on Hinge helper…" && tap "Agree and turn on" 3; fi
  local want; want=$(grep '^global:locked_focus_display_id=' "$TMP/before.txt" | cut -d= -f2)
  if [ "$(g global locked_focus_display_id)" != "$want" ]; then
    hinge; section Input; case "$want" in 0) tap Top ;; 2) tap Bottom ;; none) tap "Follow touch" ;; esac
  fi
  want=$(grep '^secure:back_gesture_inset_scale_left=' "$TMP/before.txt" | cut -d= -f2)
  if [ "$(g secure back_gesture_inset_scale_left)" != "$want" ]; then
    hinge; section Touch; case "$want" in 0.5) tap Narrow ;; 0|0.0) tap Off ;; null) tap Normal ;; esac
  fi
  if grep -q "^secure:enabled_input_methods=.*$PKG/" "$TMP/before.txt" && ! g secure enabled_input_methods | grep -q "$PKG/"; then
    hinge; section Input; tap "Turn on Hinge keyboard…" && tap "Agree and turn on" 3
    grep -q "^secure:default_input_method=$PKG/" "$TMP/before.txt" || tap "Turn off Hinge keyboard" 3
  fi
}

# ---------------------------------------------------------------------------------------------------------------
area_7() {   # Keyboard
IME_WAS=$(g secure default_input_method)
hinge; section Input
seen "Turn off Hinge keyboard" || { tap "Turn on Hinge keyboard…" && tap "Agree and turn on" 3; }
case "$(g secure default_input_method)" in "$PKG/"*) ok "Hinge keyboard in use" ;; *) no "Hinge keyboard in use" ;; esac
# Hinge's own test field under "Try it here", then h and i on the keys on the bottom screen (1024x768 layout).
tap "Try it here" 1
ui; F=$(grep -o 'class="android.widget.EditText"[^>]*bounds="[^"]*"' "$TMP/ui.xml" | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
read -r x1 y1 x2 y2 <<< "$F"; [ -n "${y2:-}" ] && S input -d 0 tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 )); sleep 2
btap 613 543 0.5; btap 763 457 1
ui; FIELD=$(grep -o 'text="[^"]*"[^>]*class="android.widget.EditText"' "$TMP/ui.xml" | head -1 | sed 's/text="\([^"]*\)".*/\1/')
check "$FIELD" "hi" "typed on the bottom keys, arrives on top"
S input keyevent BACK; sleep 1
if [ "${IME_WAS#"$PKG/"}" = "$IME_WAS" ]; then
  hinge; section Input; tap "Turn off Hinge keyboard" 3
  # With no text field focused, turning Hinge's keyboard off must not open the other keyboard over the page. Closed
  # after the check either way, so the taps of the next areas reach the page.
  S dumpsys input_method | grep -q "mInputShown=true" && { no "Turn off Hinge keyboard: no other keyboard opens"; S input keyevent BACK; sleep 1; } ||
    ok "Turn off Hinge keyboard: no other keyboard opens"
fi
check "$(g secure default_input_method)" "$IME_WAS" "keyboard put back"
}

# ---------------------------------------------------------------------------------------------------------------
area_8() {   # Touchpad
# Area 5's Put everything back turns the helper off when this run turned it on.
HELPER_AGAIN=0; helper_on || { HELPER_AGAIN=1; hinge; section Settings; tap "Turn on Hinge helper…" && tap "Agree and turn on" 3; }
helper_on || no "Hinge helper on before the touchpad (its tile needs it)"
launch "$RA"; wait_panel up; btap $WAKE; btap $TILE_TOUCHPAD 3
S dumpsys input | grep -q "Pocket Hinge mouse" && ok "Mouse mode: the virtual mouse exists" || no "Mouse mode: the virtual mouse exists"
btap $PAD_TOUCH 3
S dumpsys input | grep -q "Pocket Hinge mouse" && no "Touch mode: no virtual mouse" || ok "Touch mode: no virtual mouse"
btap 155 700 3; btap $PAD_DONE 3
S dumpsys input | grep -q "Pocket Hinge mouse" && no "Done: no virtual mouse" || ok "Done: no virtual mouse left"
[ $HELPER_AGAIN = 1 ] && { S am force-stop "$RA"; hinge; section Settings; tap "Put everything back" && tap "Put back" 3; }
}

# ---------------------------------------------------------------------------------------------------------------
area_9() {   # Guides
# A sample text guide for the game RetroArch ran last (the panel's Guide tab shows it with RetroArch on top), added to
# that game's saved guides in a debug build's store and taken out again; the reader opens it on the panel.
ROM=$(S "cat /storage/emulated/0/RetroArch/playlists/builtin/content_history.lpl 2>/dev/null" | grep -m1 '"path"' | sed 's/.*"path": "\(.*\)",*/\1/; s|\\/|/|g')
if [ -z "$ROM" ]; then skip "RetroArch has no game in its history"
elif ! S run-as "$PKG" ls >/dev/null 2>&1; then skip "a release build's store can't be written; use a debug APK"
else
  DIR=$("$PY" -c "import sys,urllib.parse;print(urllib.parse.quote_plus('rom:'+sys.argv[1].rsplit('/',1)[-1],safe='').replace('~','%7E'))" "$ROM" | tr -d '\r')
  S run-as "$PKG" cat "files/guides/$DIR/index.json" > "$TMP/index-was.json" 2>/dev/null
  "$PY" - "$(NATIVE "$TMP/guide.txt")" "$(NATIVE "$TMP/index-was.json")" "$(NATIVE "$TMP/index.json")" <<'PY'
import json, sys, time
lines = [f"Section {i}: grit boost and a long line that runs on past the reader's width to wrap" for i in range(400)]
open(sys.argv[1], "w", encoding="utf-8", newline="\n").write("\n".join(lines))
try: was = json.load(open(sys.argv[2], encoding="utf-8"))
except Exception: was = []
me = {"id": "qaguide", "title": "Regression sample", "author": "", "url": "https://example.com/guide", "pages": [],
      "kind": "TEXT", "file": "qaguide.txt", "bytes": sum(len(l) + 1 for l in lines), "saved": int(time.time() * 1000),
      "place": "", "size": 12, "at": ""}
json.dump([me] + was, open(sys.argv[3], "w", encoding="utf-8"))
PY
  A push "$(NATIVE "$TMP/guide.txt")" /data/local/tmp/qa-guide.txt >/dev/null
  A push "$(NATIVE "$TMP/index.json")" /data/local/tmp/qa-index.json >/dev/null
  S "run-as $PKG sh -c 'mkdir -p files/guides/$DIR && cp /data/local/tmp/qa-guide.txt files/guides/$DIR/qaguide.txt && cp /data/local/tmp/qa-index.json files/guides/$DIR/index.json'"
  S am force-stop "$RA"; launch "$RA"; wait_panel up
  btap $WAKE; btap 400 700 2; btap 500 255 3    # Guide tab, then its first saved guide: the sample
  shot guide-reader
  btap 420 699 2                                 # Find, then "grit boost" typed fast and rubbed out
  for k in "510 522" "378 435" "730 435" "466 435" "511 695" "602 609" "818 435" "818 435" "248 522" "466 435" \
           "889 609" "889 609" "889 609" "889 609" "889 609" "889 609"; do S input -d 2 tap $k; done
  sleep 2
  S pidof "$PKG" >/dev/null && ok "reader Find with fast input: Hinge still running" || no "reader Find with fast input: Hinge still running"
  shot guide-find
  btap 888 147; btap 853 699                     # Done, Close
  if [ -s "$TMP/index-was.json" ]; then
    A push "$(NATIVE "$TMP/index-was.json")" /data/local/tmp/qa-index.json >/dev/null
    S "run-as $PKG sh -c 'cp /data/local/tmp/qa-index.json files/guides/$DIR/index.json; rm files/guides/$DIR/qaguide.txt'"
  else S "run-as $PKG rm -r files/guides/$DIR"; fi
  S rm -f /data/local/tmp/qa-guide.txt /data/local/tmp/qa-index.json
fi
}

# ---------------------------------------------------------------------------------------------------------------
area_10() {   # Locales
W=1920; H=1080
for loc in pt-BR es; do
  S cmd locale set-app-locales "$PKG" --locales "$loc" >/dev/null 2>&1; sleep 2; hinge
  BAD=""
  for y in 81 198 315 432 549 666 783 900; do       # the rail's sections, top to bottom
    S input -d 0 tap 72 $y; sleep 2; ui
    o=$("$PY" "$UIPY" overflow "$(NATIVE "$TMP/ui.xml")" $W $H | tr -d '\r')
    [ -n "$o" ] && BAD="$BAD$o; "
  done
  [ -z "$BAD" ] && ok "$loc: no text leaves the screen" || no "$loc: text leaves the screen: $BAD"
done
S cmd locale set-app-locales "$PKG" --locales "" >/dev/null 2>&1
}

# ---------------------------------------------------------------------------------------------------------------
area_6() {   # Uninstall watchdog
  backup
  # A controller lock other than the one Hinge found first (its before value, which the watchdog writes back).
  hinge; section Input; tap Bottom
  WANT=$(S run-as "$PKG" cat shared_prefs/safety.xml 2>/dev/null | grep -o 'name="before.controller">[^<]*' | sed 's/.*>//')
  [ "$WANT" = 2 ] && tap Top
  NOW=$(g global locked_focus_display_id)
  [ -n "$WANT" ] && [ "$NOW" != "$WANT" ] && ok "controller set ($NOW), Hinge's before value is $WANT" || no "controller set apart from Hinge's before value (now $NOW, before '$WANT')"
  S pm uninstall "$PKG" >/dev/null
  for i in $(seq 1 30); do [ "$(g global locked_focus_display_id)" = "$WANT" ] && break; sleep 10; done
  check "$(g global locked_focus_display_id)" "$WANT" "watchdog put the controller back after the uninstall"
  A install "$(NATIVE "$APK")" >/dev/null; restore_data; hinge; setup_again
  hinge; section Home
  seen "Both screens" && ok "reinstalled and set up again" || no "reinstalled and set up again"
}

# ---------------------------------------------------------------------------------------------------------------
area_11() {   # Logcat
# Every crash or ANR of Hinge found during the run (each area's attempts, before each clear, and now), with its area.
crash_scan "11 Logcat"
local h
while IFS= read -r h; do [ -n "$h" ] && no "$h"; done <<< "$HARD_LIST"
HARD_REPORTED=$(hard_count)
echo "$HARD_LIST" | grep -q ": crash: " || ok "no crash for Hinge"
echo "$HARD_LIST" | grep -q ": ANR: " || ok "no ANR"
}

# ---------------------------------------------------------------------------------------------------------------
area_end() {   # End state
[ $FRESH = 1 ] && restore_data
# The panel switch as the run found it (a fresh install starts with it off).
if [ $FRESH = 0 ] && [ "${PANEL_WAS:-}" != true ]; then hinge; section Panel; tap "Bottom panel while playing"; fi
setup_again
S am force-stop "$RA"; S input -d 0 keyevent HOME
before > "$TMP/after.txt"
DIFF=$(diff "$TMP/before.txt" "$TMP/after.txt" | grep '^[<>]')
[ -z "$DIFF" ] && ok "every value read at the start is the same" || no "values changed by the run: $(echo "$DIFF" | tr '\n' ' ')"
}

# ---------------------------------------------------------------------------------------------------------------
area_release() {   # Release build
  REL=com.brumeh.pockethinge
  RINST=$($T adb -s "$SERIAL" install -r "$(NATIVE "$RELEASE_APK")" 2>&1)
  echo "$RINST" | grep -q Success && ok "release APK installs" || no "release APK installs: $RINST"
  S pm enable "$REL" >/dev/null   # disabled for the run when it was installed beside a debug build
  logclear
  S am start -W --display 0 -n "$REL/.MainActivity" >/dev/null; sleep 6
  S dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | grep -q "$REL/.MainActivity" &&
    ok "release build opens" || { no "release build opens"; }
  S logcat -d | grep -A2 "FATAL EXCEPTION" | grep -q "Process: $REL," && no "release build: a crash in logcat" || ok "release build: no crash in logcat"
  # Run by app_process through their class names: R8 must keep them (no arguments: each only prints its usage).
  RPATH=$(S pm path "$REL" | head -1 | cut -d: -f2 | tr -d '\r')
  for cli in com.brumeh.pockethinge.screens.PanelPowerCli com.brumeh.pockethinge.touch.TouchLockCli; do
    S "xsu -c 'CLASSPATH=$RPATH app_process /system/bin $cli 2>&1'" | grep -q "^usage:" && ok "release build keeps $cli" || no "release build keeps $cli"
  done
  S input -d 0 keyevent HOME
}

# ---------------------------------------------------------------------------------------------------------------
PLAN=()
[ -n "${SMOKE_SCRIPT:-}" ] && PLAN+=("0 Install and open (shared script)|area_smoke")
PLAN+=("1 Install and first run|area_1" "2 Panel rules|area_2" "12 Dual-screen emulators with a game|area_12"
  "13 A game from a dual-screen frontend|area_13" "14 A frontend: browse, launch, back|area_14"
  "15 A game on the bottom: the panel on top|area_15" "3 Controller lock|area_3" "4 Bottom off|area_4" "5 Safety|area_5"
  "-|setup_again" "7 Keyboard|area_7" "8 Touchpad|area_8" "9 Guides|area_9" "10 Locales|area_10")
if [ $WATCHDOG = 1 ]; then PLAN+=("6 Uninstall watchdog|area_6"); else PLAN+=("6 Uninstall watchdog (needs --watchdog)|-"); fi
PLAN+=("11 Logcat|area_11" "End state|area_end")
if [ -n "${RELEASE_APK:-}" ]; then PLAN+=("Release build|area_release"); else PLAN+=("Release build (needs RELEASE_APK)|-"); fi
run_plan "${PLAN[@]}"
exit 0   # the summary and the exit code come from suite_finish
