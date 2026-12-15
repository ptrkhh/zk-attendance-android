#!/usr/bin/env bash
# Cross-check of the Kotlin reads against pyzk-plus: tools/crosscheck.sh HOST [PORT] [COMMKEY]
#
# Runs zkdump (Kotlin) and tools/pyzk_dump.py on the same terminal and compares the two dumps. Both are read-only.
# The dumps hold names and punches: they exist only in a temporary directory that is deleted on exit, and this script
# prints only line counts, timings and the result, never a line of them.
set -euo pipefail

host=${1:?usage: crosscheck.sh HOST [PORT] [COMMKEY]}
port=${2:-4370}
key=${3:-0}
root=$(cd "$(dirname "$0")/.." && pwd)

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

(cd "$root" && ./gradlew -q :core:installDist)

# a tool's failure is reported by exception class only: its messages could hold a line of data
failed() { echo "crosscheck FAILED: $1 did not finish ($(tail -n 1 "$tmp/$2.err" | cut -d: -f1))"; exit 1; }

start=$(date +%s%N)
"$root/core/build/install/core/bin/core" "$host" "$port" "$key" >"$tmp/kotlin.txt" 2>"$tmp/kotlin.err" || failed zkdump kotlin
end=$(date +%s%N)
"$root/.venv/bin/python" -I -B "$root/tools/pyzk_dump.py" "$host" "$port" "$key" >"$tmp/pyzk.txt" 2>"$tmp/pyzk.err" || failed pyzk_dump pyzk

for t in kotlin pyzk; do
    echo "$t: $(grep -c '^user,' "$tmp/$t.txt" || true) users, $(grep -c '^punch,' "$tmp/$t.txt" || true) punches"
done
echo "kotlin dump: $(( (end - start) / 1000000 )) ms"

differing=$(diff "$tmp/kotlin.txt" "$tmp/pyzk.txt" | grep -c '^[<>]' || true)
if [ "$differing" -eq 0 ]; then
    echo "crosscheck ok"
else
    echo "crosscheck FAILED: $differing differing lines"
    exit 1
fi
