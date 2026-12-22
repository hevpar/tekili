#!/usr/bin/env bash
# Resume the actual acceptance test from the verified C++/Aeson run.
set -euo pipefail
export DEVELOPER_DIR=/Applications/Xcode_16.4.app/Contents/Developer
repo=$(pwd)
recipe="$repo/scripts/ci/ios-th-integration"
work="$RUNNER_TEMP/ghc963-stage1"
proof="${TEKILI_PROOF_DIR:-$RUNNER_TEMP/ios-th-resume-evidence}"
previous="$RUNNER_TEMP/ios-th-resume-input"
mkdir -p "$proof" "$previous" "$work" "$RUNNER_TEMP/verified-toolchain"
export repo recipe work proof
test "$(uname -m)" = x86_64
test "$(xcrun --sdk iphoneos --show-sdk-version)" = 18.5
xcodebuild -version

fetch_artifact() {
    local id=$1 output=$2 want=$3
    curl --fail --location --silent --show-error --max-time 480 \
        -H "Authorization: Bearer $GH_TOKEN" -H 'Accept: application/vnd.github+json' \
        "https://api.github.com/repos/hevpar/tekili/actions/artifacts/$id/zip" -o "$output"
    printf '%s  %s\n' "$want" "$output" | shasum -a 256 -c -
}
fetch_artifact 17526451969 "$RUNNER_TEMP/toolchain.zip" 5e2ab06d2eced1679d33f01d171a2f785ba18f1d7f19dc819e5dd677d7c9c92f
fetch_artifact 17548061782 "$RUNNER_TEMP/packages.zip" 3a2e322af57bf5697d8eb7aa96c406c2ae3306875f91ed9bd163e3788f2c756d
unset GH_TOKEN
unzip -q "$RUNNER_TEMP/toolchain.zip" -d "$RUNNER_TEMP/verified-toolchain"
(cd "$RUNNER_TEMP/verified-toolchain" && shasum -a 256 -c SHA256SUMS)
tar -xzf "$RUNNER_TEMP/verified-toolchain/ghc963-ios15-intel-runner.tar.gz" -C "$work"
unzip -q "$RUNNER_TEMP/packages.zip" -d "$previous"
(cd "$previous" && shasum -a 256 -c driver-binary-SHA256SUMS && shasum -a 256 -c base-verified-target-package-bundle-SHA256 && shasum -a 256 -c verified-target-package-bundle-SHA256)
test "$(cat "$previous/status.txt")" = "$(printf 'driver=0\npackages=0')"
# Restore the independently verified base unit files first; the full DB and
# full closure overlay then retains its exact final package identities.
tar -xzf "$previous/base-verified-target-packages.tar.gz" -C "$work"
tar -xzf "$previous/verified-target-packages.tar.gz" -C "$work"
cp "$previous/ios-hook-driver" "$work/ios-hook-driver"
chmod +x "$work/ios-hook-driver"
test "$(xcrun lipo -archs "$work/ios-hook-driver")" = x86_64
bash "$work/restore-toolchain.sh" | tee "$proof/cross-info.txt"
export target_lib="$work/ghc-9.6.3/_build/stage1/lib"
export host_lib="$work/ghc-9.6.3/_build/stage0/lib"
export target_db="$target_lib/package.conf.d"
export compiler="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc"
export pkg="$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg"

# GHC API with the stage1 libdir needs the exact LLVM tables present in the
# verified stage0 compiler libdir. No target setting or platform is rewritten.
grep -F '"arm64-apple-ios15.0"' "$host_lib/llvm-targets"
for file in llvm-targets llvm-passes; do
    test -s "$host_lib/$file"
    if [[ -e "$target_lib/$file" ]]; then
        cmp "$host_lib/$file" "$target_lib/$file"
    else
        cp "$host_lib/$file" "$target_lib/$file"
    fi
    cmp "$host_lib/$file" "$target_lib/$file"
done
shasum -a 256 "$target_lib/llvm-targets" "$target_lib/llvm-passes" > "$proof/restored-llvm-SHA256SUMS"
printf '#!/bin/sh\nexec "%s" -B"%s" -package-env=- "$@"\n' "$compiler" "$target_lib" > "$work/target-ghc"
printf '#!/bin/sh\nexec "%s" --global-package-db="%s" "$@"\n' "$pkg" "$target_db" > "$work/target-ghc-pkg"
chmod +x "$work/target-ghc" "$work/target-ghc-pkg"
"$work/target-ghc" --info | tee "$proof/target-wrapper-info.txt"
grep -F '"Target platform","aarch64-apple-ios"' "$proof/target-wrapper-info.txt"

cp "$previous/target-db-paths.txt" "$previous/target-selected-units.json" "$previous/verified-target-packages.json" "$previous/base-verified-target-packages.json" "$proof/"
cp "$previous/cxx-target-registration.txt" "$previous/verified-target-package-bundle-SHA256" "$proof/"
cp "$previous/driver-binary-SHA256SUMS" "$proof/previous-driver-binary-SHA256SUMS"
python3 - "$work" "$proof" "$repo" <<'PY'
import hashlib, json, subprocess, sys
from pathlib import Path
work, proof, repo = map(Path, sys.argv[1:])
manifest = json.loads((proof / "verified-target-packages.json").read_text())
full_units = {p["unit"] for p in manifest}
manifest += [p for p in json.loads((proof / "base-verified-target-packages.json").read_text()) if p["unit"] not in full_units]
for package in manifest:
    for entry in package["archives"] + package["interfaces"]:
        path = Path(entry["path"]).resolve()
        assert path.is_relative_to(work.resolve()), path
        with path.open("rb") as f:
            actual = hashlib.file_digest(f, "sha256").hexdigest()
        assert actual == entry["sha256"], (path, actual)
    subprocess.run([sys.executable, str(repo / "scripts/ios/verify-device-archives.py"),
                    *[e["path"] for e in package["archives"]]], check=True)
    print("RESTORED_TARGET_PACKAGE_VERIFIED", package["unit"], flush=True)
PY
args=()
while IFS= read -r db; do
    test -d "$db"
    args+=("--package-db=$db")
done < "$proof/target-db-paths.txt"
"$work/target-ghc-pkg" --global field system-cxx-std-lib id,extra-libraries,library-dirs
"$work/target-ghc-pkg" --no-user-package-db "${args[@]}" check
# Link the narrow, statically installed empty-finalizer wrapper fix using the
# already proven bootstrap ABI. The GHC archive and 50 packages are untouched.
export boot="$work/boot-ghc"
export host_sdk=$(xcrun --sdk macosx --show-sdk-path)
export host_db="$host_lib/package.conf.d"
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
if [[ "${TEKILI_RESTORE_FOR_EXTRA:-0}" == 1 ]]; then return 0; fi
recipe="$repo/scripts/ci/ios-th-resume" bash "$repo/scripts/ci/ios-th-integration/build-driver.sh" 2>&1 | tee "$proof/new-driver.log"
bash "$recipe/accept.sh" 2>&1 | tee "$proof/accept.log"
