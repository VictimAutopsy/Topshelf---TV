#!/usr/bin/env python3
"""What the TV has been saying, in one page.

    python3 tools/report.py            the latest day's flight summary against the targets, the day before for
                                       comparison, the latest self-check, and the glitch/crash reports since then
    python3 tools/report.py 2026-12-08 a given day (and the day before)
    python3 tools/report.py --csv DIR  also write the health dashboard's CSV rows for that day into DIR

Reads ../topshelf-updates/reports (or $UPDATES_REPO/reports). Plain text, nothing sent anywhere.
"""
import glob, json, os, statistics, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REP = os.path.join(os.environ.get("UPDATES_REPO", os.path.join(ROOT, "..", "topshelf-updates")), "reports")

# the targets Chad set (daily check-up)
TARGETS = [
    ("Home button back to TopShelf (p90)", "back to TopShelf", "p90", 300, "ms"),
    ("Fresh start (median)", "fresh start", "median", 3000, "ms"),
    ("Channel first picture (median)", "first picture · live channel", "median", 1500, "ms"),
    ("Channel first picture (p90)", "first picture · live channel", "p90", 3000, "ms"),
    # (no target set for these two: shown so a slow start isn't missed)
    ("Movie or episode first picture (median)", "first picture · movie or episode", "median", None, "ms"),
    ("Continue watching first picture (median)", "first picture · continue watching", "median", None, "ms"),
]
BAD_WORDS = ("crash", "freeze", "closed", "killed", "not responding", "anr")


def load(p):
    try:
        with open(p) as f:
            return json.load(f)
    except Exception:
        return None


def days():
    return sorted(os.path.basename(p)[:10] for p in glob.glob(os.path.join(REP, "flight", "*-tv.json")))


def flight(day):
    return load(os.path.join(REP, "flight", day + "-tv.json"))


def summary(d):
    """the figures the check-up compares, from one day's flight summary"""
    out = {}
    t = d.get("times", {})
    for label, key, stat, target, unit in TARGETS:
        v = t.get(key, {}).get(stat)
        out[label] = (v, target, unit, t.get(key, {}).get("n", 0))
    w = d.get("watch", {}).get("live channel", {})
    if w.get("watchedMs"):
        pct = 100 * w.get("stalledMs", 0) / w["watchedMs"]
        out["Live TV frozen (share of watching)"] = (round(pct, 2), 0.5, "%", w.get("stalls", 0))
    fr = {k: v for k, v in d.get("frames", {}).items() if k != "other" and v.get("frames", 0) >= 200}
    if fr:
        worst = min(fr, key=lambda k: 1 - fr[k]["late"] / fr[k]["frames"])
        pct = 100 * (1 - fr[worst]["late"] / fr[worst]["frames"])
        out["Weakest screen on time (" + worst + ")"] = (round(pct, 1), 95, "% ≥", fr[worst]["frames"])
    bad = sum(v for k, v in d.get("counts", {}).items()
              if any(b in k.lower() for b in BAD_WORDS) and not k.lower().startswith("live"))  # "live freeze" is a stream, not the app
    out["Crashes, freezes, closures"] = (bad, 0, "", None)
    for key, label, target in (("memOnScreenMB", "Memory on screen (median)", 400), ("memBackgroundMB", "Memory in the background (median)", 350)):
        a = d.get(key) or []
        if a:
            out[label] = (round(statistics.median(a)), target, "MB", len(a))
    return out


def met(label, v, target, unit):
    if v is None or target is None:
        return "  —  "
    if unit.startswith("% ≥"):
        return " met " if v >= target else "MISSED"
    return " met " if v <= target else "MISSED"


def show_day(day, prev):
    d = flight(day)
    if not d:
        print("No flight summary for", day)
        return None
    p = flight(prev) if prev else None
    s, ps = summary(d), (summary(p) if p else {})
    print(f"== {day}  (TV on {d.get('version')})" + (f"   compared with {prev} ({p.get('version')})" if p else ""))
    for label, (v, target, unit, n) in s.items():
        was = ps.get(label, (None,))[0]
        u = unit.replace("% ≥", "%")
        change = "" if was is None or v is None else f"   was {was}{u}"
        cnt = f"  [{n}]" if n else ""
        value = "none that day" if v is None else f"{v}{u}"
        goal = "" if target is None else f" (target {target}{u})"
        print(f"  {met(label, v, target, unit):^6}  {label}: {value}{goal}{cnt}{change}")
    sf = d.get("slowFrames", {})
    if sf:
        top = sorted(sf.items(), key=lambda kv: -kv[1].get("ms", 0))[:5]
        print("  Slowest frames by where the time went:")
        for k, v in top:
            print(f"    {k}: {v.get('n')} frames, worst {v.get('worst')} ms")
    return d


def latest_selfcheck():
    fs = sorted(glob.glob(os.path.join(REP, "selfcheck", "*.json")))
    if not fs:
        return
    d = load(fs[-1])
    if not d:
        return
    print(f"== Self-check {d.get('version')} ({os.path.basename(fs[-1])[:16]}, {'finished' if d.get('finished') else 'stopped'})")
    for s in d.get("steps", []):
        if "screen" not in s:
            print(f"  (stopped: {s.get('stopped', '?')})")
            continue
        flag = "" if s.get("onTimePct", 100) >= 95 else "   <— under 95%"
        print(f"  {s['screen']:<12} {s.get('onTimePct')}% on time, appeared in {s.get('appearMs')} ms, {s.get('memoryMB')} MB{flag}")
    for e in d.get("events", []):
        if "busy:" in e or "freeze:" in e or ("slow frame" in e and _ms(e) >= 250):
            print("   ", e[:200])


def _ms(e):
    try:
        return int(e.split("slow frame: ")[1].split(" ms")[0])
    except Exception:
        return 0


def recent_reports(since):
    fs = sorted(f for f in glob.glob(os.path.join(REP, "*")) if os.path.isfile(f) and os.path.basename(f)[:10] >= since
                and ("glitch" in f or "crash" in f))
    if not fs:
        print(f"== No glitch or crash reports since {since}")
        return
    print(f"== Glitch and crash reports since {since}")
    for f in fs:
        name = os.path.basename(f)
        if f.endswith(".json"):
            d = load(f) or {}
            ev = d.get("events", [])
            note = d.get("note", "")
            print(f"  {name}" + (f"  note: {note!r}" if note else ""))
            for e in ev:
                if any(k in e for k in ("busy:", "freeze:", "error", "couldn't", "screen: a second")):
                    print("     ", e.splitlines()[0][:180])
            for e in ev[-6:]:
                print("      …", e.splitlines()[0][:160])
        else:
            with open(f, errors="replace") as fh:
                first = fh.readline().strip()
            print(f"  {name}: {first[:200]}")


def csv_rows(day, d, out):
    os.makedirs(out, exist_ok=True)
    w = d.get("watch", {}).get("live channel", {})
    rows = {
        "channel_start.csv": [f"{day},{x}" for x in d.get("times", {}).get("first picture · live channel", {}).get("samples", [])],
        "screen_use.csv": [f"{day},{k},{v / 60000:.1f}" for k, v in d.get("screenMs", {}).items()],
        "memory.csv": [],
        "live_watching.csv": [],
    }
    for key, where in (("memOnScreenMB", "on screen"), ("memBackgroundMB", "in the background")):
        a = d.get(key) or []
        if a:
            rows["memory.csv"].append(f"{day},{where},{min(a)},{round(statistics.median(a))},{max(a)}")
    if w.get("watchedMs"):
        rows["live_watching.csv"].append(f"{day},{d.get('version')},{round(w['watchedMs'] / 60000)},{w.get('stalledMs', 0) / 60000:.1f},{100 * w.get('stalledMs', 0) / w['watchedMs']:.2f},{w.get('stalls', 0)}")
    for name, lines in rows.items():
        with open(os.path.join(out, name), "w") as f:
            f.write("\n".join(lines) + ("\n" if lines else ""))
    print(f"== Dashboard rows for {day} written to {out} (append them to the dashboard's CSVs; the scorecard is by hand)")


def main():
    args = sys.argv[1:]
    out = None
    if "--csv" in args:
        i = args.index("--csv"); out = args[i + 1]; del args[i:i + 2]
    ds = days()
    if not ds:
        print("No flight summaries in", REP); return
    day = args[0] if args else ds[-1]
    prev = max((x for x in ds if x < day), default=None)
    d = show_day(day, prev)
    print()
    latest_selfcheck()
    print()
    recent_reports(day)
    if out and d:
        print(); csv_rows(day, d, out)


if __name__ == "__main__":
    main()
