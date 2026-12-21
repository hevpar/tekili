#!/usr/bin/env bash
set -euo pipefail

echo '=== Host and available storage ==='
sw_vers
uname -m
sysctl -n hw.ncpu hw.memsize
df -h "$RUNNER_TEMP"
df -Pk "$RUNNER_TEMP"

echo '=== Xcode and iPhoneOS ==='
xcodebuild -version
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
test -d "$sdk"
printf 'iPhoneOS sysroot: %s\n' "$sdk"
xcrun --sdk iphoneos --show-sdk-version
xcrun --sdk iphoneos --find clang
xcrun --sdk iphoneos clang --version
for tool in ar ranlib strip nm otool vtool lipo; do
    xcrun --sdk iphoneos --find "$tool"
done

echo '=== Existing compiler and source-build tools (inventory only) ==='
for tool in aarch64-apple-ios-ghc aarch64-apple-ios-ghc-pkg ghc ghc-pkg cabal \
    llvm-config llc opt brew autoconf automake libtool alex happy nix gh; do
    if path=$(command -v "$tool"); then
        printf '%s: %s\n' "$tool" "$path"
    else
        printf '%s: not available in PATH\n' "$tool"
    fi
done

echo '=== GHC candidate gate ==='
echo 'NO-GO: no independently verified, host-compatible cross-GHC is approved for this experiment.'
echo 'No compiler archive downloaded or executed. Haskell FFI compile skipped.'
