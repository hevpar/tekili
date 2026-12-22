#!/usr/bin/env bash
set -euo pipefail
mkdir "$work/accept-fixture"
cp "$recipe/fixtures/"* "$work/accept-fixture/"
cd "$work/accept-fixture"
shasum -a 256 -c SHA256SUMS
export TEKILI_TARGET_AESON_UNIT=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["aeson"])' "$proof/target-selected-units.json")
export TEKILI_TARGET_TEXT_UNIT=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["text"])' "$proof/target-selected-units.json")
args=()
while IFS= read -r db; do args+=(-package-db "$db"); done < "$proof/target-db-paths.txt"
# The driver is a host executable linked to the archived cross GHC API.
# Its libdir is the target compiler settings; no host library enters the target DB.
"$work/ios-hook-driver" "$target_lib" -v2 -fobject-code -fllvm -no-link -hide-all-packages \
  "${args[@]}" -package base -package time -package template-haskell \
  -package-id "$TEKILI_TARGET_TEXT_UNIT" -package-id "$TEKILI_TARGET_AESON_UNIT"
for file in RealBadgeOffer.o Main.o RealBadgeOptions.o; do
  test "$(xcrun lipo -archs "$file")" = arm64
  xcrun vtool -show-build "$file" | tee "$proof/$file.platform"
  grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$proof/$file.platform"
  grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$proof/$file.platform"
  cp "$file" "$proof/"
done
shasum -a 256 RealBadgeOffer.o Main.o RealBadgeOptions.o > "$proof/accept-SHA256SUMS"
echo 'TARGET_AST_CODEGEN_PASS; target device/runtime equivalence remains unverified.'
