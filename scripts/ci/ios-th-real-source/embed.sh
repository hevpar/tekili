#!/usr/bin/env bash
set -euo pipefail
repo=$1
work=$2
native=$3
proof=$4
host="$native/bin/ghc"
cross="$work/ghc-9.6.3/_build/ghc-stage1"
db="$work/ghc-9.6.3/_build/stage1/lib/package.conf.d"
mkdir "$proof"
cd "$proof"
mkdir -p src/Simplex/Chat/Image
cp "$repo/src/Simplex/Chat/Image/DisplayP3-v4.icc" src/Simplex/Chat/Image/
cp "$repo/scripts/ci/ios-th-real-source/EmbedCapture.hs" .
cp "$repo/scripts/ci/ios-th-real-source/EmbedMain.hs" Main.hs
python3 - "$repo" <<'PY'
from pathlib import Path
import sys
source = (Path(sys.argv[1]) / 'src/Simplex/Chat/Image.hs').read_text()
line = next(line for line in source.splitlines() if line.startswith('displayP3 = $(embedFile '))
assert line == 'displayP3 = $(embedFile "src/Simplex/Chat/Image/DisplayP3-v4.icc")'
Path('all-bytes.bin').write_bytes(bytes(range(256)))
Path('empty.bin').write_bytes(b'')
Path('NativeEmbed.hs').write_text('''{-# LANGUAGE TemplateHaskell #-}
module NativeEmbed where
import Data.ByteString (ByteString)
import Data.FileEmbed (embedFile)
import EmbedCapture (capture)
displayP3 :: ByteString
''' + line + '''
capturedP3 = $(capture "p3" (embedFile "src/Simplex/Chat/Image/DisplayP3-v4.icc"))
allBytes = $(embedFile "all-bytes.bin")
capturedAll = $(capture "all" (embedFile "all-bytes.bin"))
emptyBytes = $(embedFile "empty.bin")
capturedEmpty = $(capture "empty" (embedFile "empty.bin"))
''')
PY

curl --fail --location --silent --show-error --max-time 120 \
    https://hackage.haskell.org/package/file-embed-0.0.15.0/file-embed-0.0.15.0.tar.gz -o file-embed.tar.gz
printf '%s  %s\n' f066b85d537a20252faa59489f6a854e4e8f39080f08730c9e195e418cec5bdd file-embed.tar.gz | shasum -a 256 -c -
tar -xzf file-embed.tar.gz
host_sdk=$(xcrun --sdk macosx --show-sdk-path)
SDKROOT="$host_sdk" "$host" --make -fforce-recomp -ddump-splices \
    -ifile-embed-0.0.15.0 -c NativeEmbed.hs 2>&1 | tee native-splice.log
cmp p3.raw src/Simplex/Chat/Image/DisplayP3-v4.icc
cmp all.raw all-bytes.bin
cmp empty.raw empty.bin
cat p3.names.txt p3.original-pprint.txt
grep -F '<binary data>' p3.original-pprint.txt
{
    printf '%s\n' '{-# LANGUAGE MagicHash #-}' '{-# LANGUAGE ForeignFunctionInterface #-}' 'module GeneratedEmbed where' \
        'import Data.ByteString (ByteString)' 'import qualified Data.ByteString as B' \
        'import qualified Data.ByteString.Unsafe' 'import qualified GHC.IO.Unsafe' 'import Foreign.C.Types (CInt (..))'
    printf 'displayP3 :: ByteString\ndisplayP3 = %s\n' "$(cat p3.generated-expr.hs)"
    printf 'allBytes :: ByteString\nallBytes = %s\n' "$(cat all.generated-expr.hs)"
    printf 'emptyBytes :: ByteString\nemptyBytes = %s\n' "$(cat empty.generated-expr.hs)"
    printf '%s\n' 'foreign export ccall "tekili_icc_byte" iccByte :: CInt -> CInt' \
        'iccByte :: CInt -> CInt' 'iccByte i = fromIntegral (B.index displayP3 (fromIntegral i))'
} > GeneratedEmbed.hs
SDKROOT="$host_sdk" "$host" --make -ifile-embed-0.0.15.0 Main.hs -o host-embed-test 2>&1 | tee native-regression-build.log
./host-embed-test | tee native-regression.log
cat > MissingEmbed.hs <<'HS'
{-# LANGUAGE TemplateHaskell #-}
module MissingEmbed where
import Data.FileEmbed (embedFile)
missing = $(embedFile "missing-fixture.bin")
HS
if SDKROOT="$host_sdk" "$host" --make -ifile-embed-0.0.15.0 -c MissingEmbed.hs > missing-file.log 2>&1; then
    echo 'ERROR: absent input was accepted' >&2
    exit 1
fi
grep -Ei 'missing-fixture.bin|does not exist' missing-file.log
shasum -a 256 p3.raw all.raw empty.raw GeneratedEmbed.hs | tee native-SHA256SUMS
echo 'PASS: original embedFile and exact captured AST replay are byte-equivalent on host.'

echo '=== Build actual target bytestring 0.11.5.2 from the pinned GHC source ==='
mkdir target-dep
cd target-dep
curl --fail --location --silent --show-error --max-time 300 \
    https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-src.tar.xz -o ghc-src.tar.xz
printf '%s  %s\n' dfcde67b4aa550a0b8a1a9bb8105835dc999fad6397cce33d72fd55d21eb77f5 ghc-src.tar.xz | shasum -a 256 -c -
tar -xJf ghc-src.tar.xz ghc-9.6.3/libraries/bytestring
printf '#!/bin/sh\nexec /bin/sh "%s" "$@"\n' "$cross" > "$work/target-ghc"
printf '#!/bin/sh\nexec "%s" --global-package-db="%s" "$@"\n' \
    "$work/ghc-9.6.3/_build/stage0/bin/aarch64-apple-ios-ghc-pkg" "$db" > "$work/target-ghc-pkg"
chmod +x "$work/target-ghc" "$work/target-ghc-pkg"
cd ghc-9.6.3/libraries/bytestring
SDKROOT="$host_sdk" "$native/bin/runghc" Setup.hs configure \
    --with-compiler="$work/target-ghc" --with-hc-pkg="$work/target-ghc-pkg" \
    --with-gcc="$work/toolchain/aarch64-apple-ios-clang" \
    --with-ar="$(xcrun --sdk iphoneos --find ar)" \
    --with-ld="$(xcrun --sdk iphoneos --find ld)" \
    --package-db=clear --package-db="$db" --prefix="$work/target-extra" \
    --disable-shared --enable-static --disable-library-profiling 2>&1 | tee "$proof/bytestring-configure.log"
SDKROOT="$host_sdk" "$native/bin/runghc" Setup.hs build 2>&1 | tee "$proof/bytestring-build.log"
SDKROOT="$host_sdk" "$native/bin/runghc" Setup.hs copy
SDKROOT="$host_sdk" "$native/bin/runghc" Setup.hs register --gen-pkg-config="$proof/bytestring-target.conf"
"$work/target-ghc-pkg" --package-db="$db" register "$proof/bytestring-target.conf"
find "$work/target-extra" -name 'libHSbytestring*.a' -exec python3 "$repo/scripts/ios/verify-device-archives.py" {} + \
    | tee "$proof/bytestring-archive.log"
grep -q 'ARM64 iPhoneOS objects' "$proof/bytestring-archive.log"
cd "$proof"
"$work/target-ghc" -v -fllvm -fforce-recomp -c GeneratedEmbed.hs -o GeneratedEmbed.o 2>&1 | tee target-build.log
test "$(xcrun lipo -archs GeneratedEmbed.o)" = arm64
xcrun vtool -show-build GeneratedEmbed.o | tee target-platform.txt
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' target-platform.txt
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' target-platform.txt
xcrun nm -gU GeneratedEmbed.o | grep -E '[[:space:]]_tekili_icc_byte$'
python3 - <<'PY'
from pathlib import Path
obj = Path('GeneratedEmbed.o').read_bytes()
for path in ('p3.raw', 'all.raw'):
    data = Path(path).read_bytes()
    assert data in obj, f'{path}: exact byte sequence absent from target object'
    print(f'{path}: exact {len(data)} bytes retained in iPhoneOS object')
PY
shasum -a 256 GeneratedEmbed.o | tee target-SHA256SUMS
echo 'PASS: real file-embed AST, host byte equality, verified target bytestring and exact embedded data in iOS object.'
