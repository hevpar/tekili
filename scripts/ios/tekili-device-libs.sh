#!/bin/bash

# Prepares the core library package for an iOS device build (arm64, iOS 15.0 or later).
# Usage: scripts/ios/tekili-device-libs.sh <core zip>
# Run from the repository root on macOS with Xcode. <core zip> is the package that
# scripts/ci/ios-sim/build-core.sh makes on an arm64 macOS runner.
#
# The steps are those of scripts/ios/prepare.sh for apps/ios/Libraries/ios:
# unpack, mark every object as built for iOS (mac2ios), then point project.pbxproj at the
# library names of this build with scripts/ios/update-pbxproj.sh, since cabal puts a hash of
# the build plan into the name of libHSsimplex-chat-*.a.
# mac2ios is not part of Xcode; scripts/ios/tekili-mac2ios.py does the same edit with python3
# of the Command Line Tools, so nothing is downloaded here. Its header says why the members are
# patched in place and not extracted, rewritten with vtool and repacked.

set -euo pipefail

if [ $# -ne 1 ] || [ ! -f "$1" ]; then
  echo "Usage: $0 <core zip>" >&2
  exit 1
fi

min_ios=15.0
lib_dir=apps/ios/Libraries/ios
zip=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")

if [ ! -f apps/ios/SimpleX.xcodeproj/project.pbxproj ]; then
  echo "Error: run from the repository root." >&2
  exit 1
fi

sdk=$(xcrun --sdk iphoneos --show-sdk-version)
echo "iOS SDK $sdk, minimum iOS $min_ios"

rm -rf "$lib_dir"
mkdir -p "$lib_dir"
unzip -o "$zip" -d "$lib_dir"
chmod u+w "$lib_dir"/*.a

for f in libffi.a libgmp.a libgmpxx.a; do
  if [ ! -f "$lib_dir/$f" ]; then
    echo "Error: $f is missing from $zip" >&2
    exit 1
  fi
done
ghc_libs=$(find "$lib_dir" -maxdepth 1 -name 'libHSsimplex-chat-*-ghc*.a' | wc -l | tr -d ' ')
all_libs=$(find "$lib_dir" -maxdepth 1 -name 'libHSsimplex-chat-*.a' | wc -l | tr -d ' ')
if [ "$ghc_libs" -ne 1 ] || [ "$all_libs" -ne 2 ]; then
  echo "Error: expected one libHSsimplex-chat-*.a and one libHSsimplex-chat-*-ghc*.a in $zip" >&2
  exit 1
fi

python3 -I scripts/ios/tekili-mac2ios.py --min-os "$min_ios" --sdk "$sdk" "$lib_dir"/*.a

# the same check as for the simulator libraries, for the device platform (2, IOS)
for f in "$lib_dir"/*.a; do
  echo "$f: $(du -h "$f" | cut -f1), $(lipo -info "$f")"
  if ! load_cmds=$(otool -l "$f"); then
    echo "Error: otool failed on $f" >&2
    exit 1
  fi
  platforms=$(awk '$1 == "platform" {print $2}' <<< "$load_cmds" | sort | uniq -c)
  echo "${platforms:-  no LC_BUILD_VERSION found}"
  if echo "$platforms" | awk 'NF {print $2}' | grep -vE '^(2|IOS)$' > /dev/null; then
    echo "Error: $f has objects for a platform other than iOS" >&2
    exit 1
  fi
  if grep -q 'LC_VERSION_MIN_MACOSX' <<< "$load_cmds"; then
    echo "Error: $f has objects marked for macOS" >&2
    exit 1
  fi
done

scripts/ios/update-pbxproj.sh
grep -hoE 'libHSsimplex-chat-[^ "/]+\.a' apps/ios/SimpleX.xcodeproj/project.pbxproj | sort -u
