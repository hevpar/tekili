#!/usr/bin/env bash
set -euo pipefail
set -x

script_dir=$(cd "$(dirname "$0")" && pwd)
recipe=$(cd "$script_dir/../ghc963-ios-source-probe" && pwd)
probe="$script_dir/Probe.hs"
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer

echo '=== Resource and host prerequisite gate ==='
sw_vers
test "$(uname -m)" = x86_64
test -d "$DEVELOPER_DIR"
xcodebuild -version
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
test -d "$sdk"
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
test -d "$host_sdk"
for tool in curl tar shasum patch make python3 file perl xcrun; do
    command -v "$tool"
done
df -h "$RUNNER_TEMP"
available_kib=$(df -Pk "$RUNNER_TEMP" | awk 'NR == 2 {print $4}')
test "$available_kib" -ge 36700160 || {
    echo 'At least 35 GiB free disk space is required for this source-build experiment.' >&2
    exit 1
}
memory_bytes=$(sysctl -n hw.memsize)
test "$memory_bytes" -ge 8589934592 || {
    echo 'At least 8 GiB RAM is required for this source-build experiment.' >&2
    exit 1
}
sysctl -n hw.ncpu hw.memsize

work="${RUNNER_TEMP}/ghc963-stage1"
mkdir -p "$work/downloads" "$work/toolchain"
cd "$work/downloads"

fetch() {
    local url=$1 filename=$2
    if [[ ! -f $filename ]]; then
        curl --fail --location --silent --show-error --connect-timeout 30 \
            --max-time 480 --output "$filename" "$url"
    fi
    awk -v file="$filename" '$2 == file {print}' "$recipe/SHA256SUMS" | shasum -a 256 -c -
}

echo '=== Fetch verified official GHC source and bootstrap inputs ==='
fetch https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-src.tar.xz ghc-9.6.3-src.tar.xz
fetch https://downloads.haskell.org/ghc/9.6.3/hadrian-bootstrap-sources/hadrian-bootstrap-sources-9.4.3.tar.gz hadrian-bootstrap-sources-9.4.3.tar.gz
fetch https://downloads.haskell.org/ghc/9.4.3/ghc-9.4.3-x86_64-apple-darwin.tar.xz ghc-9.4.3-x86_64-apple-darwin.tar.xz
tar -xJf ghc-9.6.3-src.tar.xz -C "$work"
mkdir "$work/boot-dist"
tar -xJf ghc-9.4.3-x86_64-apple-darwin.tar.xz -C "$work/boot-dist" --strip-components 1
src="$work/ghc-9.6.3"
boot="$work/boot-ghc"
bootstrap="$work/downloads/hadrian-bootstrap-sources-9.4.3.tar.gz"
python3 "$recipe/verify-bootstrap.py" "$src/hadrian/bootstrap/plan-bootstrap-9_4_3.json" "$bootstrap"

echo '=== Install and test the official native host bootstrap compiler ==='
cd "$work/boot-dist"
apple_cc=$(xcrun --sdk macosx --find clang)
apple_cxx=$(xcrun --sdk macosx --find clang++)
native_cc="$work/toolchain/x86_64-apple-darwin-clang"
native_cxx="$work/toolchain/x86_64-apple-darwin-clang++"
# GHC 9.4.3's Hadrian host-link command carries no -optl sysroot.
# Bind the host SDK at the compiler driver itself, without exporting a
# global SDKROOT that could leak into target iPhoneOS invocations.
printf '#!/bin/sh\nexec "%s" "$@" -arch x86_64 -isysroot "%s"\n' \
    "$apple_cc" "$host_sdk" > "$native_cc"
printf '#!/bin/sh\nexec "%s" "$@" -arch x86_64 -isysroot "%s"\n' \
    "$apple_cxx" "$host_sdk" > "$native_cxx"
chmod +x "$native_cc" "$native_cxx"
CC="$native_cc" CXX="$native_cxx" SDKROOT="$host_sdk" ./configure --prefix="$boot"
SDKROOT="$host_sdk" make install
export PATH="$boot/bin:$PATH"
test "$(ghc --numeric-version)" = 9.4.3
ghc --info | tee "$work/host-ghc-info.txt"
grep -E '"Target platform".*x86_64-apple-darwin' "$work/host-ghc-info.txt"
grep -F "$native_cc" "$work/host-ghc-info.txt"
ghc -v0 -e 'putStrLn "Official host GHC works"'

echo '=== Reproduce Stage0 GHC driver/preprocessor failure and verify correction ==='
printf '#include <stdlib.h>\nint stage0_cc_check(void) { return EXIT_SUCCESS; }\n' > "$work/stage0-check.c"
set +e
ghc -v -c "$work/stage0-check.c" -o "$work/stage0-original.o" \
    -optc-arch -optcx86_64 -optc-isysroot -optc"$host_sdk" \
    -optP-arch -optPx86_64 -optP-isysroot -optP"$host_sdk" \
    > "$work/stage0-original.log" 2>&1
original_status=$?
set -e
cat "$work/stage0-original.log"
echo "Original Stage0 GHC C exit status: $original_status"
ghc -v -c "$work/stage0-check.c" -o "$work/stage0-corrected.o" \
    -optc-arch -optcx86_64 -optc-isysroot -optc"$host_sdk" \
    -optP-isysroot -optP"$host_sdk" 2>&1 | tee "$work/stage0-corrected.log"
test "$(xcrun lipo -archs "$work/stage0-corrected.o")" = x86_64
xcrun vtool -show-build "$work/stage0-corrected.o"
echo 'Stage0 GHC C compilation passed after separating driver and CPP flags.'

echo '=== Verify the exact Stage0 host-link failure with the fixed host driver ==='
printf '#include <math.h>\nint main(void) { volatile double x = 1.0; return sin(x) > 0.0 ? 0 : 1; }\n' > "$work/stage0-link.c"
ghc -v -c "$work/stage0-link.c" -o "$work/stage0-link.o" \
    -optc-arch -optcx86_64 -optc-isysroot -optc"$host_sdk" \
    -optP-isysroot -optP"$host_sdk"
env -u SDKROOT ghc -v -no-hs-main -no-auto-link-packages \
    "$work/stage0-link.o" -optl-lm -o "$work/stage0-link" \
    2>&1 | tee "$work/stage0-link.log"
test "$(xcrun lipo -archs "$work/stage0-link")" = x86_64
xcrun vtool -show-build "$work/stage0-link"
"$work/stage0-link"
echo 'Stage0 host executable linked and ran without an ambient SDKROOT.'

echo '=== LLVM 15.0.7 verified official release ==='
cd "$work/downloads"
fetch 'https://github.com/llvm/llvm-project/releases/download/llvmorg-15.0.7/clang%2Bllvm-15.0.7-x86_64-apple-darwin21.0.tar.xz' 'clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz'
tar -xJf 'clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz' -C "$work"
llvm="$work/clang+llvm-15.0.7-x86_64-apple-darwin21.0"
"$llvm/bin/clang" --version
"$llvm/bin/llc" --version | tee "$work/llc-version.txt"
"$llvm/bin/opt" --version | tee "$work/opt-version.txt"
grep -F '15.0.7' "$work/llc-version.txt"
grep -F '15.0.7' "$work/opt-version.txt"

echo '=== Apply reviewed GHC 9.6.3 source compatibility patch ==='
cd "$src"
patch -p1 --dry-run --fuzz=0 < "$recipe/ghc-9.6.3-ios.patch"
patch -p1 --fuzz=0 < "$recipe/ghc-9.6.3-ios.patch"
# Upstream GHC a8f0435fc5516ad978064eeabcc24776b6b86351 fixes #23385:
# relocate the allocator spinlock declarations without changing locking.
patch -p1 --dry-run --fuzz=0 < "$script_dir/ghc-23385.patch"
patch -p1 --fuzz=0 < "$script_dir/ghc-23385.patch"
# GHC configure canonicalizes Apple's LLVM target as arm64-apple-ios,
# while GHC 9.6.3's LLVM resource table only lists aarch64-apple-ios.
# Verify the existing entry against the pinned LLVM iPhoneOS frontend
# before adding the equivalent spelling; never substitute macOS layout.
printf 'int layout_probe(void) { return 0; }\n' > "$work/layout-probe.c"
"$llvm/bin/clang" -target arm64-apple-ios15.0 -isysroot "$sdk" -S -emit-llvm \
    "$work/layout-probe.c" -o "$work/layout-probe.ll"
grep -E '^target (datalayout|triple)' "$work/layout-probe.ll"
python3 - "$work/layout-probe.ll" llvm-targets <<'PY'
import pathlib
import re
import sys

ir = pathlib.Path(sys.argv[1]).read_text()
table_path = pathlib.Path(sys.argv[2])
table = table_path.read_text()
layout = re.search(r'^target datalayout = "([^"]+)"$', ir, re.M).group(1)
entry = re.search(r'^,\("aarch64-apple-ios", \("([^"]+)",[^\n]+$', table, re.M)
if entry is None or entry.group(1) != layout:
    raise SystemExit("GHC iOS LLVM layout differs from the verified Clang iPhoneOS layout")
assert '"arm64-apple-ios"' not in table
aliases = [entry.group(0).replace('"aarch64-apple-ios"', '"' + target + '"', 1)
           for target in ('arm64-apple-ios', 'arm64-apple-ios15.0')]
table_path.write_text(table[:entry.end()] + '\n' + '\n'.join(aliases) + table[entry.end():])
print('Verified LLVM iPhoneOS data layout:', layout)
print('Added exact equivalent LLVM target aliases:', *aliases, sep='\n')
PY
for generated in compiler/GHC/Parser.hs compiler/GHC/Cmm/Parser.hs \
    compiler/GHC/Parser/Lexer.hs compiler/GHC/Cmm/Lexer.hs; do
    test -f "$generated"
done

echo '=== Native build-time tools and versioned iPhoneOS C wrappers ==='
native_ld=$(xcrun --sdk macosx --find ld)
native_ar=$(xcrun --sdk macosx --find ar)
target_cc="$work/toolchain/aarch64-apple-ios-clang"
target_cxx="$work/toolchain/aarch64-apple-ios-clang++"
# Append the deployment target after configure-supplied flags, so a versionless
# --target cannot override the iOS 15.0 setting. Keep the actual SDK sysroot.
printf '#!/bin/bash\nexec /bin/bash "%s" "%s" "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
    "$script_dir/trace-clang.sh" "$work/target-clang-argv.log" "$llvm/bin/clang" "$sdk" > "$target_cc"
printf '#!/bin/bash\nexec /bin/bash "%s" "%s" "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
    "$script_dir/trace-clang.sh" "$work/target-clang-argv.log" "$llvm/bin/clang++" "$sdk" > "$target_cxx"
chmod +x "$target_cc" "$target_cxx"
cat "$target_cc" "$target_cxx"
printf 'int ios_target_check(void) { return 1; }\n' > "$work/target-check.c"
echo '=== Reproduce captured RTS response-file argument reversal ==='
# Run 50911232525 logged the reversed target flags in a GHC response file.
# The standalone probe retains the same order and the actual iPhoneOS SDK.
printf '"%s"\n' -x c -c "$work/target-check.c" -o "$work/target-original.o" \
    -fno-common -U__PIC__ -D__PIC__ -Wimplicit -Ddarwin_HOST_OS -D_DARWIN_C_SOURCE \
    "$sdk" -isysroot arm64-apple-ios15.0 -target --target=arm64-apple-ios \
    > "$work/target-original.rsp"
set +e
"$target_cc" "@$work/target-original.rsp" > "$work/rts-argument-reproduction.log" 2>&1
original_target_status=$?
set -e
cat "$work/rts-argument-reproduction.log"
test "$original_target_status" -ne 0
grep -F 'cannot specify -o when generating multiple output files' "$work/rts-argument-reproduction.log"
# Keep only single-token target configuration flags. The wrapper supplies
# the deployment triple and sysroot at the driver boundary, in correct order.
printf '"%s"\n' -x c -c "$work/target-check.c" -o "$work/target-corrected.o" \
    -fno-common -U__PIC__ -D__PIC__ -Wimplicit -Ddarwin_HOST_OS -D_DARWIN_C_SOURCE \
    --target=arm64-apple-ios > "$work/target-corrected.rsp"
"$target_cc" "@$work/target-corrected.rsp"
test "$(xcrun lipo -archs "$work/target-corrected.o")" = arm64
xcrun vtool -show-build "$work/target-corrected.o" | tee "$work/rts-argument-corrected.log"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$work/rts-argument-corrected.log"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$work/rts-argument-corrected.log"
"$target_cc" -c "$work/target-check.c" -o "$work/target-check.o"
file "$work/target-check.o"
test "$(xcrun lipo -archs "$work/target-check.o")" = arm64
xcrun vtool -show-build "$work/target-check.o" | tee "$work/c-target.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$work/c-target.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$work/c-target.txt"

echo '=== Configure the real GHC 9.6.3 iOS cross compiler ==='
cd "$src"
if ! env GHC="$boot/bin/ghc" bootstrap_llvm_target=arm64-apple-ios15.0 \
    CC_STAGE0="$native_cc" LD_STAGE0="$native_ld" AR_STAGE0="$native_ar" \
    CC="$target_cc" CXX="$target_cxx" \
    LD="$(xcrun --sdk iphoneos --find ld)" AR="$(xcrun --sdk iphoneos --find ar)" \
    RANLIB="$(xcrun --sdk iphoneos --find ranlib)" STRIP="$(xcrun --sdk iphoneos --find strip)" \
    CLANG="$llvm/bin/clang" LLC="$llvm/bin/llc" OPT="$llvm/bin/opt" \
    CONF_CC_OPTS_STAGE0="-arch x86_64 -isysroot $host_sdk" \
    CONF_CPP_OPTS_STAGE0="-isysroot $host_sdk" \
    CONF_GCC_LINKER_OPTS_STAGE0="-arch x86_64 -isysroot $host_sdk" \
    CONF_CC_OPTS_STAGE1="-D_DARWIN_C_SOURCE -Ddarwin_HOST_OS" \
    CONF_CC_OPTS_STAGE2="-D_DARWIN_C_SOURCE -Ddarwin_HOST_OS" \
    CONF_GCC_LINKER_OPTS_STAGE1="" CONF_GCC_LINKER_OPTS_STAGE2="" \
    ./configure --target=aarch64-apple-ios --disable-large-address-space; then
    echo 'GHC configure failed; stopping without retry.' >&2
    if test -f config.log; then cat config.log; fi
    exit 1
fi
grep -Ei 'target-(platform|arch|os)|cross-compiling|llvm-target|LLVM' hadrian/cfg/system.config
grep -Ei 'cc-args|cpp-args|gcc-linker-opts|cc-command' hadrian/cfg/system.config || true

grep -Eq '^target-platform[[:space:]]*=[[:space:]]*aarch64-apple-ios$' hadrian/cfg/system.config
grep -Eq '^cross-compiling[[:space:]]*=[[:space:]]*YES$' hadrian/cfg/system.config
grep -Eq '^llvm-target[[:space:]]*=[[:space:]]*arm64-apple-ios15\.0$' hadrian/cfg/system.config
echo 'Configured genuine iOS target with the proven Stage0 SDK flags.'

echo '=== Bootstrap Hadrian offline from verified source archive ==='
cd "$src/hadrian/bootstrap"
hadrian="$src/hadrian/bootstrap/_build/bin/hadrian"
if [[ -x $hadrian ]]; then
    echo 'Reusing Hadrian from the pinned Intel/Xcode incremental cache.'
    test "$(xcrun lipo -archs "$hadrian")" = x86_64
else
    SDKROOT="$host_sdk" python3 bootstrap.py -w "$boot/bin/ghc" -s "$bootstrap" --no-archive
fi
test -x "$hadrian"
"$hadrian" --numeric-version

cd "$src"
# Bound concurrency based on logical CPUs and available RAM, with a 3-job ceiling.
cpus=$(sysctl -n hw.ncpu)
jobs=$((memory_bytes / 4294967296))
if ((jobs > cpus)); then jobs=$cpus; fi
if ((jobs > 3)); then jobs=3; fi
test "$jobs" -ge 1
echo "Hadrian parallelism: $jobs (CPUs: $cpus; memory bytes: $memory_bytes)"
echo '=== Build host cross compiler and target base/RTS (one Hadrian invocation) ==='
"$hadrian" -j"$jobs" --flavour=quickest+native_bignum \
    'stage1.rts.cabal.configure.opts += --flags=-libm --flags=-libdl' \
    "stage1.rts.ghc.link.opts += -optl-L_build/stage1/libffi/build/inst/lib" \
    stage1:exe:ghc-bin stage1:lib:base stage1:lib:rts stage1:lib:template-haskell stage1:exe:ghc-pkg _build/stage1/lib/settings

echo '=== Verify cross compiler, target RTS and tiny Haskell FFI object ==='
cross_ghc="$src/_build/ghc-stage1"
test -f "$cross_ghc"
file "$src/_build/stage0/bin/aarch64-apple-ios-ghc"
cat "$cross_ghc"
"$cross_ghc" --version
"$cross_ghc" --info | tee "$work/cross-info.txt"
grep -E '"Project version".*9\.6\.3' "$work/cross-info.txt"
grep -E '"Target platform".*aarch64-apple-ios' "$work/cross-info.txt"
grep -E '"cross compiling".*YES' "$work/cross-info.txt"
grep -E '"LLVM target".*arm64-apple-ios15\.0' "$work/cross-info.txt"
"$cross_ghc" --print-libdir
"$src/_build/stage0/bin/aarch64-apple-ios-ghc-pkg" --version
"$src/_build/stage0/bin/aarch64-apple-ios-ghc-pkg" --package-db="$src/_build/stage1/lib/package.conf.d" list

rts_count=0
threaded_count=0
while IFS= read -r archive; do
    rts_count=$((rts_count + 1))
    case "$archive" in *thr*) threaded_count=$((threaded_count + 1));; esac
    test "$(xcrun lipo -archs "$archive")" = arm64
    xcrun otool -l "$archive" > "$work/rts-loadcmds.txt"
    awk '$1 == "platform" {print $2}' "$work/rts-loadcmds.txt" | sort | uniq -c
    grep -Eq '^[[:space:]]*platform[[:space:]]+(2|IOS)[[:space:]]*$' "$work/rts-loadcmds.txt"
    awk '$1 == "platform" && $2 != "2" && $2 != "IOS" {bad=1} END {exit bad}' "$work/rts-loadcmds.txt"
    if grep -q LC_VERSION_MIN_MACOSX "$work/rts-loadcmds.txt"; then exit 1; fi
    shasum -a 256 "$archive"
done < <(find "$src/_build/stage1/lib" -type f -name 'libHSrts*.a')
test "$rts_count" -gt 0
test "$threaded_count" -gt 0
echo "Target RTS archives observed: $rts_count; threaded: $threaded_count"

echo '=== Verify every installed RTS and base Mach-O archive member ==='
find "$src/_build/stage1/lib" -type f \( -name 'libHSrts*.a' -o -name 'libHSbase*.a' \) \
    -exec python3 "$script_dir/../../ios/verify-device-archives.py" {} + \
    | tee "$work/rts-base-archive-verification.log"

mkdir "$work/ffi"
cp "$probe" "$work/ffi/Probe.hs"
cd "$work/ffi"
"$cross_ghc" -v -fllvm -fforce-recomp -c Probe.hs -o Probe.o
file Probe.o
test "$(xcrun lipo -archs Probe.o)" = arm64
xcrun otool -l Probe.o
xcrun vtool -show-build Probe.o | tee "$work/ffi-build-version.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(2|IOS)[[:space:]]*$' "$work/ffi-build-version.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$work/ffi-build-version.txt"
xcrun nm -gU Probe.o | grep -E '[[:space:]]_tekili_probe_add$'
shasum -a 256 Probe.o
echo 'PASS: GHC 9.6.3 generated a genuine ARM64 iPhoneOS Haskell FFI object.'

# SimpleX contains Template Haskell declaration splices. Verify a real splice
# with this cross compiler before attempting a large Cabal dependency build.
cat > "$work/ffi/ProbeTH.hs" <<'HS'
{-# LANGUAGE TemplateHaskell #-}
module ProbeTH where
answer :: Int
answer = $([| 40 + 2 |])
HS
"$cross_ghc" -v -fforce-recomp -c "$work/ffi/ProbeTH.hs" -o "$work/ffi/ProbeTH.o" 2>&1 | tee "$work/ffi/template-haskell.log"
test "$(xcrun lipo -archs "$work/ffi/ProbeTH.o")" = arm64
xcrun vtool -show-build "$work/ffi/ProbeTH.o"
echo 'Template Haskell cross-compilation smoke test passed.'
