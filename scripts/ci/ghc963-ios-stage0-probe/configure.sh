#!/usr/bin/env bash
set -euo pipefail

recipe=$(cd "$(dirname "$0")/../ghc963-ios-source-probe" && pwd)
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer
sw_vers
xcodebuild -version
test "$(uname -m)" = x86_64
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
test -d "$sdk"
test -d "$host_sdk"
printf 'iPhoneOS SDK=%s\nmacOS SDK=%s\n' "$sdk" "$host_sdk"
for variable in SDKROOT CFLAGS CPPFLAGS LDFLAGS CONF_CC_OPTS_STAGE0 CONF_CPP_OPTS_STAGE0; do
    printf '%s=%s\n' "$variable" "${!variable-<unset>}"
done
df -h "$RUNNER_TEMP"
test "$(df -Pk "$RUNNER_TEMP" | awk 'NR == 2 {print $4}')" -ge 36700160
test "$(sysctl -n hw.memsize)" -ge 8589934592
work=$(mktemp -d "${RUNNER_TEMP}/ghc963-stage0.XXXXXX")
mkdir "$work/downloads" "$work/toolchain"
cd "$work/downloads"

fetch() {
    local url=$1 filename=$2
    curl --fail --location --silent --show-error --connect-timeout 30 \
        --max-time 480 --output "$filename" "$url"
    awk -v file="$filename" '$2 == file {print}' "$recipe/SHA256SUMS" | shasum -a 256 -c -
}

# Hosted runners are ephemeral. Reuse the previously verified input manifest,
# not the Hadrian bootstrap build (which is unnecessary for configure).
fetch https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-src.tar.xz ghc-9.6.3-src.tar.xz
fetch https://downloads.haskell.org/ghc/9.4.3/ghc-9.4.3-x86_64-apple-darwin.tar.xz ghc-9.4.3-x86_64-apple-darwin.tar.xz
fetch 'https://github.com/llvm/llvm-project/releases/download/llvmorg-15.0.7/clang%2Bllvm-15.0.7-x86_64-apple-darwin21.0.tar.xz' 'clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz'
tar -xJf ghc-9.6.3-src.tar.xz -C "$work"
mkdir "$work/boot-dist"
tar -xJf ghc-9.4.3-x86_64-apple-darwin.tar.xz -C "$work/boot-dist" --strip-components 1
tar -xJf 'clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz' -C "$work"
src="$work/ghc-9.6.3"
boot="$work/boot-ghc"
llvm="$work/clang+llvm-15.0.7-x86_64-apple-darwin21.0"
cd "$work/boot-dist"
SDKROOT="$host_sdk" ./configure --prefix="$boot"
SDKROOT="$host_sdk" make install > "$work/host-install.log" 2>&1 || {
    tail -n 100 "$work/host-install.log"
    exit 1
}
export PATH="$boot/bin:$PATH"
test "$(ghc --numeric-version)" = 9.4.3
ghc --info | grep -E '"Target platform".*x86_64-apple-darwin'
ghc -v0 -e 'putStrLn "Official host GHC works"'
"$llvm/bin/clang" --version
"$llvm/bin/llc" --version
"$llvm/bin/opt" --version
cd "$src"
patch -p1 --dry-run --fuzz=0 < "$recipe/ghc-9.6.3-ios.patch"
patch -p1 --fuzz=0 < "$recipe/ghc-9.6.3-ios.patch"

native_cc=$(xcrun --sdk macosx --find clang)
native_ld=$(xcrun --sdk macosx --find ld)
native_ar=$(xcrun --sdk macosx --find ar)
printf 'CC_STAGE0=%s\n' "$native_cc"
"$native_cc" --version
"$native_cc" -print-target-triple
target_cc="$work/toolchain/aarch64-apple-ios-clang"
target_cxx="$work/toolchain/aarch64-apple-ios-clang++"
printf '#!/bin/sh\nexec "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
    "$llvm/bin/clang" "$sdk" > "$target_cc"
printf '#!/bin/sh\nexec "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' \
    "$llvm/bin/clang++" "$sdk" > "$target_cxx"
chmod +x "$target_cc" "$target_cxx"
cat "$target_cc" "$target_cxx"

# Extract the exact C99 program used by GHC's generated Autoconf
# configure. Do not edit the test or override its cached result.
python3 - "$src/configure" "$work/conftest.c" <<'PY'
import pathlib
import sys
source = pathlib.Path(sys.argv[1]).read_text()
marker = "CC=\"$CC_STAGE0\""
stage0 = source.index(marker)
begin = source.index("cat confdefs.h - <<_ACEOF >conftest.$ac_ext\n", stage0)
begin = source.index("\n", begin) + 1
end = source.index("\n_ACEOF", begin)
program = source[begin:end]
assert "#include <stdarg.h>" in program and "Check varargs and va_copy" in program
pathlib.Path(sys.argv[2]).write_text(program + "\n")
PY
echo '=== Standalone original Stage0 C99 ==='
set +e
"$native_cc" -c "$work/conftest.c" -o "$work/original.o"
original_status=$?
set -e
echo "Standalone original exit code: $original_status"

configure_ghc() {
    env GHC="$boot/bin/ghc" \
        CC_STAGE0="$native_cc" LD_STAGE0="$native_ld" AR_STAGE0="$native_ar" \
        CC="$target_cc" CXX="$target_cxx" \
        LD="$(xcrun --sdk iphoneos --find ld)" AR="$(xcrun --sdk iphoneos --find ar)" \
        RANLIB="$(xcrun --sdk iphoneos --find ranlib)" STRIP="$(xcrun --sdk iphoneos --find strip)" \
        CLANG="$llvm/bin/clang" LLC="$llvm/bin/llc" OPT="$llvm/bin/opt" \
        CONF_CC_OPTS_STAGE1="-target arm64-apple-ios15.0 -isysroot $sdk -D_DARWIN_C_SOURCE -Ddarwin_HOST_OS" \
        CONF_CC_OPTS_STAGE2="-target arm64-apple-ios15.0 -isysroot $sdk -D_DARWIN_C_SOURCE -Ddarwin_HOST_OS" \
        CONF_GCC_LINKER_OPTS_STAGE1="-isysroot $sdk" CONF_GCC_LINKER_OPTS_STAGE2="-isysroot $sdk" \
        "$@" ./configure --target=aarch64-apple-ios --disable-large-address-space
}

echo '=== Reproduce original configure (capture actual diagnostics) ==='
if configure_ghc; then
    echo 'Original configure unexpectedly passed; no correction is justified.'
    cp config.log "$work/original-config.log"
    cat "$work/original-config.log"
else
    cp config.log "$work/original-config.log"
    cat "$work/original-config.log"
    if ! grep -F 'C99-compatible compiler needed' "$work/original-config.log"; then
        echo 'Original configure failed elsewhere; stopping.'
        exit 1
    fi
    if ! grep -F "checking for $native_cc option to accept ISO C99" "$work/original-config.log"; then
        echo 'Stage0 failure was not reproduced; stopping.'
        exit 1
    fi

    echo '=== Isolate Stage0 SDK and architecture ==='
    "$native_cc" -arch x86_64 -isysroot "$host_sdk" -c "$work/conftest.c" -o "$work/host.o"
    test "$(xcrun lipo -archs "$work/host.o")" = x86_64
    xcrun vtool -show-build "$work/host.o" | tee "$work/host-platform.txt"
    grep -Eq '^[[:space:]]*platform[[:space:]]+(MACOS|1)[[:space:]]*$' "$work/host-platform.txt"
    echo 'Stage0 standalone C99 passed with explicit native SDK.'

    echo '=== Verify corrected GHC configure ==='
    if configure_ghc \
        CONF_CC_OPTS_STAGE0="-arch x86_64 -isysroot $host_sdk" \
        CONF_CPP_OPTS_STAGE0="-arch x86_64 -isysroot $host_sdk" \
        CONF_GCC_LINKER_OPTS_STAGE0="-arch x86_64 -isysroot $host_sdk"; then
        echo 'Corrected configure completed.'
        cat config.log
    else
        cat config.log
        echo 'Corrected configure failed; stopping without further attempts.'
        exit 1
    fi
fi

echo '=== Verify preserved genuine target ==='
grep -Ei 'target-(platform|arch|os)|cross-compiling|llvm-target|LLVM' hadrian/cfg/system.config
grep -F 'target-platform = aarch64-apple-ios' hadrian/cfg/system.config || \
    grep -E "^target='aarch64-apple-ios'$" config.log
printf 'int ios_target_check(void) { return 1; }\n' > "$work/target-check.c"
"$target_cc" -c "$work/target-check.c" -o "$work/target-check.o"
file "$work/target-check.o"
test "$(xcrun lipo -archs "$work/target-check.o")" = arm64
xcrun vtool -show-build "$work/target-check.o" | tee "$work/target-platform.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$work/target-platform.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$work/target-platform.txt"
echo 'Configure and genuine iPhoneOS target validation passed.'
