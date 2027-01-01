#!/usr/bin/env bash
set -euo pipefail

# Public, checksum-pinned Tor.framework release. Use its device slice directly
# and link our small C wrapper as a separate framework with hidden dependency
# symbols, so Tor's OpenSSL cannot replace SimpleX's cryptography symbols.
recipe=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
output=$1
mkdir -p "$output"
output=$(cd "$output" && pwd)
archive="$work/tor-nolzma.xcframework.zip"
curl --fail --location --silent --show-error --connect-timeout 30 --max-time 300 \
    --output "$archive" https://github.com/iCepa/Tor.framework/releases/download/409.18.1/tor-nolzma.xcframework.zip
printf '%s  %s\n' 366fcc5b32979c160811b3580b30b209b39c434d259606d07d23c2a49949696a "$archive" | shasum -a 256 -c -
unzip -q "$archive" 'tor-nolzma.xcframework/ios-arm64/*' -d "$work"
slice="$work/tor-nolzma.xcframework/ios-arm64"
python3 "$recipe/verify-device-archives.py" "$slice/tor-nolzma.a"

framework="$output/TorRuntime.framework"
printf '_tekili_tor_start\n_tekili_tor_port\n_tekili_tor_epoch\n' > "$work/exports"
xcodebuild -project "$recipe/TorRuntime.xcodeproj" -target TorRuntime \
    -configuration Release -sdk iphoneos \
    CONFIGURATION_BUILD_DIR="$output" OBJROOT="$work/obj" SYMROOT="$work/sym" \
    TOR_SLICE="$slice" TOR_EXPORTS="$work/exports" build
plutil -lint "$framework/Info.plist"
test -f "$framework/TorRuntime"
mkdir -p "$framework/Licenses"
cp "$recipe/licenses/tor/"*.txt "$recipe/licenses/tor/SOURCES.md" "$framework/Licenses/"
test "$(xcrun lipo -archs "$framework/TorRuntime")" = arm64
xcrun vtool -show-build "$framework/TorRuntime" | tee "$work/build-version"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$work/build-version"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$work/build-version"
xcrun nm -gU "$framework/TorRuntime" | tee "$work/symbols"
grep -Eq '[[:space:]]_tekili_tor_start$' "$work/symbols"
grep -Eq '[[:space:]]_tekili_tor_port$' "$work/symbols"
grep -Eq '[[:space:]]_tekili_tor_epoch$' "$work/symbols"
shasum -a 256 "$framework/TorRuntime"
