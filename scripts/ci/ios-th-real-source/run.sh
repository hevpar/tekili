#!/usr/bin/env bash
set -euo pipefail
repo=$(pwd)
source "$repo/scripts/ci/ios-th-real-source/prepare.sh"

# Both experiments are independent. Retain the first actual failure in each;
# run the second even if the first fails.
set +e
bash "$repo/scripts/ci/ios-th-real-source/embed.sh" "$repo" "$work" "$native" "$proof/embed" \
    2>&1 | tee "$proof/embed.log"
embed_status=${PIPESTATUS[0]}
bash "$repo/scripts/ci/ios-th-real-source/json.sh" "$repo" "$work" "$native" "$proof/json" \
    2>&1 | tee "$proof/json.log"
json_status=${PIPESTATUS[0]}
set -e
printf 'embed=%s\njson=%s\n' "$embed_status" "$json_status" | tee "$proof/status.txt"
# Keep only evidence, source snippets and generated objects; never upload
# full build trees, dependency stores, downloads or native compiler caches.
out="$RUNNER_TEMP/th-real-source-evidence"
mkdir "$out"
cp "$proof/"*.txt "$proof/"*.log "$out/" 2>/dev/null || true
for name in embed json; do
    mkdir "$out/$name"
    if [[ -d "$proof/$name" ]]; then
        find "$proof/$name" -maxdepth 1 -type f \( -name '*.log' -o -name '*.txt' -o -name '*.hs' \
            -o -name '*.raw' -o -name '*.o' -o -name '*.conf' -o -name '*.json' -o -name '*.freeze' \
            -o -name '*SHA256SUMS' \) -exec cp {} "$out/$name/" \;
        if [[ -d "$proof/$name/generated" ]]; then cp -R "$proof/$name/generated" "$out/$name/"; fi
        if [[ -d "$proof/$name/native-probe" ]]; then cp "$proof/$name/native-probe/"*.hs "$out/$name/"; fi
    fi
done
test "$embed_status" -eq 0 && test "$json_status" -eq 0
