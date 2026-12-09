#!/usr/bin/env python3
"""Ask TopShelf on Chad's TV for a look (see RemoteLook.java; Settings › System › Let Claude look).

    python3 tools/ask-tv.py look live [d4r2]   show a screen (home movies series sports standings live settings title),
                                               optionally moved with arrows, and take its picture
    python3 tools/ask-tv.py selfcheck          run the self-check
    python3 tools/ask-tv.py events             send the recent events (comes back within a few minutes, any time)
    add --wait 30 to wait up to 30 minutes for the answer (default 20; 0 = don't wait)

The TV reads requests/pending.json in the private updates repository every 3 minutes, and only shows a screen at a
quiet moment (nothing playing, no button for 25 s), so a look can take a while — or not come while Chad is watching.
Answers land in reports/requests/<id>… (a .json, and .jpg pictures for a look).
"""
import json, os, subprocess, sys, time, datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = os.environ.get("UPDATES_REPO", os.path.join(ROOT, "..", "topshelf-updates"))
SCREENS = ("home", "movies", "series", "sports", "standings", "live", "settings", "title")


def git(*a, check=True):
    return subprocess.run(["git", "-C", REPO] + list(a), capture_output=True, text=True, check=check)


def main():
    args = sys.argv[1:]
    wait = 20
    if "--wait" in args:
        i = args.index("--wait"); wait = int(args[i + 1]); del args[i:i + 2]
    if not args or args[0] not in ("look", "selfcheck", "events"):
        print(__doc__); sys.exit(2)
    what = args[0]
    req = {"do": what}
    if what == "look":
        screen = args[1] if len(args) > 1 else "home"
        if screen not in SCREENS:
            sys.exit(f"screen must be one of {', '.join(SCREENS)}")
        req["screen"] = screen
        if len(args) > 2:
            req["keys"] = args[2]
    rid = "r" + datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%d%H%M%S")
    req["id"] = rid
    req["asked"] = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%MZ")

    git("pull", "-q", "--rebase", "origin", "main")
    path = os.path.join(REPO, "requests", "pending.json")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    try:
        cur = json.load(open(path)).get("requests", [])
    except Exception:
        cur = []
    cur = (cur + [req])[-12:]          # (the TV remembers which ones it did; old ones only need to stay a little while)
    json.dump({"requests": cur}, open(path, "w"), indent=1)
    git("add", "requests/pending.json")
    git("commit", "-q", "-m", f"Request {rid}: {what} {req.get('screen', '')}".strip())
    for t in range(4):
        if git("push", "-q", "origin", "HEAD:main", check=False).returncode == 0:
            break
        time.sleep(2); git("pull", "-q", "--rebase", "origin", "main")
    else:
        sys.exit("couldn't push the request")
    print(f"Asked: {rid} ({what} {req.get('screen', '')} {req.get('keys', '')})".rstrip())
    if wait <= 0:
        return
    end = time.time() + wait * 60
    while time.time() < end:
        time.sleep(30)
        git("pull", "-q", "--rebase", "origin", "main", check=False)
        d = os.path.join(REPO, "reports", "requests")
        got = sorted(f for f in os.listdir(d) if f.startswith(rid)) if os.path.isdir(d) else []
        if what == "selfcheck":
            sc = os.path.join(REPO, "reports", "selfcheck")
            got = [f for f in sorted(os.listdir(sc)) if f.endswith(".json") and os.path.getmtime(os.path.join(sc, f)) > end - wait * 60] if os.path.isdir(sc) else []
            d = sc
        if any(f.endswith(".json") for f in got):
            time.sleep(20); git("pull", "-q", "--rebase", "origin", "main", check=False)      # (its pictures land around the same time)
            for f in sorted(os.listdir(d)):
                if f.startswith(rid) or f in got:
                    print("  ", os.path.join(d, f))
            return
    print(f"No answer within {wait} minutes (the TV may be in use, off, or the setting off). It stays asked: the TV "
          f"does it at its next quiet moment; look for reports/requests/{rid}* later.")


if __name__ == "__main__":
    main()
