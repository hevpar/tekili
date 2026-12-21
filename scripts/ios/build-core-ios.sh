#!/usr/bin/env bash
# Build the device core with the source-built GHC from the same runner.
# Invoke only after that compiler's FFI and Template Haskell tests pass.
set -euo pipefail

if [[ $# != 2 ]]; then
    echo "Usage: $0 <ghc963-stage1 work directory> <output-core.zip>" >&2
    exit 1
fi
recipe=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$1" && pwd)
src="$work/ghc-9.6.3"
compiler="$src/_build/ghc-stage1"
pkg="$src/_build/stage0/bin/aarch64-apple-ios-ghc-pkg"
boot="$work/boot-ghc"
target_cc="$work/toolchain/aarch64-apple-ios-clang"
target_cxx="$work/toolchain/aarch64-apple-ios-clang++"
test -s "$work/ffi/Probe.o"
test -s "$work/ffi/ProbeTH.o"
"$compiler" --info | tee "$work/core-compiler-info.txt"
grep -E '"Target platform".*aarch64-apple-ios' "$work/core-compiler-info.txt"
grep -E '"cross compiling".*YES' "$work/core-compiler-info.txt"
test "$("$compiler" --numeric-version)" = 9.6.3
test "$(xcrun lipo -archs "$work/ffi/Probe.o")" = arm64
test "$(xcrun lipo -archs "$work/ffi/ProbeTH.o")" = arm64

repo=$(pwd)
mkdir -p "$(dirname "$2")"
output=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
deps="$work/native-deps"
mkdir "$deps"
cd "$deps"
fetch() {
    local url=$1 file=$2 digest=$3
    curl --fail --location --silent --show-error --connect-timeout 30 \
        --max-time 300 --output "$file" "$url"
    printf '%s  %s\n' "$digest" "$file" | shasum -a 256 -c -
}

# Keep the libcrypto ABI in the OpenSSL 3 LTS line, using its current
# security-supported release. All native objects are compiled for iPhoneOS.
fetch https://github.com/openssl/openssl/releases/download/openssl-3.5.10/openssl-3.5.10.tar.gz \
    openssl-3.5.10.tar.gz 809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03
fetch https://ftp.gnu.org/gnu/gmp/gmp-6.3.0.tar.xz \
    gmp-6.3.0.tar.xz a3c2b80201b89e68616f4ad30bc66aee4927c3ce50e33929ca819d5c43538898
fetch https://downloads.haskell.org/~cabal/cabal-install-3.10.2.0/cabal-install-3.10.2.0-x86_64-darwin.tar.xz \
    cabal-install-3.10.2.0-x86_64-darwin.tar.xz cd64f2a8f476d0f320945105303c982448ca1379ff54b8625b79fb982b551d90
tar -xzf openssl-3.5.10.tar.gz
tar -xJf gmp-6.3.0.tar.xz
mkdir "$deps/cabal-bin"
tar -xJf cabal-install-3.10.2.0-x86_64-darwin.tar.xz -C "$deps/cabal-bin"
cabal="$deps/cabal-bin/cabal"
test "$("$cabal" --numeric-version)" = 3.10.2.0
openssl_dir="$deps/openssl-ios"
gmp_dir="$deps/gmp-ios"
sdk=$(xcrun --sdk iphoneos --show-sdk-path)

cd "$deps/openssl-3.5.10"
CC="$target_cc" CXX="$target_cxx" SDKROOT="$sdk" \
    ./Configure ios64-xcrun no-shared --prefix="$openssl_dir" --libdir=lib \
    -miphoneos-version-min=15.0
make -j3 build_libs
make install_dev
python3 "$recipe/verify-device-archives.py" "$openssl_dir/lib/libcrypto.a"

cd "$deps/gmp-6.3.0"
CC="$target_cc" CXX="$target_cxx" AR="$(xcrun --sdk iphoneos --find ar)" \
    RANLIB="$(xcrun --sdk iphoneos --find ranlib)" \
    ./configure --build=x86_64-apple-darwin --host=aarch64-apple-ios \
    --prefix="$gmp_dir" --disable-shared --enable-static --enable-cxx --with-pic
make -j3
make install
python3 "$recipe/verify-device-archives.py" "$gmp_dir/lib/libgmp.a" "$gmp_dir/lib/libgmpxx.a"

ffi="$src/_build/stage1/libffi/build/inst/lib/libffi.a"
test -f "$ffi"
python3 "$recipe/verify-device-archives.py" "$ffi"
pkg_wrapper="$work/target-ghc-pkg"
printf '#!/bin/sh\nexec "%s" --global-package-db="%s" "$@"\n' \
    "$pkg" "$src/_build/stage1/lib/package.conf.d" > "$pkg_wrapper"
chmod +x "$pkg_wrapper"

cd "$repo"
test ! -e cabal.project.local
cat > cabal.project.local <<EOF
package simplex-chat
    flags: +swift +client_library +tekili_ios
    static: True
    shared: False
    ghc-options: -threaded -DIOS

package simplexmq
    flags: +swift +client_library +commoncrypto
    extra-include-dirs: $openssl_dir/include
    extra-lib-dirs: $openssl_dir/lib

package direct-sqlcipher
    flags: +commoncrypto

package entropy
    flags: +DoNotGetEntropy
EOF
export PATH="$boot/bin:$PATH"
"$cabal" update
"$cabal" build -j3 --builddir="$work/cabal-dist" \
    --with-compiler="$compiler" --with-hc-pkg="$pkg_wrapper" \
    --with-hsc2hs="$boot/bin/hsc2hs" --hsc2hs-option=--cross-compile \
    lib:simplex-chat

package="$work/core-package"
mkdir "$package"
find "$work/cabal-dist/build" -type f -name 'libHSsimplex-chat-*.a' -exec cp {} "$package/" \;
cp "$ffi" "$gmp_dir/lib/libgmp.a" "$gmp_dir/lib/libgmpxx.a" "$openssl_dir/lib/libcrypto.a" "$package/"
python3 "$recipe/verify-device-archives.py" "$package/"*.a
nm -gU "$package/"libHSsimplex-chat-*-ghc*.a > "$work/combined-core-symbols.txt"
grep -Eq '[[:space:]]_chat_tekili_tor_policy_ready$' "$work/combined-core-symbols.txt"
grep -Eq '[[:space:]]_chat_migrate_init_key$' "$work/combined-core-symbols.txt"
grep -Eq '[[:space:]]_sqlite3_key$' "$work/combined-core-symbols.txt"
(
    cd "$package"
    zip -q -1 "$output" *.a
)
notices="$(dirname "$output")/native-core-licenses"
mkdir -p "$notices"
cp "$deps/openssl-3.5.10/LICENSE.txt" "$notices/OpenSSL-3.5.10-LICENSE.txt"
cp "$deps/gmp-6.3.0/"COPYING* "$notices/"
printf '%s\n' \
    'OpenSSL corresponding source: https://github.com/openssl/openssl/releases/tag/openssl-3.5.10' \
    'GMP corresponding source: https://ftp.gnu.org/gnu/gmp/gmp-6.3.0.tar.xz' \
    'GHC corresponding source: https://downloads.haskell.org/ghc/9.6.3/' > "$notices/SOURCES.txt"
shasum -a 256 "$output"
