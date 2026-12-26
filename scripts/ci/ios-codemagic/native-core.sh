#!/usr/bin/env bash
set -euo pipefail
cd "${CM_BUILD_DIR:?}"
out="$CM_BUILD_DIR/.tekili-native-core"
mkdir "$out"
exec > >(tee "$out/build.log") 2>&1
test "$(uname -m)" = arm64
git rev-parse HEAD
export HOMEBREW_NO_AUTO_UPDATE=1 HOMEBREW_NO_INSTALL_CLEANUP=1
export MACOSX_DEPLOYMENT_TARGET=11.0
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fetch() {
    curl -fsSL --retry 2 --max-time 300 "$1" -o "$work/$2"
    printf '%s  %s\n' "$3" "$work/$2" | shasum -a 256 -c -
}
fetch https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-aarch64-apple-darwin.tar.xz ghc.tar.xz \
    e1cdf458926b2eaf52d2a8287d99a965040ff9051171f5c3b7467049cf0eb213
fetch https://downloads.haskell.org/~cabal/cabal-install-3.10.2.0/cabal-install-3.10.2.0-aarch64-darwin.tar.xz cabal.tar.xz \
    d2bd336d7397cf4b76f3bb0d80dea24ca0fa047903e39c8305b136e855269d7b
mkdir "$work/ghc" "$work/bin"
tar -xf "$work/ghc.tar.xz" -C "$work/ghc" --strip-components=1
tar -xf "$work/cabal.tar.xz" -C "$work/bin" cabal
export PATH="$work/bin:$PATH"
(
    cd "$work/ghc"
    ./configure --prefix="$work"
    make install
)
test "$(ghc --numeric-version)" = 9.6.3
test "$(cabal --numeric-version)" = 3.10.2.0
brew install openssl@3 libffi gmp
cabal update
TEKILI_CORE_FLAGS=+tekili_ios TEKILI_CABAL_OPTIMIZATION=--disable-optimization \
    bash scripts/ci/ios-sim/build-core.sh "$work/host.zip"
mkdir "$work/libs" "$out/native-core-licenses"
unzip -q "$work/host.zip" -d "$work/libs"
cp "$(brew --prefix openssl@3)/lib/libcrypto.a" "$work/libs/"
chmod u+w "$work/libs/"*.a
python3 scripts/ios/tekili-mac2ios.py --min-os 15.0 --sdk "$(xcrun --sdk iphoneos --show-sdk-version)" "$work/libs/"*.a
python3 scripts/ios/verify-device-archives.py "$work/libs/"*.a
(
    cd "$work/libs"
    zip -q -1 "$out/core.zip" *.a
)
cp "$(brew --prefix openssl@3)/LICENSE.txt" "$out/native-core-licenses/OpenSSL-LICENSE.txt"
cp "$(brew --prefix gmp)"/COPYING* "$out/native-core-licenses/"
brew list --versions openssl@3 libffi gmp > "$out/native-core-licenses/SOURCES.txt"
printf '%s\n' 'https://downloads.haskell.org/ghc/9.6.3/' 'https://formulae.brew.sh/' >> "$out/native-core-licenses/SOURCES.txt"
digest=$(shasum -a 256 "$out/core.zip" | awk '{print $1}')
TEKILI_SWIFT_OPTIMIZATION=-Onone bash scripts/ios/archive-verified-ipa.sh "$out/core.zip" "$digest" "$out/ipa"
