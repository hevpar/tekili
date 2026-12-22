#!/usr/bin/env bash
set -euo pipefail
root="$work/target-packages"
mkdir "$root" "$root/cabal-home" "$root/cabal-bin"
export CABAL_DIR="$root/cabal-home"
cd "$root"
curl --fail --location --silent --show-error --max-time 360 https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-src.tar.xz -o ghc-src.tar.xz
printf '%s  %s\n' dfcde67b4aa550a0b8a1a9bb8105835dc999fad6397cce33d72fd55d21eb77f5 ghc-src.tar.xz | shasum -a 256 -c -
tar -xJf ghc-src.tar.xz ghc-9.6.3/libraries ghc-9.6.3/mk/system-cxx-std-lib-1.0.conf.in
export root
bash "$recipe/register-system-cxx.sh" 2>&1 | tee "$proof/cxx-registration.log"
curl --fail --location --silent --show-error --max-time 240 https://downloads.haskell.org/~cabal/cabal-install-3.10.2.0/cabal-install-3.10.2.0-x86_64-darwin.tar.xz -o cabal.tar.xz
printf '%s  %s\n' cd64f2a8f476d0f320945105303c982448ca1379ff54b8625b79fb982b551d90 cabal.tar.xz | shasum -a 256 -c -
tar -xJf cabal.tar.xz -C cabal-bin
cabal="$root/cabal-bin/cabal"
test "$("$cabal" --numeric-version)" = 3.10.2.0
git init -q aeson
git -C aeson fetch --depth 1 https://github.com/simplex-chat/aeson.git aab7b5a14d6c5ea64c64dcaee418de1bb00dcc2b
git -C aeson checkout --detach FETCH_HEAD
test "$(git -C aeson rev-parse HEAD)" = aab7b5a14d6c5ea64c64dcaee418de1bb00dcc2b
cat > cabal.project <<'EOF'
packages:
  aeson
  ghc-9.6.3/libraries/bytestring
  ghc-9.6.3/libraries/text
  ghc-9.6.3/libraries/binary
  ghc-9.6.3/libraries/containers/containers
  ghc-9.6.3/libraries/exceptions
  ghc-9.6.3/libraries/filepath
  ghc-9.6.3/libraries/mtl
  ghc-9.6.3/libraries/parsec
  ghc-9.6.3/libraries/stm
  ghc-9.6.3/libraries/time
  ghc-9.6.3/libraries/transformers
  ghc-9.6.3/libraries/unix
index-state: 2023-12-11T23:46:17Z
tests: False
benchmarks: False
shared: False
library-profiling: False
EOF
cp "$recipe/target.project.freeze" cabal.project.freeze
cp cabal.project cabal.project.freeze "$proof/"
"$cabal" update
args=(--with-compiler="$work/target-ghc" --with-hc-pkg="$work/target-ghc-pkg"
  --with-gcc="$work/toolchain/aarch64-apple-ios-clang"
  --with-ar="$(xcrun --sdk iphoneos --find ar)" --with-ld="$(xcrun --sdk iphoneos --find ld)"
  --with-hsc2hs="$boot/bin/hsc2hs" --hsc2hs-option=--cross-compile
  --hsc2hs-option="--cc=$work/toolchain/aarch64-apple-ios-clang" -j2)
# First attempt independently solvable bytestring/text without Aeson or unix.
cat > base.project <<'EOF'
packages:
  ghc-9.6.3/libraries/bytestring
  ghc-9.6.3/libraries/text
  ghc-9.6.3/libraries/binary
index-state: 2023-12-11T23:46:17Z
tests: False
benchmarks: False
shared: False
library-profiling: False
EOF
cp cabal.project.freeze base.project.freeze
"$cabal" build "${args[@]}" --project-file=base.project --dry-run lib:bytestring lib:text 2>&1 | tee "$proof/base-plan.log"
cp dist-newstyle/cache/plan.json "$proof/base-plan.json"
"$cabal" build "${args[@]}" --project-file=base.project lib:bytestring lib:text 2>&1 | tee "$proof/target-bytestring-text.log"
cp dist-newstyle/cache/plan.json "$proof/base-plan.json"
python3 "$recipe/audit-target.py" "$root" "$work" "$proof" "$repo" base
# Save actual target solver plan before compiling the full dependency closure.
"$cabal" build "${args[@]}" --dry-run lib:aeson 2>&1 | tee "$proof/target-plan.log"
cp dist-newstyle/cache/plan.json "$proof/target-plan.json"
"$cabal" build "${args[@]}" lib:aeson 2>&1 | tee "$proof/target-aeson.log"
cp dist-newstyle/cache/plan.json "$proof/target-plan.json"
python3 "$recipe/audit-target.py" "$root" "$work" "$proof" "$repo" full
