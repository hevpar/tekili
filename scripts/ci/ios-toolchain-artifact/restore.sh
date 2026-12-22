#!/usr/bin/env bash
# Restore the exact build paths recorded in GHC's settings and package database.
set -euo pipefail
work=$(cd "$(dirname "$0")" && pwd)
expected_root=/Users/runner/work/_temp/ghc963-stage1
test "$work" = "$expected_root" || {
    echo "Extract this runner-specific toolkit at $expected_root" >&2
    exit 1
}
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer
test "$(uname -m)" = x86_64
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
llvm_name=clang+llvm-15.0.7-x86_64-apple-darwin21.0
mkdir -p "$work/downloads" "$work/toolchain"
cd "$work/downloads"
if [[ ! -f $llvm_name.tar.xz ]]; then
    curl --fail --location --silent --show-error --connect-timeout 30 --max-time 480 \
        --output "$llvm_name.tar.xz" \
        'https://github.com/llvm/llvm-project/releases/download/llvmorg-15.0.7/clang%2Bllvm-15.0.7-x86_64-apple-darwin21.0.tar.xz'
fi
awk -v file="$llvm_name.tar.xz" '$2 == file {print}' "$work/SOURCE-SHA256SUMS" | shasum -a 256 -c -
tar -xJf "$llvm_name.tar.xz" -C "$work"
for driver in clang clang++; do
    printf '#!/bin/sh\nexec "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
        "$work/$llvm_name/bin/$driver" "$sdk" > "$work/toolchain/aarch64-apple-ios-$driver"
    chmod +x "$work/toolchain/aarch64-apple-ios-$driver"
done
compiler="$work/ghc-9.6.3/_build/ghc-stage1"
test "$("$compiler" --numeric-version)" = 9.6.3
"$compiler" --info
