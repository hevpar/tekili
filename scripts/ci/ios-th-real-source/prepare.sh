#!/usr/bin/env bash
# Restore the verified iOS compiler and identical-version native host GHC.
set -euo pipefail
repo=$(pwd)
work="$RUNNER_TEMP/ghc963-stage1"
proof="$RUNNER_TEMP/th-real-source-proof"
archive="$RUNNER_TEMP/ghc963-ios15-intel-runner-toolchain.zip"
mkdir "$proof"
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer
test "$(uname -m)" = x86_64
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5

echo '=== Download and verify the previously produced artifact ==='
curl --fail --location --silent --show-error --connect-timeout 30 --max-time 300 \
    --header "Authorization: Bearer $GH_TOKEN" \
    --header 'Accept: application/vnd.github+json' \
    --header 'X-GitHub-Api-Version: 2022-11-28' \
    --output "$archive" \
    'https://api.github.com/repos/hevpar/tekili/actions/artifacts/17526451969/zip'
unset GH_TOKEN
printf '%s  %s\n' 5e2ab06d2eced1679d33f01d171a2f785ba18f1d7f19dc819e5dd677d7c9c92f "$archive" | shasum -a 256 -c -
mkdir "$RUNNER_TEMP/previous-toolkit"
unzip -q "$archive" -d "$RUNNER_TEMP/previous-toolkit"
(cd "$RUNNER_TEMP/previous-toolkit" && shasum -a 256 -c SHA256SUMS)
mkdir "$work"
tar -xzf "$RUNNER_TEMP/previous-toolkit/ghc963-ios15-intel-runner.tar.gz" -C "$work"
bash "$work/restore-toolchain.sh" | tee "$proof/cross-info.txt"
cross="$work/ghc-9.6.3/_build/ghc-stage1"
grep -F '"Target platform","aarch64-apple-ios"' "$proof/cross-info.txt"
grep -F '"LLVM target","arm64-apple-ios15.0"' "$proof/cross-info.txt"

echo '=== Native GHC 9.6.3 from the pinned official bindist ==='
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
apple_cc=$(xcrun --sdk macosx --find clang)
apple_cxx=$(xcrun --sdk macosx --find clang++)
native="$RUNNER_TEMP/native-ghc963"
dist="$RUNNER_TEMP/native-ghc963-dist"
mkdir "$dist"
cd "$dist"
curl --fail --location --silent --show-error --connect-timeout 30 --max-time 360 \
    --output ghc-9.6.3-x86_64-apple-darwin.tar.xz \
    https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-x86_64-apple-darwin.tar.xz
printf '%s  %s\n' dde46118ab8388fb1066312c097123e93b1dcf6ae366e3370f88ea456382c9db ghc-9.6.3-x86_64-apple-darwin.tar.xz | shasum -a 256 -c -
tar -xJf ghc-9.6.3-x86_64-apple-darwin.tar.xz --strip-components 1
for driver in clang clang++; do
    case "$driver" in clang) executable=$apple_cc ;; clang++) executable=$apple_cxx ;; esac
    printf '#!/bin/sh\nexec "%s" "$@" -arch x86_64 -isysroot "%s"\n' \
        "$executable" "$host_sdk" > "$RUNNER_TEMP/native-$driver"
    chmod +x "$RUNNER_TEMP/native-$driver"
done
CC="$RUNNER_TEMP/native-clang" CXX="$RUNNER_TEMP/native-clang++" SDKROOT="$host_sdk" ./configure --prefix="$native"
SDKROOT="$host_sdk" make install > "$proof/native-install.log" 2>&1
host="$native/bin/ghc"
test "$("$host" --numeric-version)" = 9.6.3
"$host" --info | tee "$proof/host-info.txt"
grep -F '"Target platform","x86_64-apple-darwin"' "$proof/host-info.txt"
test "$("$native/bin/ghc-pkg" field template-haskell version --simple-output)" = 2.20.0.0
"$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg" \
    --package-db="$work/ghc-9.6.3/_build/stage1/lib/package.conf.d" field template-haskell version --simple-output \
    | tee "$proof/target-th-version.txt"
grep -Fx 2.20.0.0 "$proof/target-th-version.txt"
