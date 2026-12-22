#!/usr/bin/env bash
set -euo pipefail
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer
repo=$(pwd)
recipe="$repo/scripts/ci/ios-th-integration"
work="$RUNNER_TEMP/ghc963-stage1"
proof="$RUNNER_TEMP/ios-th-integration-evidence"
mkdir -p "$proof"
export repo recipe work proof
test "$(uname -m)" = x86_64
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
xcodebuild -version
archive="$RUNNER_TEMP/verified-toolchain.zip"
curl --fail --location --silent --show-error --max-time 300 \
  -H "Authorization: Bearer $GH_TOKEN" -H 'Accept: application/vnd.github+json' \
  https://api.github.com/repos/hevpar/tekili/actions/artifacts/17526451969/zip -o "$archive"
unset GH_TOKEN
printf '%s  %s\n' 5e2ab06d2eced1679d33f01d171a2f785ba18f1d7f19dc819e5dd677d7c9c92f "$archive" | shasum -a 256 -c -
mkdir "$RUNNER_TEMP/verified-toolchain" "$work"
unzip -q "$archive" -d "$RUNNER_TEMP/verified-toolchain"
(cd "$RUNNER_TEMP/verified-toolchain" && shasum -a 256 -c SHA256SUMS)
tar -xzf "$RUNNER_TEMP/verified-toolchain/ghc963-ios15-intel-runner.tar.gz" -C "$work"
bash "$work/restore-toolchain.sh" | tee "$proof/cross-info.txt"
grep -F '"Target platform","aarch64-apple-ios"' "$proof/cross-info.txt"
grep -F '"LLVM target","arm64-apple-ios15.0"' "$proof/cross-info.txt"
export target_lib="$work/ghc-9.6.3/_build/stage1/lib"
export host_lib="$work/ghc-9.6.3/_build/stage0/lib"
export target_db="$target_lib/package.conf.d"
export host_db="$host_lib/package.conf.d"
export compiler="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc"
export pkg="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg"
# Reuse the target library settings, never register host libraries in this DB.
printf '#!/bin/sh\nexec "%s" -B"%s" -package-env=- "$@"\n' "$compiler" "$target_lib" > "$work/target-ghc"
printf '#!/bin/sh\nexec "%s" --global-package-db="%s" "$@"\n' "$pkg" "$target_db" > "$work/target-ghc-pkg"
chmod +x "$work/target-ghc" "$work/target-ghc-pkg"
"$work/target-ghc" --info | tee "$proof/target-wrapper-info.txt"
grep -F '"Target platform","aarch64-apple-ios"' "$proof/target-wrapper-info.txt"
"$work/target-ghc-pkg" list --global | tee "$proof/initial-target-packages.txt"
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
export host_sdk
export boot="$work/boot-ghc"
mkdir "$work/boot-dist"
curl --fail --location --silent --show-error --max-time 360 \
  https://downloads.haskell.org/ghc/9.4.3/ghc-9.4.3-x86_64-apple-darwin.tar.xz -o "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz"
printf '%s  %s\n' 501d264f2f73faa63b4e6d9569dc7d12ad97af11827c7b55d346cc6795ff5e04 "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz" | shasum -a 256 -c -
tar -xJf "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz" -C "$work/boot-dist" --strip-components 1
for driver in clang clang++; do
  printf '#!/bin/sh\nexec "%s" "$@" -arch x86_64 -isysroot "%s"\n' "$(xcrun --sdk macosx --find "$driver")" "$host_sdk" > "$work/toolchain/x86_64-apple-darwin-$driver"
  chmod +x "$work/toolchain/x86_64-apple-darwin-$driver"
done
(cd "$work/boot-dist" && CC="$work/toolchain/x86_64-apple-darwin-clang" CXX="$work/toolchain/x86_64-apple-darwin-clang++" SDKROOT="$host_sdk" ./configure --prefix="$boot" && SDKROOT="$host_sdk" make install) > "$proof/bootstrap-install.log" 2>&1
test "$("$boot/bin/ghc" --numeric-version)" = 9.4.3
export PATH="$boot/bin:$PATH"

# Keep independent driver and package results, including the first actual failure.
set +e
bash "$recipe/build-driver.sh" 2>&1 | tee "$proof/driver.log"
driver_status=${PIPESTATUS[0]}
bash "$recipe/build-packages.sh" 2>&1 | tee "$proof/packages.log"
packages_status=${PIPESTATUS[0]}
set -e
printf 'driver=%s\npackages=%s\n' "$driver_status" "$packages_status" | tee "$proof/status.txt"
if ((driver_status != 0 || packages_status != 0)); then exit 1; fi
bash "$recipe/accept.sh" 2>&1 | tee "$proof/accept.log"
