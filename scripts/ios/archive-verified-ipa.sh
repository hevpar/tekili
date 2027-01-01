#!/usr/bin/env bash
# Consumes a genuine device-core ZIP produced from this checkout's source build.
set -euo pipefail

if [[ $# != 3 ]]; then
    echo "Usage: $0 <core.zip> <expected-sha256> <output-directory>" >&2
    exit 1
fi

recipe=$(cd "$(dirname "$0")" && pwd)
core=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
expected=$2
mkdir -p "$3"
output=$(cd "$3" && pwd)
test -f "$core"
test -d "$(dirname "$core")/native-core-licenses"
printf '%s  %s\n' "$expected" "$core" | shasum -a 256 -c -

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/libs"
python3 - "$core" "$work/libs" <<'PY'
import pathlib
import re
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as archive:
    seen = set()
    for member in archive.infolist():
        name = member.filename
        if not re.fullmatch(r"lib[A-Za-z0-9._+-]+\.a", name) or name in seen:
            raise SystemExit(f"Unexpected core member: {name}")
        seen.add(name)
        with archive.open(member) as source, (pathlib.Path(sys.argv[2]) / name).open("wb") as target:
            import shutil
            shutil.copyfileobj(source, target)
    if not {"libffi.a", "libgmp.a", "libgmpxx.a", "libcrypto.a"}.issubset(seen):
        raise SystemExit("Required genuine device dependencies are absent")
    core = [name for name in seen if name.startswith("libHSsimplex-chat-")]
    if len(core) != 2 or sum("-ghc" in name for name in core) != 1:
        raise SystemExit("Expected the plain and combined Haskell archives")
PY
python3 "$recipe/verify-device-archives.py" "$work/libs/"*.a
nm -gU "$work/libs/"libHSsimplex-chat-*-ghc*.a > "$work/core-symbols.txt"
for symbol in chat_tekili_tor_policy_ready chat_migrate_init_key chat_send_cmd_retry hs_init_with_rtsopts sqlite3_key; do
    grep -Eq "[[:space:]]_${symbol}$" "$work/core-symbols.txt" || {
        echo "Missing real core symbol: $symbol" >&2
        exit 1
    }
done

# Copy only after validation. The archive contents are never altered.
lib_dir=apps/ios/Libraries/ios
mkdir -p "$lib_dir"
test -z "$(find "$lib_dir" -maxdepth 1 -name '*.a' -print -quit)"
cp "$work/libs/"*.a "$lib_dir/"
bash "$recipe/update-pbxproj.sh"
bash "$recipe/prepare-embedded-tor.sh" "$work/frameworks"
bash "$recipe/prepare-betel-codecs.sh" iphoneos "$work/audio"
for lib in libvo-amrwbenc.a libopencore-amrwb.a; do
    python3 "$recipe/verify-device-archives.py" "$work/audio/lib/$lib"
    cp "$work/audio/lib/$lib" "$lib_dir/"
done

settings=()
if [[ -n ${TEKILI_SWIFT_OPTIMIZATION:-} ]]; then
    settings+=("SWIFT_OPTIMIZATION_LEVEL=$TEKILI_SWIFT_OPTIMIZATION")
fi
xcodebuild archive \
    -project apps/ios/SimpleX.xcodeproj \
    -scheme 'SimpleX (iOS)' -configuration Release \
    -destination 'generic/platform=iOS' \
    -archivePath "$work/Tekili.xcarchive" \
    -derivedDataPath "$work/DerivedData" \
    -onlyUsePackageVersionsFromResolvedFile \
    "${settings[@]}" ARCHS=arm64 CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY=

app="$work/Tekili.xcarchive/Products/Applications/Tekili.app"
echo "Preparing application frameworks and license notices"
test -d "$app"
mkdir -p "$app/Frameworks"
cp -R "$work/frameworks/TorRuntime.framework" "$app/Frameworks/"
mkdir -p "$app/LicenseNotices"
cp LICENSE "$app/LicenseNotices/SimpleX-AGPL.txt"
cp "$work/audio/notices/"*.txt "$app/LicenseNotices/"
cp "$(dirname "$core")/native-core-licenses/"* "$app/LicenseNotices/"
printf 'Corresponding source: https://github.com/hevpar/tekili/tree/%s\n' "$(git rev-parse HEAD)" > "$app/LicenseNotices/SOURCE.txt"
python3 "$recipe/limit-rts-reservation.py" "$app/Frameworks/SimpleXChat.framework/SimpleXChat"
echo "Verifying archived application"
python3 -u "$recipe/verify-ipa-app.py" "$app"
echo "Packaging IPA"
bash "$recipe/tekili-package-ipa.sh" "$app" "$output/Tekili-iOS-7.1.3-unsigned.ipa" \
    "$recipe/tekili-sideload.entitlements"
unzip -t "$output/Tekili-iOS-7.1.3-unsigned.ipa"
mkdir "$work/check"
unzip -q "$output/Tekili-iOS-7.1.3-unsigned.ipa" -d "$work/check"
echo "Verifying extracted application"
python3 -u "$recipe/verify-ipa-app.py" "$work/check/Payload/Tekili.app"
test ! -d "$work/check/Payload/Tekili.app/PlugIns"
test ! -f "$work/check/Payload/Tekili.app/embedded.mobileprovision"
codesign --verify --deep --strict "$work/check/Payload/Tekili.app"
(
    cd "$output"
    shasum -a 256 Tekili-iOS-7.1.3-unsigned.ipa > SHA256SUMS
)
