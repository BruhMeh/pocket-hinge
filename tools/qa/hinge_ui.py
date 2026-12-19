"""Small parsers for tools/qa/regression.sh: a uiautomator dump and `dumpsys window windows`.

Usage:
  hinge_ui.py find <ui.xml> <label>          centre "x y" of the first node whose text or content-desc is <label>
  hinge_ui.py text <ui.xml> <label>          1 if a node's text contains <label>, else 0
  hinge_ui.py value <ui.xml> <label>         the text of the first node below the node labelled <label>
  hinge_ui.py overflow <ui.xml> <w> <h>      texts whose bounds leave the screen, one per line
  hinge_ui.py window <windows.txt> <pkg> <display>   1 if <pkg> has a visible window on <display>, else 0
  hinge_ui.py hot <ps.txt> <pct>             root processes above <pct> % CPU started for Hinge, one per line
"""
import re
import sys

BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def nodes(path):
    xml = open(path, encoding="utf-8", errors="replace").read()
    for m in re.finditer(r"<node ([^>]*)>", xml):
        attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = BOUNDS.match(attrs.get("bounds", ""))
        if b:
            attrs["box"] = tuple(int(v) for v in b.groups())
            yield attrs


def find(path, label):
    for n in nodes(path):
        if label in (n.get("text"), n.get("content-desc")):
            x1, y1, x2, y2 = n["box"]
            return f"{(x1 + x2) // 2} {(y1 + y2) // 2}"
    return ""


def value(path, label):
    seen = False
    for n in nodes(path):
        if seen and n.get("text"):
            return n["text"]
        if label in (n.get("text"), n.get("content-desc")):
            seen = True
    return ""


def overflow(path, w, h):
    out = []
    for n in nodes(path):
        t = n.get("text")
        x1, y1, x2, y2 = n["box"]
        if t and (x1 < 0 or x2 > w or (x2 - x1) <= 0):
            out.append(f"{t} {n['bounds']}")
    return out


def window(path, pkg, display):
    text = open(path, encoding="utf-8", errors="replace").read()
    for block in re.split(r"\n  Window #\d+ ", text):
        head = block.split("\n", 1)[0]
        name = re.search(r"Window\{\w+ u\d+ ([^}]+)\}", head)
        if not name or name.group(1).split("/")[0].strip() != pkg:
            continue
        if re.search(rf"mDisplayId={display}\b", block) and "isVisible=true" in block:
            return 1
    return 0


def hot(path, pct):
    """From `ps -A -o PID,PPID,USER,%CPU,ARGS`: root processes above pct % CPU (lifetime average) that Hinge started,
    that is whose own or an ancestor's command line names pockethinge, or that run under xsud (AYANEO's root daemon)."""
    procs = {}
    for line in open(path, encoding="utf-8", errors="replace").read().splitlines()[1:]:
        f = line.split(None, 4)
        if len(f) < 4 or not f[0].isdigit():
            continue
        procs[f[0]] = (f[1], f[2], float(f[3]) if f[3].replace(".", "", 1).isdigit() else 0.0, f[4] if len(f) > 4 else "")
    out = []
    for pid, (ppid, user, cpu, args) in procs.items():
        if user != "root" or cpu <= pct:
            continue
        chain, p = [args], ppid
        for _ in range(6):
            if p not in procs:
                break
            chain.append(procs[p][3])
            p = procs[p][0]
        # The process itself or a parent (skip the daemon's own line: xsud spinning is not Hinge's).
        if any("pockethinge" in a for a in chain) or any(a.split()[:1] == ["xsud"] or a.endswith("/xsud") for a in chain[1:]):
            out.append(f"{pid} {cpu:g}% {args}")
    return out


if __name__ == "__main__":
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == "find":
        print(find(args[0], args[1]))
    elif cmd == "text":
        print(1 if any(args[1] in (n.get("text") or "") for n in nodes(args[0])) else 0)
    elif cmd == "value":
        print(value(args[0], args[1]))
    elif cmd == "overflow":
        print("\n".join(overflow(args[0], int(args[1]), int(args[2]))))
    elif cmd == "window":
        print(window(args[0], args[1], args[2]))
    elif cmd == "hot":
        print("\n".join(hot(args[0], float(args[1]))))
    else:
        sys.exit(f"unknown command {cmd}")
