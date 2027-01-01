#!/usr/bin/env bash
set -euo pipefail

# The prefix is private to this build. Source tarballs may be cached, but
# both their bytes and the architecture of the produced libraries are checked.
target=${1:?iphoneos or host}
mkdir -p "${2:?output prefix}"
prefix=$(cd "$2" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
args=(--disable-shared --enable-static "--prefix=$prefix")
case "$target" in
    iphoneos)
        export CC="$(xcrun --sdk iphoneos -f clang)" CXX="$(xcrun --sdk iphoneos -f clang++)"
        export AR="$(xcrun --sdk iphoneos -f ar)" RANLIB="$(xcrun --sdk iphoneos -f ranlib)"
        export CFLAGS="-O2 -target arm64-apple-ios15.0 -isysroot $(xcrun --sdk iphoneos --show-sdk-path)"
        export CXXFLAGS="$CFLAGS" LDFLAGS="$CFLAGS"
        args+=(--host=aarch64-apple-darwin)
        ;;
    host) ;;
    *) exit 2 ;;
esac
mkdir -p "$prefix/notices"
build() {
    local name=$1 version=$2 digest=$3
    shift 3
    local archive="$name-$version.tar.gz"
    if [[ -f "${BETEL_SOURCE_CACHE:-$work}/$archive" ]]; then
        cp "$BETEL_SOURCE_CACHE/$archive" "$archive"
    else
        curl --fail --location --silent --show-error --max-time 120 --output "$archive" \
            "https://deb.debian.org/debian/pool/main/${name:0:1}/$name/${name}_${version}.orig.tar.gz"
    fi
    printf '%s  %s\n' "$digest" "$archive" | shasum -a 256 -c -
    tar -xzf "$archive"
    (cd "$name-$version"; ./configure "${args[@]}" "$@"; make -j3; make install)
}
build vo-amrwbenc 0.1.3 5652b391e0f0e296417b841b02987d3fd33e6c0af342c69542cbb016a71d9d4e
build opencore-amr 0.1.6 483eb4061088e2b34b358e47540b5d495a96cd468e361050fae615b1809dc4a1 \
    --disable-amrnb-encoder --disable-amrnb-decoder
cp vo-amrwbenc-0.1.3/COPYING "$prefix/notices/VisualOn-LICENSE.txt"
cat vo-amrwbenc-0.1.3/{NOTICE,amrwbenc/NOTICE,common/NOTICE} > "$prefix/notices/VisualOn-NOTICE.txt"
cp opencore-amr-0.1.6/LICENSE "$prefix/notices/OpenCORE-LICENSE.txt"
cp opencore-amr-0.1.6/opencore/NOTICE "$prefix/notices/OpenCORE-NOTICE.txt"
if [[ $target == iphoneos ]]; then
    for lib in libvo-amrwbenc.a libopencore-amrwb.a; do
        test "$(xcrun lipo -archs "$prefix/lib/$lib")" = arm64
    done
fi
