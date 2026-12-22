#!/usr/bin/env bash
# Register the GHC-provided system C++ metadata only after a real iPhoneOS
# compile/link probe. This package has no Haskell modules or dummy archive.
set -euo pipefail
probe="$root/cxx-probe"
mkdir "$probe"
cd "$probe"
cc="$work/toolchain/aarch64-apple-ios-clang"
cxx="$work/toolchain/aarch64-apple-ios-clang++"
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
cat > probe.cpp <<'CPP'
#include <stdexcept>
#include <string>
#include <iostream>
#ifndef _LIBCPP_VERSION
#error Expected Apple's libc++
#endif
int main(int argc, char **) {
    try {
        if (argc > 1) throw std::runtime_error(std::string("ios cxx"));
        std::cout << std::string("ios cxx");
    } catch (const std::exception& e) {
        std::cout << e.what();
    }
    return 0;
}
CPP
"$cxx" -v -std=c++17 -c probe.cpp -o probe.o
test "$(xcrun lipo -archs probe.o)" = arm64
xcrun vtool -show-build probe.o | tee "$proof/cxx-object-platform.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$proof/cxx-object-platform.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$proof/cxx-object-platform.txt"
# Same libc++ candidates tested by GHC's FP_FIND_CXX_STD_LIB macro.
libs=()
for candidate in 'c++ c++abi' 'c++ c++abi pthread' 'c++ cxxrt'; do
    read -r -a names <<< "$candidate"
    flags=()
    for name in "${names[@]}"; do flags+=("-l$name"); done
    if "$cc" -v probe.o "${flags[@]}" -o probe-device; then
        libs=("${names[@]}")
        break
    fi
done
(("${#libs[@]}" > 0)) || { echo 'No GHC-supported iPhoneOS C++ standard library combination linked.' >&2; exit 1; }
test "$(xcrun lipo -archs probe-device)" = arm64
xcrun vtool -show-build probe-device | tee "$proof/cxx-link-platform.txt"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$proof/cxx-link-platform.txt"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$proof/cxx-link-platform.txt"
xcrun otool -L probe-device | tee "$proof/cxx-linked-libraries.txt"
grep -F '/usr/lib/libc++' "$proof/cxx-linked-libraries.txt"
test -d "$sdk/usr/lib"
template="$root/ghc-9.6.3/mk/system-cxx-std-lib-1.0.conf.in"
test -f "$template"
python3 - "$template" "$proof/system-cxx-std-lib-1.0.conf" "$sdk/usr/lib" "${libs[*]}" <<'PY'
from pathlib import Path
import sys
src, dest, libdir, libs = sys.argv[1:]
config = Path(src).read_text()
for key, value in {
    "@CXX_STD_LIB_LIBS@": libs,
    "@CXX_STD_LIB_LIB_DIRS@": libdir,
    "@CXX_STD_LIB_DYN_LIB_DIRS@": libdir,
}.items():
    assert config.count(key) == 1, key
    config = config.replace(key, value)
Path(dest).write_text(config)
PY
# ghc-pkg registers the SDK-backed official metadata in the target database.
"$work/target-ghc-pkg" --global register "$proof/system-cxx-std-lib-1.0.conf"
"$work/target-ghc-pkg" --global field system-cxx-std-lib id,extra-libraries,library-dirs | tee "$proof/cxx-target-registration.txt"
grep -F 'system-cxx-std-lib-1.0' "$proof/cxx-target-registration.txt"
shasum -a 256 probe.o probe-device "$proof/system-cxx-std-lib-1.0.conf" > "$proof/cxx-SHA256SUMS"
echo 'Verified iPhoneOS C++ link and registered GHC system library metadata.'
