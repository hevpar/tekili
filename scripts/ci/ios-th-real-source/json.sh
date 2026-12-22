#!/usr/bin/env bash
set -euo pipefail
repo=$1
work=$2
native=$3
proof=$4
mkdir "$proof"
cd "$proof"
host="$native/bin/ghc"
export PATH="$native/bin:$PATH"
export CABAL_DIR="$proof/cabal-home"
mkdir "$CABAL_DIR"
export SDKROOT=$(xcrun --sdk macosx --show-sdk-path)

git init -q simplexmq
git -C simplexmq fetch --depth 1 https://github.com/simplex-chat/simplexmq.git c1830fb2dbf5a1a5cc3b56c6c65ef911a622ae6d
git -C simplexmq checkout --detach FETCH_HEAD
test "$(git -C simplexmq rev-parse HEAD)" = c1830fb2dbf5a1a5cc3b56c6c65ef911a622ae6d
git init -q aeson
git -C aeson fetch --depth 1 https://github.com/simplex-chat/aeson.git aab7b5a14d6c5ea64c64dcaee418de1bb00dcc2b
git -C aeson checkout --detach FETCH_HEAD
test "$(git -C aeson rev-parse HEAD)" = aab7b5a14d6c5ea64c64dcaee418de1bb00dcc2b
python3 "$repo/scripts/ci/ios-th-real-source/prepare-json.py" "$repo" "$proof/simplexmq" "$proof/native-probe"
cp "$repo/scripts/ci/ios-th-real-source/BadgeMain.hs" native-probe/Main.hs
cat > native-probe/real-badge-probe.cabal <<'EOF'
cabal-version: 2.4
name: real-badge-probe
version: 0.1.0.0
build-type: Simple
executable real-badge-probe
  main-is: Main.hs
  other-modules: RealBadgeOffer, RealBadgeOptions
  build-depends: base ==4.18.*, aeson ==2.2.1.0, text, time, template-haskell ==2.20.*
  default-language: Haskell2010
  ghc-options: -ddump-splices -dth-dec-file -ddump-to-file
EOF
cat > cabal.project <<'EOF'
packages: aeson native-probe
index-state: 2023-12-12T00:00:00Z
constraints: bytestring ==0.11.5.2, template-haskell ==2.20.0.0
EOF
curl --fail --location --silent --show-error --max-time 300 \
    https://downloads.haskell.org/~cabal/cabal-install-3.10.2.0/cabal-install-3.10.2.0-x86_64-darwin.tar.xz -o cabal.tar.xz
printf '%s  %s\n' cd64f2a8f476d0f320945105303c982448ca1379ff54b8625b79fb982b551d90 cabal.tar.xz | shasum -a 256 -c -
mkdir cabal-bin
tar -xJf cabal.tar.xz -C cabal-bin
cabal="$proof/cabal-bin/cabal"
test "$("$cabal" --numeric-version)" = 3.10.2.0
echo '=== Build actual pinned Aeson and extracted real BadgeOffer with native GHC ==='
"$cabal" update 2>&1 | tee cabal-update.log
"$cabal" build -j3 --with-compiler="$host" exe:real-badge-probe 2>&1 | tee native-json-build.log
exe=$("$cabal" list-bin exe:real-badge-probe)
"$exe" | tee native-json-regression.log
"$cabal" freeze --with-compiler="$host"
cp cabal.project.freeze native-plan.freeze
cp dist-newstyle/cache/plan.json native-plan.json
mkdir generated
generated=$(find native-probe dist-newstyle -type f -name RealBadgeOffer.th.hs -print -quit)
test -s "$generated"
cp "$generated" generated/RealBadgeOffer.th.hs
find native-probe dist-newstyle -type f -name '*.dump-splices' -exec cp {} generated/ \;
cat native-probe/declarations-prefix.hs generated/RealBadgeOffer.th.hs > generated/RealBadgeOffer.hs

echo '=== Try replaying real generated declaration code with native package identity checks ==='
mkdir replay
cp generated/RealBadgeOffer.hs replay/RealBadgeOffer.hs
cp native-probe/RealBadgeOptions.hs replay/
cat > replay/replay.cabal <<'EOF'
cabal-version: 2.4
name: replay
version: 0.1.0.0
build-type: Simple
library
  exposed-modules: RealBadgeOffer
  other-modules: RealBadgeOptions
  build-depends: base ==4.18.*, aeson ==2.2.1.0, text, time, template-haskell ==2.20.*
  default-language: Haskell2010
EOF
printf '%s\n' 'packages: aeson replay' 'index-state: 2023-12-12T00:00:00Z' \
    'constraints: bytestring ==0.11.5.2, template-haskell ==2.20.0.0' > replay.project
cp native-plan.freeze replay.project.freeze
set +e
"$cabal" build -j3 --project-file=replay.project --with-compiler="$host" lib:replay 2>&1 | tee native-replay.log
native_status=${PIPESTATUS[0]}
set -e
echo "$native_status" > native-replay-status.txt

echo '=== Attempt same pinned dependencies and generated input on the actual iPhoneOS compiler ==='
# Use isolated target package DB and distinct build/store paths. No host package
# files or package IDs are registered into the target database.
cross="$work/ghc-9.6.3/_build/ghc-stage1"
db="$work/ghc-9.6.3/_build/stage1/lib/package.conf.d"
printf '#!/bin/sh\nexec /bin/sh "%s" "$@"\n' "$cross" > "$work/target-ghc"
printf '#!/bin/sh\nexec "%s" --global-package-db="%s" "$@"\n' \
    "$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg" "$db" > "$work/target-ghc-pkg"
chmod +x "$work/target-ghc" "$work/target-ghc-pkg"
mkdir target-store
unset SDKROOT
set +e
"$cabal" build -j3 --project-file=replay.project --builddir="$proof/target-dist" \
    --store-dir="$proof/target-store" --with-compiler="$work/target-ghc" \
    --with-hc-pkg="$work/target-ghc-pkg" --with-hsc2hs="$native/bin/hsc2hs" \
    --hsc2hs-option=--cross-compile --hsc2hs-option="--cc=$work/toolchain/aarch64-apple-ios-clang" \
    lib:replay 2>&1 | tee target-json-build.log
target_status=${PIPESTATUS[0]}
set -e
echo "$target_status" > target-json-status.txt
if [[ -f target-dist/cache/plan.json ]]; then cp target-dist/cache/plan.json target-plan.json; fi
if ((target_status != 0 || native_status != 0)); then
    echo "JSON replay incomplete: native=$native_status target=$target_status" >&2
    exit 1
fi
find target-dist -name 'libHSreplay*.a' -exec python3 "$repo/scripts/ios/verify-device-archives.py" {} + | tee target-json-archive.log
grep -q 'ARM64 iPhoneOS objects' target-json-archive.log
echo 'Target JSON source compiled; target runtime equivalence still requires an appropriate execution environment.'
