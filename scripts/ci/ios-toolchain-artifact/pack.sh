#!/usr/bin/env bash
set -euo pipefail
work="$RUNNER_TEMP/ghc963-stage1"
test "$work" = /Users/runner/work/_temp/ghc963-stage1
repo=$(pwd)
recipe="$repo/scripts/ci/ghc963-ios-source-probe"
out="$RUNNER_TEMP/reusable-ios-toolchain"
mkdir "$out"
test -x "$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc"
test -f "$work/ghc-9.6.3/_build/stage1/lib/package.conf.d/rts-1.0.2.conf"
test -f "$work/ghc-9.6.3/_build/stage1/lib/package.conf.d/base-4.18.1.0.conf"
cd "$work/downloads"
shasum -a 256 -c "$recipe/SHA256SUMS"
cd "$work"
cp "$recipe/SHA256SUMS" SOURCE-SHA256SUMS
cp "$repo/scripts/ci/ios-toolchain-artifact/restore.sh" restore-toolchain.sh
cp "$repo/scripts/ci/ios-toolchain-artifact/README.md" README.md
cp "$repo/scripts/ci/ios-final-delivery/Probe.hs" Probe.hs
mkdir -p source-notices
tar -xJOf "$work/downloads/ghc-9.6.3-src.tar.xz" ghc-9.6.3/LICENSE > source-notices/GHC-LICENSE
tar -tJf "$work/downloads/ghc-9.6.3-src.tar.xz" \
    | grep -Ei '/(LICENSE|COPYING)(\.[A-Za-z0-9_-]+)?$' > source-notices/license-paths.txt
mkdir source-notices/official-source-licenses
tar -xJf "$work/downloads/ghc-9.6.3-src.tar.xz" -C source-notices/official-source-licenses \
    -T "$work/source-notices/license-paths.txt"
cp "$recipe/ghc-9.6.3-ios.patch" source-notices/
cp "$repo/scripts/ci/ios-final-delivery/ghc-23385.patch" source-notices/
cp "$repo/scripts/ci/ios-final-delivery/build-toolchain.sh" source-notices/
printf '%s\n' 'GHC 9.6.3: https://downloads.haskell.org/ghc/9.6.3/' \
    'libffi 3.4.4 (bundled in GHC source): https://github.com/libffi/libffi/releases/tag/v3.4.4' \
    'GHC upstream header fix: https://github.com/ghc/ghc/commit/a8f0435fc5516ad978064eeabcc24776b6b86351' \
    'Source experiment commit: afcec6bafcd829de6adea34b7f54e913b5f78dd6' \
    > source-notices/SOURCES.txt

members=(README.md SOURCE-SHA256SUMS restore-toolchain.sh Probe.hs source-notices
    ghc-9.6.3/_build/ghc-stage1
    ghc-9.6.3/_build/stage0/bin
    ghc-9.6.3/_build/stage0/lib
    ghc-9.6.3/_build/stage1/lib
    ghc-9.6.3/_build/stage1/libffi/build/inst)
du -sh "${members[@]}"
tar -czf "$out/ghc963-ios15-intel-runner.tar.gz" "${members[@]}"
archive="$out/ghc963-ios15-intel-runner.tar.gz"
test "$(stat -f %z "$archive")" -le 209715200 || {
    echo 'Artifact exceeds the 200 MiB bounded upload budget; retaining cache only.' >&2
    exit 1
}

# Verify the actual archive after moving the cache tree aside. Only the pinned
# LLVM source archive is brought across; GHC and its package DB come from the tar.
cd "$RUNNER_TEMP"
mv "$work" "$work-original-cache"
mkdir -p "$work/downloads"
tar -xzf "$archive" -C "$work"
cp "$work-original-cache/downloads/clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz" "$work/downloads/"
bash "$work/restore-toolchain.sh" | tee "$out/ghc-info.txt"
grep -E '"Target platform".*aarch64-apple-ios' "$out/ghc-info.txt"
grep -E '"LLVM target".*arm64-apple-ios15\.0' "$out/ghc-info.txt"
grep -E '"cross compiling".*YES' "$out/ghc-info.txt"
compiler="$work/ghc-9.6.3/_build/ghc-stage1"
pkg="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg"
"$pkg" --package-db="$work/ghc-9.6.3/_build/stage1/lib/package.conf.d" list | tee "$out/package-list.txt"
cd "$work"
"$compiler" -v -fllvm -fforce-recomp -c Probe.hs -o Probe.o 2>&1 | tee "$out/ffi-replay.log"
test "$(xcrun lipo -archs Probe.o)" = arm64
xcrun vtool -show-build Probe.o | tee "$out/ffi-build-version.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$out/ffi-build-version.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$out/ffi-build-version.txt"
xcrun nm -gU Probe.o | grep -E '[[:space:]]_tekili_probe_add$' | tee "$out/ffi-symbol.txt"
cp Probe.o "$out/Probe.o"
find "$work/ghc-9.6.3/_build/stage1/lib" -type f \( -name 'libHSrts*.a' -o -name 'libHSbase*.a' \) \
    -exec python3 "$repo/scripts/ios/verify-device-archives.py" {} + | tee "$out/rts-base-verification.log"
cd "$out"
shasum -a 256 ghc963-ios15-intel-runner.tar.gz Probe.o > SHA256SUMS
