#!/usr/bin/env bash
# Watch a GitHub Actions run for a commit, then print the result.
#   - failed:  the compiler/Gradle errors from the failed job's log
#   - success: the artifacts (APK) and, with --download DIR, saves + unzips them
# The token is sent to curl through a config on stdin, never on the command line.
#
# Usage: GITHUB_TOKEN=ghp_xxx scripts/ci-watch.sh [--repo owner/name] [--sha SHA]
#          [--workflow "Android Native APK"] [--download DIR] [--timeout SECONDS]
# Needs: curl, jq (Termux: pkg install jq). GH_API overrides the API base (tests).
set -euo pipefail

REPO="${GITHUB_REPOSITORY:-humaninindia99-bot/easy-dev}"
SHA=""; WORKFLOW="Android Native APK"; DL=""; TIMEOUT=1800
API="${GH_API:-https://api.github.com}"
TOKEN="${GITHUB_TOKEN:-${GH_TOKEN:-}}"
while [ $# -gt 0 ]; do
  case "$1" in
    --repo) REPO="${2:?}"; shift 2 ;;
    --sha) SHA="${2:?}"; shift 2 ;;
    --workflow) WORKFLOW="${2:?}"; shift 2 ;;
    --download) DL="${2:?}"; shift 2 ;;
    --timeout) TIMEOUT="${2:?}"; shift 2 ;;
    -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done
[ -n "$TOKEN" ] || { echo "Set GITHUB_TOKEN (needs repo/Actions read access)." >&2; exit 1; }
command -v curl >/dev/null || { echo "curl is required." >&2; exit 1; }
if ! command -v jq >/dev/null; then
  if command -v pkg >/dev/null; then echo "Installing jq (Termux)..."; pkg install -y jq >/dev/null; fi
  command -v jq >/dev/null || { echo "jq is required (Termux: pkg install jq)." >&2; exit 1; }
fi
[ -n "$SHA" ] || SHA="$(git rev-parse HEAD)"

api() { # api PATH [curl args...]   (auth header via stdin config, not argv)
  local path="$1"; shift
  printf 'header = "Authorization: Bearer %s"\nheader = "Accept: application/vnd.github+json"\n' "$TOKEN" \
    | curl -fsS -K - "$@" "$API$path"
}

api "/repos/$REPO" >/dev/null 2>&1 || { echo "Cannot read $REPO with this token (bad/expired token, or no access to the repo)." >&2; exit 1; }
echo "==> Waiting for the '$WORKFLOW' run of ${SHA:0:7} in $REPO"
RUN=""; started=$(date +%s)
for _ in $(seq 1 24); do   # up to ~2 minutes for the run to appear
  RUN="$(api "/repos/$REPO/actions/runs?head_sha=$SHA&per_page=30" \
    | jq -c --arg w "$WORKFLOW" '[.workflow_runs[] | select(.name==$w)] | sort_by(.created_at) | last // empty')" || RUN=""
  [ -n "$RUN" ] && break
  sleep 5
done
if [ -z "$RUN" ]; then
  echo "No '$WORKFLOW' run started for this commit." >&2
  echo "That workflow only runs when packages/mobile-native/** (or its workflow file) changes." >&2
  echo "Start it by hand: https://github.com/$REPO/actions  ->  $WORKFLOW  ->  Run workflow." >&2
  exit 3
fi
RID="$(jq -r .id <<<"$RUN")"; URL="https://github.com/$REPO/actions/runs/$RID"
echo "    run #$RID  $URL"

last=""
while :; do
  info="$(api "/repos/$REPO/actions/runs/$RID")"
  status="$(jq -r .status <<<"$info")"; conclusion="$(jq -r '.conclusion // ""' <<<"$info")"
  now="$status ${conclusion}"; [ "$now" = "$last" ] || { echo "    [$(( $(date +%s) - started ))s] $now"; last="$now"; }
  [ "$status" = "completed" ] && break
  [ $(( $(date +%s) - started )) -lt "$TIMEOUT" ] || { echo "Timed out after ${TIMEOUT}s. Still running: $URL" >&2; exit 4; }
  sleep "${POLL:-15}"
done

if [ "$conclusion" != "success" ]; then
  echo "==> BUILD FAILED ($conclusion)   $URL"
  jobs="$(api "/repos/$REPO/actions/runs/$RID/jobs?per_page=50")"
  jq -r '.jobs[] | select(.conclusion=="failure") | "\(.id)\t\(.name)"' <<<"$jobs" | while IFS=$'\t' read -r jid jname; do
    echo "--- job: $jname"
    jq -r --argjson id "$jid" '.jobs[] | select(.id==$id) | .steps[] | select(.conclusion=="failure") | "failed step: \(.name)"' <<<"$jobs"
    # Logs redirect to a blob host; curl drops the auth header there (no token leak).
    log="$(api "/repos/$REPO/actions/jobs/$jid/logs" -L 2>/dev/null | sed -E 's/^[0-9T:.Z-]+ //')" || log=""
    if [ -z "$log" ]; then echo "(could not read the job log; open $URL)"; continue; fi
    errs="$(grep -E '^e: |error:|What went wrong|FAILED|Unresolved reference|Could not resolve|Type mismatch' <<<"$log" | awk '!seen[$0]++' | head -40 || true)"
    if [ -n "$errs" ]; then echo "$errs"; grep -A4 -m1 'What went wrong' <<<"$log" | tail -n +2 || true; else echo "(no known error pattern; last log lines)"; tail -n 25 <<<"$log"; fi
  done
  exit 1
fi

echo "==> BUILD OK   $URL"
arts="$(api "/repos/$REPO/actions/runs/$RID/artifacts")"
jq -r '.artifacts[] | "    artifact: \(.name)  \((.size_in_bytes/1048576*10|round)/10) MB"' <<<"$arts"
if [ -n "$DL" ]; then
  mkdir -p "$DL"
  jq -r '.artifacts[] | "\(.id)\t\(.name)"' <<<"$arts" | while IFS=$'\t' read -r aid aname; do
    zip="$DL/$aname.zip"
    api "/repos/$REPO/actions/artifacts/$aid/zip" -L -o "$zip"
    if command -v unzip >/dev/null; then unzip -oq "$zip" -d "$DL/$aname" && echo "    saved: $DL/$aname/"; else echo "    saved: $zip (install unzip to extract)"; fi
  done
  apk="$(find "$DL" -name '*.apk' 2>/dev/null | head -1)"
  [ -z "$apk" ] || { echo "    APK: $apk"; command -v termux-open >/dev/null && echo "    install it: termux-open \"$apk\""; }
fi
exit 0
