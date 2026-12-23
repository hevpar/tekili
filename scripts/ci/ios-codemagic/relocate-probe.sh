#!/usr/bin/env bash
set -euo pipefail
trap 'echo "TOOLCHAIN_RELOCATION_BLOCKED: command failed at line $LINENO" >&2' ERR
out=$1
sdk=$2
archive=${TEKILI_TOOLCHAIN_ARCHIVE:-$CM_BUILD_DIR/.tekili-inputs/ghc963-ios15-intel-runner-toolchain.zip}
llvm_name=clang+llvm-15.0.7-x86_64-apple-darwin21.0
if [[ ! -f "$archive" ]]; then
    echo "TOOLCHAIN_RELOCATION_BLOCKED: verified GHC artifact input is missing: $archive" >&2
    exit 1
fi
root=$(mktemp -d "$CM_BUILD_DIR/.tekili-ghc-stage1.XXXXXX")
python3 scripts/ci/ios-codemagic/stage.py "$archive" "$root" "$DEVELOPER_DIR"
build="$root/ghc-9.6.3/_build"
compiler="$build/stage0/bin/aarch64-apple-ios-ghc"
pkg="$build/stage0/bin/aarch64-apple-ios-ghc-pkg"
target_lib="$build/stage1/lib"
target_db="$target_lib/package.conf.d"
ghc=(env "SDKROOT=$sdk" arch -x86_64 "$compiler" "-B$target_lib" -package-env=- -no-user-package-db)
file "$compiler" "$pkg"
otool -L "$compiler" "$pkg"
test "$("${ghc[@]}" --numeric-version)" = 9.6.3
"${ghc[@]}" --info | tee "$out/ghc-info.txt"
grep -F '"Target platform","aarch64-apple-ios"' "$out/ghc-info.txt"
grep -F '"LLVM target","arm64-apple-ios15.0"' "$out/ghc-info.txt"
arch -x86_64 "$pkg" --global-package-db="$target_db" --global --no-user-package-db recache
arch -x86_64 "$pkg" --global-package-db="$target_db" --global --no-user-package-db list | tee "$out/target-packages.txt"
grep -F 'base-4.18.1.0' "$out/target-packages.txt"
grep -F 'rts-1.0.2' "$out/target-packages.txt"

# Use the exact LLVM release from the original verified build. No new toolchain.
llvm_archive=${TEKILI_LLVM_ARCHIVE:-$CM_BUILD_DIR/.tekili-inputs/$llvm_name.tar.xz}
if [[ ! -f "$llvm_archive" ]]; then
    echo "TOOLCHAIN_RELOCATION_BLOCKED: verified LLVM input is missing: $llvm_archive" >&2
    exit 1
fi
printf '%s  %s\n' d16b6d536364c5bec6583d12dd7e6cf841b9f508c4430d9ee886726bd9983f1c "$llvm_archive" | shasum -a 256 -c -
tar -xJf "$llvm_archive" -C "$root"
for tool in clang llc opt; do
    arch -x86_64 "$root/$llvm_name/bin/$tool" --version | tee "$out/llvm-$tool-version.txt"
    grep -Eq 'version 15\.0\.7([^0-9]|$)' "$out/llvm-$tool-version.txt"
done
mkdir -p "$root/toolchain"
for driver in clang clang++; do
    printf '#!/bin/sh\nexec "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
        "$root/$llvm_name/bin/$driver" "$sdk" > "$root/toolchain/aarch64-apple-ios-$driver"
    chmod +x "$root/toolchain/aarch64-apple-ios-$driver"
done
cp scripts/ci/ios-final-delivery/Probe.hs "$out/Probe.hs"
"${ghc[@]}" -v -fllvm -fforce-recomp -c "$out/Probe.hs" -o "$out/Probe-haskell.o" -hidir "$out" 2>&1 | tee "$out/ghc-build.log"
file "$out/Probe-haskell.o"
lipo -info "$out/Probe-haskell.o"
vtool -show-build "$out/Probe-haskell.o" | tee "$out/ghc-vtool.txt"
nm -gU "$out/Probe-haskell.o" | tee "$out/ghc-symbols.txt"
test "$(lipo -archs "$out/Probe-haskell.o")" = arm64
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$out/ghc-vtool.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$out/ghc-vtool.txt"
grep -Eq '[[:space:]]_tekili_probe_add$' "$out/ghc-symbols.txt"
shasum -a 256 "$out/Probe-haskell.o" | tee "$out/ghc-SHA256SUMS"
printf '%s\n' "$root" > "$out/staging-root.txt"
echo 'TOOLCHAIN_RELOCATION_PASS: GHC generated a verified ARM64 iPhoneOS FFI object'
