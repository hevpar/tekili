#!/usr/bin/env bash
set -euo pipefail
# All Haskell libraries here are archived host ABI objects, built by 9.4.3.
"$boot/bin/ghc-pkg" --global-package-db="$host_db" field ghc id,depends | tee "$proof/host-ghc-package.txt"
grep -F 'base-4.17.0.0' "$proof/host-ghc-package.txt"
mkdir "$work/driver-build"
cp "$recipe/HookDriver.hs" "$work/driver-build/"
cd "$work/driver-build"
SDKROOT="$host_sdk" "$boot/bin/ghc" --make -v -clear-package-db -package-db "$host_db" -hide-all-packages \
  -package-id base-4.17.0.0 -package-id ghc-9.6.3 -package-id ghci-9.6.3 \
  -package-id template-haskell-2.20.0.0 -package-id binary-0.8.9.1 -package-id bytestring-0.11.5.2 \
  -package containers -package filepath HookDriver.hs -o "$work/ios-hook-driver"
test "$(xcrun lipo -archs "$work/ios-hook-driver")" = x86_64
xcrun vtool -show-build "$work/ios-hook-driver" | tee "$proof/driver-platform.txt"
shasum -a 256 "$work/ios-hook-driver" > "$proof/driver-SHA256"
# Preserve a reusable native driver after its successful architecture check,
# with a bounded artifact size. The executable is a verified host tool.
driver_size=$(stat -f %z "$work/ios-hook-driver")
if ((driver_size <= 157286400)); then
  cp "$work/ios-hook-driver" "$proof/"
  (cd "$proof" && shasum -a 256 ios-hook-driver > driver-binary-SHA256SUMS)
fi
