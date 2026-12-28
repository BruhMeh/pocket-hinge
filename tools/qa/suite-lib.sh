# suite-lib.sh: sourced by regression.sh. Areas run as functions; a failed area runs once more by itself, on its
# own log; a check that fails only the first time counts as unstable, never as passed. Whatever happens (a failed
# area, an error, Ctrl-C), the end puts the device back through suite_restore and prints a summary of at most 20
# lines, also saved as $OUT/summary.txt.
# Exit codes: 0 all passed, 1 a check failed (or the state was not put back), 2 could not start, 3 unstable only,
# 4 cut short.
# The caller sets OUT and may define: evidence <n> (pictures and log of failure n), after_attempt <area> <attempt>
# (run after each attempt of an area), suite_restore (put the device back), state_back (prints "yes" or
# "no: <what differs>"), and SUITE_INFO_* values.

pass=0; fail=0; unstable=0; NFAIL=0
FAILED_LIST=""; UNSTABLE_LIST=""; NOT_RUN_LIST=""   # one "area: what" per line
AREA=""; CUR_FAILS=""; ATTEMPT=1; CUT=0; STOPPED=""; PLAN_LEFT=""; SUITE_T0=$(date +%s)
HARD_LIST=""; HARD_REPORTED=0   # failures no retry can undo, and how many of them an area has already reported

ok() { echo "  PASS: $1"; pass=$((pass+1)); }
no() {
  echo "  FAIL: $1"; fail=$((fail+1)); NFAIL=$((NFAIL+1)); CUR_FAILS="$CUR_FAILS$1"$'\n'
  declare -F evidence >/dev/null && evidence "$NFAIL"
}
check() { if [ "$1" = "$2" ]; then ok "$3"; else no "$3 (got '$1', want '$2')"; fi; }
# A part of an area that cannot run here (no game, no app): listed under "not run", never as passed.
skip() { echo "  (skipped: $1)"; NOT_RUN_LIST="$NOT_RUN_LIST$AREA: $1"$'\n'; }

# A failure no retry can undo (a crash or ANR of the app under test, found in any attempt): kept, and counted as
# failed at the end unless an area already reported it (that area sets HARD_REPORTED to hard_count).
hard_fail() { HARD_LIST="$HARD_LIST$1"$'\n'; echo "  HARD FAIL: $1"; }
hard_count() { printf '%s\n' "$HARD_LIST" | sed '/^$/d' | wc -l | tr -d ' '; }

# The same check in both attempts, whatever values its message carries.
fkey() { sed -E "s/ \(got '.*', want '.*'\)$//; s/ \(top is [^)]*\)$//"; }
slug() { echo "$1" | tr -c 'A-Za-z0-9\n' '-' | tr -s '-' | sed 's/-$//'; }

# run_area <name> <function>
run_area() {
  local name=$1 fn=$2 p0=$pass f0=$fail n0=$NOT_RUN_LIST first second m log
  AREA=$name; echo "== $name"
  CUR_FAILS=""; ATTEMPT=1; $fn
  declare -F after_attempt >/dev/null && after_attempt "$name" 1
  [ $fail -eq $f0 ] && return 0
  first=$CUR_FAILS; log="$OUT/area-$(slug "$name")-again.log"
  echo "  (failed: running the area again by itself, log $log)"
  pass=$p0; fail=$f0; NOT_RUN_LIST=$n0; CUR_FAILS=""; ATTEMPT=2
  $fn > "$log" 2>&1
  declare -F after_attempt >/dev/null && after_attempt "$name" 2
  second=$CUR_FAILS
  while IFS= read -r m; do
    [ -n "$m" ] || continue
    if printf '%s' "$second" | fkey | grep -qxF "$(printf '%s' "$m" | fkey)"; then continue; fi
    unstable=$((unstable+1)); [ $pass -gt 0 ] && pass=$((pass-1))
    UNSTABLE_LIST="$UNSTABLE_LIST$name: $m"$'\n'; echo "  UNSTABLE: $m (failed, then passed)"
  done <<< "$first"
  while IFS= read -r m; do
    [ -n "$m" ] || continue
    FAILED_LIST="$FAILED_LIST$name: $m"$'\n'; echo "  FAILED AGAIN: $m"
  done <<< "$second"
}

# run_plan "<name>|<function>" ...: a name of "-" runs the function without counting it as an area (a setup step);
# a function of "-" lists the area as not run, the name carrying the reason.
run_plan() {
  local e i=0 n=$#
  for e in "$@"; do i=$((i+1))
    PLAN_LEFT=$(printf '%s\n' "$@" | tail -n $((n - i + 1)) | cut -d'|' -f1 | grep -v '^-$')
    case "$e" in
      -\|*) AREA="setup"; "${e#*|}" ;;
      *\|-) NOT_RUN_LIST="$NOT_RUN_LIST${e%|*}"$'\n' ;;
      *) run_area "${e%%|*}" "${e#*|}" ;;
    esac
  done
  PLAN_LEFT=""
}

# Stop before anything changed, with one line saying why.
suite_stop() { STOPPED=$1; echo "STOP: $1"; exit 2; }

suite_finish() {
  local code=$? rc back lines items more shown max=20 dur
  trap - EXIT INT TERM HUP
  if [ -z "$STOPPED" ]; then
    if [ $CUT = 1 ] || [ -n "$PLAN_LEFT" ]; then
      CUT=1; echo "== cut short in: ${AREA:-start}"
      while IFS= read -r a; do [ -n "$a" ] && NOT_RUN_LIST="$NOT_RUN_LIST$a (cut short)"$'\n'; done <<< "$PLAN_LEFT"
    fi
    declare -F suite_restore >/dev/null && { echo "== Putting the device back"; suite_restore; }
  fi
  back="not checked"; [ -z "$STOPPED" ] && declare -F state_back >/dev/null && back=$(state_back)
  case "$back" in yes|"not checked") ;; *) FAILED_LIST="${FAILED_LIST}End: state not put back: ${back#no: }"$'\n'; fail=$((fail+1)) ;; esac
  local h n=0
  while IFS= read -r h; do
    [ -n "$h" ] || continue; n=$((n+1)); [ $n -le $HARD_REPORTED ] && continue
    FAILED_LIST="$FAILED_LIST$h"$'\n'; fail=$((fail+1))
  done <<< "$HARD_LIST"
  dur=$(( $(date +%s) - SUITE_T0 ))
  if [ -n "$STOPPED" ]; then rc=2; RESULT="COULD NOT START: $STOPPED"
  elif [ $CUT = 1 ]; then rc=4; RESULT="CUT SHORT"
  elif [ $fail -gt 0 ]; then rc=1; RESULT="FAILED"
  elif [ $unstable -gt 0 ]; then rc=3; RESULT="UNSTABLE"
  else rc=0; RESULT="PASSED"; fi
  # A crash or ANR, and a device not put back, come first: they must be read even when the list is cut.
  items=$( { printf '%s\n' "$FAILED_LIST" | grep -E ': (crash|ANR): |^End: ' | sed 's/^/Failed: /'
             printf '%s\n' "$FAILED_LIST" | grep -vE ': (crash|ANR): |^End: ' | sed '/^$/d; s/^/Failed: /'
             printf '%s' "$UNSTABLE_LIST" | sed '/^$/d; s/^/Unstable: /'
             printf '%s' "$NOT_RUN_LIST" | sed '/^$/d; s/^/Not run: /'; } | cut -c1-160)
  {
    echo "Pocket Hinge suite: $RESULT"
    echo "Hinge ${SUITE_INFO_VERSION:-?} (${SUITE_INFO_COMMIT:-?}), ${SUITE_INFO_PKG:-?}"
    echo "APK sha256 ${SUITE_INFO_SHA:-?}"
    echo "Device ${SUITE_INFO_DEVICE:-?}, firmware ${SUITE_INFO_FIRMWARE:-?}"
    echo "Time $(date -d @"$SUITE_T0" +%H:%M 2>/dev/null || echo ?)-$(date +%H:%M), $((dur / 60)) min $((dur % 60)) s"
    echo "Battery ${SUITE_INFO_BATT0:-?} -> ${SUITE_INFO_BATT1:-?}"
    echo "Checks: $pass passed, $fail failed, $unstable unstable; not run: $(printf '%s' "$NOT_RUN_LIST" | sed '/^$/d' | wc -l | tr -d ' ')"
    lines=$(printf '%s\n' "$items" | sed '/^$/d' | wc -l | tr -d ' '); shown=$((max - 9))
    if [ "$lines" -le "$shown" ]; then printf '%s\n' "$items" | sed '/^$/d'
    else more=$((lines - shown + 1)); printf '%s\n' "$items" | sed '/^$/d' | head -n $((shown - 1)); echo "... and $more more in $OUT/suite.log"; fi
    echo "State put back: $back"
    echo "Log and pictures: $OUT"
  } > "$OUT/summary.txt"
  echo "=================================================================="
  cat "$OUT/summary.txt"
  exit $rc
}

suite_traps() {
  trap 'CUT=1; exit 4' INT TERM HUP
  trap suite_finish EXIT
}
