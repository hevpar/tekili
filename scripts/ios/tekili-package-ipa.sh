#!/bin/bash

# Packs an iOS app built without code signing into an .ipa for sideloading with a free Apple ID.
# Usage: scripts/ios/tekili-package-ipa.sh <App.app> <out.ipa> [<entitlements.plist>]
# Run on macOS.
#
# * App extensions (PlugIns, Extensions) are left out: the notification service extension needs
#   push, which a free Apple ID can't use, and every extension takes one of the few app IDs it may
#   register.
# * Signatures and provisioning profiles are removed; the sideloading app signs the app with the
#   user's own Apple ID on install.
# * With <entitlements.plist>, the app is signed ad hoc (no certificate, no identity) only to
#   carry these entitlements: the sideloading app reads the entitlements from the binary to know
#   which capabilities (such as app groups) to register for the user's Apple ID. Without them it
#   registers none. Frameworks are signed ad hoc too, so the bundle is consistent.
# * Every file gets the same time stamp and the archive lists files in a fixed order, so two
#   packages of the same build have the same SHA-256.

set -euo pipefail

if [ $# -lt 2 ] || [ $# -gt 3 ] || [ ! -d "$1" ]; then
  echo "Usage: $0 <App.app> <out.ipa> [<entitlements.plist>]" >&2
  exit 1
fi

app_src=$1
mkdir -p "$(dirname "$2")"
out=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
entitlements=${3:-}
if [ -n "$entitlements" ] && [ ! -f "$entitlements" ]; then
  echo "Error: $entitlements not found" >&2
  exit 1
fi

export TZ=UTC
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

name=$(basename "$app_src")
mkdir "$work/Payload"
cp -pR "$app_src" "$work/Payload/$name"
app="$work/Payload/$name"

for d in PlugIns Extensions Watch; do
  if [ -e "$app/$d" ]; then
    echo "Removing $d: $(ls "$app/$d" | tr '\n' ' ')"
    rm -rf "${app:?}/$d"
  fi
done
find "$app" -name _CodeSignature -type d -prune -exec rm -rf {} +
find "$app" -name embedded.mobileprovision -type f -delete
find "$app" -name .DS_Store -type f -delete

if [ -n "$entitlements" ]; then
  plutil -lint "$entitlements"
  if [ -d "$app/Frameworks" ]; then
    find "$app/Frameworks" -maxdepth 1 \( -name '*.framework' -o -name '*.dylib' \) -print0 \
      | xargs -0 -n 1 codesign --force --sign - --timestamp=none
  fi
  codesign --force --sign - --timestamp=none --entitlements "$entitlements" "$app"
  echo "Entitlements in the app binary:"
  codesign -d --entitlements - "$app" 2>/dev/null
fi

find "$work/Payload" -exec touch -h -t 200001010000.00 {} +

rm -f "$out"
(cd "$work" && find Payload | LC_ALL=C sort | zip -q -X -y -9 "$out" -@)

ls -la "$out"
shasum -a 256 "$out"
