#!/usr/bin/env bash
set -euo pipefail
export repo="$CM_BUILD_DIR"
export recipe="$repo/scripts/ci/ios-th-integration"
export proof="$repo/.tekili-ios-extra"
export DEVELOPER_DIR=/Applications/Xcode-16.4.app/Contents/Developer
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
export work
work=$(cat "$repo/.tekili-ios-preflight/staging-root.txt")
mkdir "$proof"
umask 077
input_dir=$(mktemp -d "${TMPDIR:-/tmp}/tekili-packages.XXXXXX")
python3 scripts/ci/ios-codemagic/fetch-inputs.py "$input_dir" --packages-only
unset TEKILI_ARTIFACT_READ_TOKEN
python3 scripts/ci/ios-codemagic/restore-packages.py "$input_dir/tekili-ios-th-cxx-packages-evidence.zip" "$work" "$proof" "$DEVELOPER_DIR"

export target_lib="$work/ghc-9.6.3/_build/stage1/lib"
export host_lib="$work/ghc-9.6.3/_build/stage0/lib"
export target_db="$target_lib/package.conf.d"
export host_db="$host_lib/package.conf.d"
export compiler="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc"
export pkg="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg"
printf '#!/bin/sh\nexport SDKROOT="%s"\nexec arch -x86_64 "%s" -B"%s" -package-env=- -no-user-package-db "$@"\n' "$sdk" "$compiler" "$target_lib" > "$work/target-ghc"
printf '#!/bin/sh\nexec arch -x86_64 "%s" --global-package-db="%s" "$@"\n' "$pkg" "$target_db" > "$work/target-ghc-pkg"
chmod +x "$work/target-ghc" "$work/target-ghc-pkg"
"$work/target-ghc-pkg" --global --no-user-package-db recache
db_args=()
while IFS= read -r db; do
    "$work/target-ghc-pkg" --no-user-package-db --package-db="$db" recache
    db_args+=("--package-db=$db")
done < "$proof/target-db-paths.txt"
"$work/target-ghc-pkg" --no-user-package-db "${db_args[@]}" check
"$work/target-ghc-pkg" --global field system-cxx-std-lib id,extra-libraries,library-dirs
"$work/target-ghc-pkg" --no-user-package-db "${db_args[@]}" list | tee "$proof/restored-target-packages.txt"

# Only install the original official host bootstrap for hsc2hs and the static
# API driver. All iOS target packages and the cross-GHC are reused above.
export boot="$work/boot-ghc"
export host_sdk
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
mkdir -p "$work/boot-dist" "$work/downloads"
curl --fail --location --silent --show-error --max-time 360 \
  https://downloads.haskell.org/ghc/9.4.3/ghc-9.4.3-x86_64-apple-darwin.tar.xz -o "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz"
printf '%s  %s\n' 501d264f2f73faa63b4e6d9569dc7d12ad97af11827c7b55d346cc6795ff5e04 "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz" | shasum -a 256 -c -
tar -xJf "$work/downloads/ghc-9.4.3-x86_64-apple-darwin.tar.xz" -C "$work/boot-dist" --strip-components 1
for driver in clang clang++; do
    printf '#!/bin/sh\nexec "%s" "$@" -arch x86_64 -isysroot "%s"\n' "$(xcrun --sdk macosx --find "$driver")" "$host_sdk" > "$work/toolchain/x86_64-apple-darwin-$driver"
    chmod +x "$work/toolchain/x86_64-apple-darwin-$driver"
done
(
    cd "$work/boot-dist"
    CC="$work/toolchain/x86_64-apple-darwin-clang" CXX="$work/toolchain/x86_64-apple-darwin-clang++" SDKROOT="$host_sdk" arch -x86_64 /bin/bash ./configure --prefix="$boot"
    # The bindist was configured for Intel. Native make runs only the installer
    # and avoids thousands of unnecessary translated copy/index subprocesses.
    SDKROOT="$host_sdk" arch -arm64 /usr/bin/make install
) 2>&1 | tee "$proof/bootstrap-install.log"
test "$(lipo -archs "$boot/lib/ghc-9.4.3/bin/ghc")" = x86_64
test "$(arch -x86_64 "$boot/bin/ghc" --numeric-version)" = 9.4.3
arch -x86_64 "$boot/bin/ghc-pkg" --global-package-db="$host_db" --global --no-user-package-db recache
export PATH="$boot/bin:$PATH"

# Use native Apple clang only for the thousands of hsc2hs compile-time probes.
# Compare real SDK layout output with the original pinned LLVM clang first.
printf '#!/bin/sh\nexec arch -arm64 "%s" "$@" -target arm64-apple-ios15.0 -isysroot "%s"\n' "$(xcrun --sdk iphoneos --find clang)" "$sdk" > "$work/toolchain/aarch64-apple-ios-native-clang"
chmod +x "$work/toolchain/aarch64-apple-ios-native-clang"
cat > "$proof/AbiProbe.hsc" <<'EOF'
module AbiProbe where
#include <sys/stat.h>
#include <sys/types.h>
#include <time.h>
statSize, statAlign, statModeOffset, timespecSize, modeValue :: Int
statSize = #{size struct stat}
statAlign = #{alignment struct stat}
statModeOffset = #{offset struct stat, st_mode}
timespecSize = #{size struct timespec}
modeValue = #{const S_IRUSR}
EOF
"$boot/bin/hsc2hs" --cross-compile --cc="$work/toolchain/aarch64-apple-ios-clang" "$proof/AbiProbe.hsc" -o "$proof/abi-llvm.hs"
"$boot/bin/hsc2hs" --cross-compile --cc="$work/toolchain/aarch64-apple-ios-native-clang" "$proof/AbiProbe.hsc" -o "$proof/abi-native.hs"
cmp "$proof/abi-llvm.hs" "$proof/abi-native.hs"
echo 'NATIVE_HSC2HS_TARGET_LAYOUT_VERIFIED'

# Reuse the audited extra build recipe after its GitHub-only restore prologue.
# Fail if the exact prologue changes, keeping the original GitHub workflow intact.
original="$repo/scripts/ci/ios-th-extra/run.sh"
python3 scripts/ci/ios-codemagic/adapt-extra-recipe.py "$repo" "$proof"
shasum -a 256 "$original" "$proof/extra-recipe.sh" "$proof/audit-target.py" > "$proof/extra-recipe-SHA256SUMS"
export SDKROOT="$sdk"
source "$proof/extra-recipe.sh"
