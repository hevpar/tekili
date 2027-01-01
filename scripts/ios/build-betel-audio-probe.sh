#!/usr/bin/env bash
set -euo pipefail
repo=$(git rev-parse --show-toplevel)
rev=$(git rev-parse HEAD)
mkdir -p "${1:?diagnostic output directory}"
out=$(cd "$1" && pwd)
ipa="$out/BetelAudioProbe-${rev:0:12}.ipa"
test ! -e "$ipa"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
app="$temp/Payload/BetelAudioProbe.app"
src="$repo/apps/ios"
mkdir -p "$app"
bash "$repo/scripts/ios/prepare-betel-codecs.sh" iphoneos "$temp/audio"
for lib in "$temp/audio/lib/libvo-amrwbenc.a" "$temp/audio/lib/libopencore-amrwb.a"; do
    python3 "$repo/scripts/ios/verify-device-archives.py" "$lib"
done
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
xcrun --sdk iphoneos swiftc -parse-as-library -target arm64-apple-ios16.0 -sdk "$sdk" \
    -I "$src/BetelNative" -L "$temp/audio/lib" \
    "$src/Shared/Model/BetelAudioCheck.swift" "$src/Shared/Model/BetelAudioCodec.swift" \
    "$src/BetelAudioProbe/Probe.swift" -o "$app/BetelAudioProbe"
cp -R "$temp/audio/notices" "$app/Notices"
python3 - "$app/Info.plist" "$rev" <<'PY'
import plistlib, sys
with open(sys.argv[1], "wb") as out:
    plistlib.dump(dict(CFBundleIdentifier="chat.tekili.betel-audio-probe",
        CFBundleName="BetelAudioProbe", CFBundleDisplayName="Bêtêl Audio Test",
        CFBundleExecutable="BetelAudioProbe", CFBundlePackageType="APPL",
        CFBundleInfoDictionaryVersion="6.0", CFBundleShortVersionString="1.0",
        CFBundleVersion="1", MinimumOSVersion="16.0", LSRequiresIPhoneOS=True,
        CFBundleSupportedPlatforms=["iPhoneOS"], UIDeviceFamily=[1],
        UILaunchScreen={}, TekiliSourceRevision=sys.argv[2],
        NSMicrophoneUsageDescription="Record two seconds for local codec playback. Audio stays in memory."), out)
PY
plutil -lint "$app/Info.plist"
test "$(xcrun lipo -archs "$app/BetelAudioProbe")" = arm64
(cd "$temp" && /usr/bin/zip -qr "$ipa" Payload)
unzip -tq "$ipa"
(cd "$out" && shasum -a 256 "$(basename "$ipa")" > "$(basename "$ipa").sha256")
