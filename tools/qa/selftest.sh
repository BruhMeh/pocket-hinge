#!/usr/bin/env bash
# selftest.sh: proves on a PC, with no device, that the suite ends with a correct summary and exit code. Part 1 runs
# suite-lib.sh with made-up areas; part 2 runs regression.sh against a fake adb (and instant sleep).
# Usage: tools/qa/selftest.sh [--quick]   (exit 0 when every case gives what it should; the summaries are printed)
#   --quick  part 1 only (a few seconds; part 2 takes several minutes)
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
bad=0
expect() { # name want-exit got-exit summary-file grep-pattern...
  local name=$1 want=$2 got=$3 sum=$4 p r=ok; shift 4
  [ "$got" = "$want" ] || r="exit $got, want $want"
  [ -f "$sum" ] || r="no summary.txt"
  if [ -f "$sum" ]; then
    [ "$(wc -l < "$sum")" -le 20 ] || r="summary has $(wc -l < "$sum") lines"
    for p in "$@"; do grep -qE "$p" "$sum" || r="summary lacks /$p/"; done
  fi
  [ "$r" = ok ] && echo "OK   $name (exit $got, $(wc -l < "$sum") lines)" || { echo "FAIL $name: $r"; bad=1; }
}

# --- part 1: the library with made-up areas ---------------------------------------------------------------------
cat > "$W/fake-suite.sh" <<'EOF'
# fake-suite.sh <case>: areas that pass, fail once, fail twice, wait to be cut, or fail many checks.
set -u
OUT=$1; CASE=$2; mkdir -p "$OUT"; ST="$OUT/state"; mkdir -p "$ST"
. "$LIB"
suite_traps
SUITE_INFO_VERSION=9.9.9; SUITE_INFO_COMMIT=abc1234; SUITE_INFO_PKG=example.app; SUITE_INFO_SHA=0123abcd
SUITE_INFO_DEVICE="Test device X"; SUITE_INFO_FIRMWARE=fw-test; SUITE_INFO_BATT0="80 % 30.0 C"
suite_restore() { touch "$OUT/restored"; SUITE_INFO_BATT1="79 % 31.0 C"; }
state_back() { [ -f "$OUT/state-bad" ] && echo "no: global:demo" || echo yes; }
tries() { local f="$ST/$1"; echo $(( $(cat "$f" 2>/dev/null || echo 0) + 1 )) > "$f"; cat "$f"; }
a_ok() { ok "first check"; check 1 1 "second check"; }
a_flaky() { [ "$(tries flaky)" = 1 ] && check "off" "on" "comes up" || check "on" "on" "comes up"; ok "other check"; }
a_bad() { check "$(tries bad)" "never" "always wrong"; ok "fine part"; }
a_wait() { ok "before the cut"; touch "$OUT/waiting"; sleep 30; ok "after the cut"; }
a_many() { local i; for i in $(seq 1 30); do no "broken thing $i"; done; }
a_skip() { skip "needs a game"; ok "the rest"; }
# A crash found after the first try of "2 Crash" (as regression.sh's log scan reports it); the retry passes.
after_attempt() { [ "$CASE" = crash ] && [ "$1" = "2 Crash" ] && [ "$2" = 1 ] && hard_fail "2 Crash (attempt 1): crash: Process: example.app, PID: 99"; true; }
case $CASE in
  clean) run_plan "1 One|a_ok" "2 Two|a_ok" "3 Three (needs a flag)|-" ;;
  flaky) run_plan "1 One|a_ok" "2 Flaky|a_flaky" "3 Three|a_ok" ;;
  twice) run_plan "1 One|a_ok" "2 Bad|a_bad" "3 Three|a_skip" ;;
  cut)   run_plan "1 One|a_ok" "2 Long|a_wait" "3 Three|a_ok" "4 Four|a_ok" ;;
  many)  run_plan "1 Many|a_many" "2 Flaky|a_flaky" "3 Bad|a_bad" ;;
  back)  touch "$OUT/state-bad"; run_plan "1 One|a_ok" ;;
  crash) run_plan "1 One|a_ok" "2 Crash|a_flaky" "3 Three|a_ok" ;;
  stop)  suite_stop "something needed is missing" ;;
esac
exit 0
EOF
export LIB="$HERE/suite-lib.sh"
for c in clean flaky twice many back stop crash; do bash "$W/fake-suite.sh" "$W/$c" $c > "$W/$c.out" 2>&1; echo $? > "$W/$c.rc"; done
bash "$W/fake-suite.sh" "$W/cut" cut > "$W/cut.out" 2>&1 & P=$!
for i in $(seq 1 50); do [ -f "$W/cut/waiting" ] && break; sleep 0.2; done; kill -TERM $P; wait $P; echo $? > "$W/cut.rc"

expect "clean run" 0 "$(cat "$W/clean.rc")" "$W/clean/summary.txt" "suite: PASSED" "4 passed, 0 failed, 0 unstable; not run: 1" "Not run: 3 Three" "^State put back: yes"
expect "area fails once, passes again" 3 "$(cat "$W/flaky.rc")" "$W/flaky/summary.txt" "suite: UNSTABLE" "5 passed, 0 failed, 1 unstable" "Unstable: 2 Flaky: comes up"
[ -f "$W/flaky/area-2-Flaky-again.log" ] && echo "OK   the second attempt has its own log" || { echo "FAIL no log for the second attempt"; bad=1; }
expect "area fails twice" 1 "$(cat "$W/twice.rc")" "$W/twice/summary.txt" "suite: FAILED" "1 failed, 0 unstable" "Failed: 2 Bad: always wrong" "Not run: 3 Three: needs a game"
expect "run cut halfway" 4 "$(cat "$W/cut.rc")" "$W/cut/summary.txt" "suite: CUT SHORT" "Not run: 2 Long \(cut short\)" "Not run: 4 Four \(cut short\)" "79 % 31.0 C"
[ -f "$W/cut/restored" ] && echo "OK   the cut run put the device back" || { echo "FAIL the cut run did not put the device back"; bad=1; }
expect "more failures than lines" 1 "$(cat "$W/many.rc")" "$W/many/summary.txt" "suite: FAILED" "31 failed, 1 unstable" "^\.\.\. and 22 more in"
expect "state not put back" 1 "$(cat "$W/back.rc")" "$W/back/summary.txt" "suite: FAILED" "^State put back: no: global:demo" "Failed: End: state not put back: global:demo"
expect "crash in a first try whose retry passes" 1 "$(cat "$W/crash.rc")" "$W/crash/summary.txt" "suite: FAILED" "1 failed, 1 unstable" "^Failed: 2 Crash \(attempt 1\): crash: "
expect "could not start" 2 "$(cat "$W/stop.rc")" "$W/stop/summary.txt" "COULD NOT START: something needed is missing"
[ -f "$W/stop/restored" ] && { echo "FAIL a stop before the start touched the device"; bad=1; } || echo "OK   a stop before the start changes nothing"

[ "${1:-}" = --quick ] && { [ $bad = 0 ] && echo "selftest (part 1): all cases as expected" || echo "selftest (part 1): some cases wrong"; exit $bad; }

# --- part 2: regression.sh against a fake adb --------------------------------------------------------------------
mkdir -p "$W/bin" "$W/dev"
printf '#!/bin/sh\nexit 0\n' > "$W/bin/sleep"; printf '#!/bin/sh\nshift; exec "$@"\n' > "$W/bin/timeout"
cat > "$W/bin/adb" <<'EOF'
#!/usr/bin/env bash
# fake adb: a device that answers enough for the suite to run through. FAKE_TAPS=ignored makes taps change nothing.
D=$FAKE_DEV; [ "$1" = -s ] && shift 2
echo "$*" >> "$D/log"
set_ui() { echo "$1" > "$D/screen"; }
ui() {
  case "$(cat "$D/screen" 2>/dev/null)" in
    settings) echo '<hierarchy><node text="Settings" bounds="[0,0][100,50]"/><node resource-id="com.android.settings:id/search_action_bar" text="Search settings" bounds="[100,100][900,180]"/></hierarchy>' ;;
    search) echo '<hierarchy><node text="Search" bounds="[0,0][100,50]"/></hierarchy>' ;;
    *) echo '<hierarchy><node text="Home" bounds="[0,0][100,50]"/></hierarchy>' ;;
  esac
}
cmd=$1; shift
case "$cmd" in
  get-state) echo device ;;
  install) echo Success ;;
  push) ;;
  logcat) case "$*" in *-c*) : > "$D/logbuf" ;; *-d*) cat "$D/logbuf" 2>/dev/null ;; esac ;;
  exec-out) case "$*" in *hinge_ui.xml*) ui ;; esac ;;
  shell)
    a="$*"
    # FAKE_NUTS=1: Nuts' debug build starts a service when the debug Hinge starts and keeps it to the end; the release
    # Nuts' process goes away meanwhile (a cached process Android dropped): only the service may be reported.
    # FAKE_NUTS=proc: only the debug build's process wakes, with no service: not a difference.
    [ -n "${FAKE_NUTS:-}" ] && case "$a" in *"am start"*pockethinge.debug*) touch "$D/nuts-up" ;; esac
    # FAKE_CRASH=1: Hinge crashes when area 15 starts RetroArch on the bottom, before that area clears the log.
    [ "${FAKE_CRASH:-}" = 1 ] && [ ! -f "$D/crashed" ] && case "$a" in *"--display 2 -n"*) touch "$D/crashed"
      printf '%s\n' "12-27 10:00:00.000 E/AndroidRuntime( 4321): FATAL EXCEPTION: main" "12-27 10:00:00.000 E/AndroidRuntime( 4321): Process: com.brumeh.pockethinge.debug, PID: 4321" >> "$D/logbuf" ;; esac
    case "$a" in
      *"logcat -c"*) : > "$D/logbuf" ;;
      *"logcat -d"*) cat "$D/logbuf" 2>/dev/null ;;
      *"getprop ro.product.model"*) echo "Test DS" ;;
      *"getprop ro.build.display.id"*) echo "fw-test" ;;
      *"--display-id"*) printf 'Display 111 (HWC display 0)\nDisplay 222 (HWC display 3)\n' ;;
      *"dumpsys battery"*) printf '  level: 80\n  temperature: 300\n' ;;
      *"settings get"*) k=${a##* }; cat "$D/set.$k" 2>/dev/null || echo null ;;
      *"settings put"*) set -- $a; echo "${*:5}" > "$D/set.$4" ;;
      *"pm list packages -e"*) [ -f "$D/rel-disabled" ] || echo "package:com.brumeh.pockethinge" ;;
      *"pm disable-user"*) touch "$D/rel-disabled"; echo "new state: disabled-user" ;;
      *"pm enable"*) rm -f "$D/rel-disabled" ;;
      *"pm path"*) case "$a" in *retroarch*|*pockethinge.debug*) echo "package:/data/app/x/base.apk" ;; esac ;;
      *"android.settings.SETTINGS"*) set_ui settings ;;
      *"input -d 0 tap"*) [ "${FAKE_TAPS:-ok}" = ok ] && [ "$(cat "$D/screen" 2>/dev/null)" = settings ] && set_ui search ;;
      *"keyevent BACK"*|*"keyevent HOME"*|*"force-stop com.android.settings"*) set_ui home ;;
      *"dumpsys accessibility"*) echo "     Crashed services:{}" ;;
      *"dumpsys package"*) echo "    versionName=9.9.9" ;;
      *"pidof com.brumeh.pocketnuts.debug"*) [ -f "$D/nuts-up" ] && echo 777 ;;
      *"pidof com.brumeh.pocketnuts"*) [ -f "$D/nuts-up" ] || echo 555 ;;
      *"dumpsys activity services com.brumeh.pocketnuts.debug"*) [ -f "$D/nuts-up" ] && [ "${FAKE_NUTS:-}" = 1 ] && echo "  * ServiceRecord{a1 u0 com.brumeh.pocketnuts.debug/.TdpService}" ;;
    esac ;;
esac
exit 0
EOF
chmod +x "$W/bin/"*
APK="$W/PocketHinge-test-debug.apk"; echo "not an apk" > "$APK"
run_reg() { # name dir-with-scripts env...
  local name=$1 dir=$2; shift 2
  rm -rf "$W/dev"; mkdir -p "$W/dev"; echo com.ayaneo.home/x:com.brumeh.pockethinge/com.brumeh.pockethinge.apps.HingeHelper > "$W/dev/set.enabled_accessibility_services"
  env PATH="$W/bin:$PATH" FAKE_DEV="$W/dev" OUT="$W/$name" "$@" bash "$dir/regression.sh" FAKE01 "$APK" > "$W/$name.out" 2>&1; echo $?
}
mkdir -p "$W/noui"; cp "$HERE/regression.sh" "$HERE/suite-lib.sh" "$W/noui/"
rc=$(run_reg noui "$W/noui"); expect "hinge_ui.py missing" 2 "$rc" "$W/noui/summary.txt" "COULD NOT START: hinge_ui.py is missing"
rc=$(run_reg notaps "$HERE" FAKE_TAPS=ignored); expect "taps ignored after a restart" 2 "$rc" "$W/notaps/summary.txt" "COULD NOT START: the screen ignores injected taps"
grep -q "pm disable-user" "$W/dev/log" && { echo "FAIL the taps stop came after a change"; bad=1; } || echo "OK   the taps stop changed nothing"
rc=$(run_reg full "$HERE"); expect "whole suite on a fake device" 1 "$rc" "$W/full/summary.txt" "suite: FAILED" "Device Test DS FAKE01, firmware fw-test" "Hinge 9.9.9" "^\.\.\. and [0-9]+ more in"
d=$(grep -n "pm disable-user" "$W/dev/log" | head -1 | cut -d: -f1); e=$(grep -n "pm enable com.brumeh.pockethinge$" "$W/dev/log" | tail -1 | cut -d: -f1)
[ -n "$d" ] && [ -n "$e" ] && [ "$e" -gt "$d" ] && echo "OK   the release build was disabled for the run and enabled again" || { echo "FAIL release build not enabled again"; bad=1; }
grep -q "area-.*-again.log" "$W/full.out" && echo "OK   failed areas ran again by themselves" || { echo "FAIL no area ran again"; bad=1; }
rc=$(run_reg crashlog "$HERE" FAKE_CRASH=1); expect "a crash before a log clear is still reported" 1 "$rc" "$W/crashlog/summary.txt" "suite: FAILED" "^Failed: (11 Logcat: )?15 A game on the bottom: the panel on top \(attempt 1\): crash: 10:00:00 Process: com.brumeh.pockethinge.debug, PID: 4321"
[ -f "$W/dev/crashed" ] && echo "OK   the fake crash was injected" || { echo "FAIL the fake crash was not injected"; bad=1; }
rc=$(run_reg nuts "$HERE" FAKE_NUTS=1); expect "a Nuts service our run left running is named; a process that went away is not" 1 "$rc" "$W/nuts/summary.txt" "suite: FAILED" "^State put back: no: Nuts left running: com.brumeh.pocketnuts.debug/.TdpService *$" "^Failed: End: state not put back: Nuts left running: com.brumeh.pocketnuts.debug/.TdpService"
rc=$(run_reg nutsproc "$HERE" FAKE_NUTS=proc); expect "a Nuts process woken with no service is not a difference" 1 "$rc" "$W/nutsproc/summary.txt" "^State put back: yes"
grep -q "^State put back: yes" "$W/full/summary.txt" && echo "OK   Nuts' release build up from start to end is not a difference" || { echo "FAIL the whole suite's state line"; bad=1; }

for c in clean flaky twice cut many; do echo "--- summary: $c"; cat "$W/$c/summary.txt"; done
echo "--- summary: whole suite on a fake device"; cat "$W/full/summary.txt"
[ $bad = 0 ] && echo "selftest: all cases as expected" || echo "selftest: some cases wrong"
exit $bad
