#!/usr/bin/env bash
# One command from changed source to an update the TV offers:
#   tools/release.sh "what's new, in plain words" [-m "commit message"]
# It pulls both repositories (keeping your changes), takes the version from latest.json "next", runs the checks,
# builds, commits what changed (app/, tools/, CLAUDE.md, build-local.sh), pushes — and if another chat pushed
# meanwhile, pulls and builds again — then publishes with the safety net. Stops, saying why, at the first problem.
# The android.jar: $TOPSHELF_SDK, else ../sdk/android.jar (fetched there the first time).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REPO="${UPDATES_REPO:-$ROOT/../topshelf-updates}"
NOTES="${1:-}"; shift || true
MSG=""
while [ $# -gt 0 ]; do case "$1" in -m) MSG="$2"; shift 2;; *) echo "unknown option $1" >&2; exit 2;; esac; done
[ -n "$NOTES" ] || { echo "usage: tools/release.sh \"what's new\" [-m \"commit message\"]" >&2; exit 2; }
stop() { echo "Not released: $1" >&2; exit 1; }

SDK="${TOPSHELF_SDK:-$ROOT/../sdk/android.jar}"
if [ ! -s "$SDK" ] || [ "$(stat -c %s "$SDK")" -lt 1000000 ]; then
  mkdir -p "$(dirname "$SDK")"
  echo "Fetching android.jar (API 34)…"
  curl -sSL -o "$SDK" https://raw.githubusercontent.com/Sable/android-platforms/master/android-34/android.jar || stop "couldn't fetch android.jar"
  [ "$(stat -c %s "$SDK")" -gt 1000000 ] || stop "android.jar didn't download (got $(stat -c %s "$SDK") bytes)"
fi
for t in aapt zipalign apksigner javac; do command -v $t >/dev/null || stop "$t is missing: sudo apt install aapt dalvik-exchange zipalign apksigner openjdk-17-jdk"; done
[ -d "$REPO/.git" ] || stop "the updates repository isn't at $REPO (clone TopShelf-Updates there)"

sync() {
  git -C "$ROOT" pull -q --rebase --autostash origin main || stop "couldn't pull the source (resolve the conflict, then run again)"
  git -C "$REPO" pull -q --rebase origin main || stop "couldn't pull the updates repository"
}
build() {
  NEXT=$(python3 -c "import json;d=json.load(open('$REPO/latest.json'));print(d.get('next', d['code']+1))")
  echo "Checks…"
  out=$(bash "$ROOT/tools/checks/run-all.sh" "$SDK" 2>&1) || { echo "$out" | grep -v JAVA_ | tail -15 >&2; stop "the checks failed"; }
  echo "$out" | tail -1
  echo "Building 1.0.$NEXT…"
  (cd "$ROOT" && bash build-local.sh "$SDK" "$NEXT" >/tmp/topshelf-build.log 2>&1) || { tail -20 /tmp/topshelf-build.log >&2; stop "the build failed"; }
}

sync
build
cd "$ROOT"
git add -A app tools CLAUDE.md build-local.sh 2>/dev/null || true
if ! git diff --cached --quiet; then git commit -q -m "${MSG:-TopShelf 1.0.$NEXT: $NOTES}"; fi
# push; if GitHub moved on meanwhile, take its changes and build again (the app must be built from what's on GitHub)
for try in 1 2 3; do
  if git push -q origin HEAD:main 2>/dev/null; then break; fi
  [ "$try" = 3 ] && stop "couldn't push the source (tried 3 times)"
  echo "GitHub has newer source: pulling and building again…"
  sync; build
done
out=$(TOPSHELF_SDK="$SDK" bash "$ROOT/tools/publish-update.sh" "$NOTES" 2>&1) || { echo "$out" | grep -v JAVA_ >&2; stop "publishing failed"; }
echo "$out" | grep -v "JAVA_\|DeprecationWarning\|utcnow\|^remote:" || true
