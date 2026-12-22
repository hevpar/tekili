#!/usr/bin/env bash
set -euo pipefail
export TEKILI_RESTORE_FOR_EXTRA=1
export TEKILI_PROOF_DIR="$RUNNER_TEMP/ios-th-extra-evidence"
source scripts/ci/ios-th-resume/resume-accept.sh
extra_recipe="$repo/scripts/ci/ios-th-extra"
root="$work/target-packages"
extra="$root/extra-project"
mkdir "$extra" "$extra/cabal-bin"
export CABAL_DIR="$root/cabal-home"
cd "$extra"
fetch() {
    curl --fail --location --silent --show-error --max-time 360 "$1" -o "$2"
    printf '%s  %s\n' "$3" "$2" | shasum -a 256 -c -
}
fetch https://downloads.haskell.org/ghc/9.6.3/ghc-9.6.3-src.tar.xz ghc-src.tar.xz dfcde67b4aa550a0b8a1a9bb8105835dc999fad6397cce33d72fd55d21eb77f5
tar -xJf ghc-src.tar.xz ghc-9.6.3/libraries/directory ghc-9.6.3/libraries/unix ghc-9.6.3/libraries/integer-gmp
fetch https://downloads.haskell.org/~cabal/cabal-install-3.10.2.0/cabal-install-3.10.2.0-x86_64-darwin.tar.xz cabal.tar.xz cd64f2a8f476d0f320945105303c982448ca1379ff54b8625b79fb982b551d90
tar -xJf cabal.tar.xz -C cabal-bin
cabal="$extra/cabal-bin/cabal"
fetch https://hackage.haskell.org/package/Only-0.1/Only-0.1.tar.gz Only.tar.gz ab7aa193e8c257d3bda6b0b3c1cbcf74cdaa85ab08cb20c2dd62ba248c1ab265
fetch https://hackage.haskell.org/package/file-embed-0.0.15.0/file-embed-0.0.15.0.tar.gz file-embed.tar.gz f066b85d537a20252faa59489f6a854e4e8f39080f08730c9e195e418cec5bdd
fetch https://hackage.haskell.org/package/raw-strings-qq-1.1/raw-strings-qq-1.1.tar.gz raw-strings.tar.gz 2e011ec26aeaa53ab43c30b7d9b5b0f661f24b4ebef8884c12c571353c0fbed3
for archive in Only.tar.gz file-embed.tar.gz raw-strings.tar.gz; do tar -xzf "$archive"; done
clone_pin() {
    git init -q "$1"
    git -C "$1" fetch --depth 1 "https://github.com/simplex-chat/$1.git" "$2"
    git -C "$1" checkout --detach FETCH_HEAD
    test "$(git -C "$1" rev-parse HEAD)" = "$2"
}
clone_pin direct-sqlcipher 2330df3dc8c4b660674d3c02d76bb86f66c2abee
clone_pin sqlcipher-simple a46bd361a19376c5211f1058908fc0ae6bf42446
cat > cabal.project <<'EOF'
packages:
  ghc-9.6.3/libraries/directory
  ghc-9.6.3/libraries/unix
  # GHC 9.6.3's compatibility library delegates to the existing ghc-bignum backend.
  ghc-9.6.3/libraries/integer-gmp
  Only-0.1
  file-embed-0.0.15.0
  raw-strings-qq-1.1
  direct-sqlcipher
  sqlcipher-simple
index-state: 2023-12-11T23:46:17Z
tests: False
benchmarks: False
shared: False
library-profiling: False
# Permit only the pinned compatibility boot library; all others stay installed.
allow-boot-library-installs: True
package direct-sqlcipher
  flags: -systemlib +commoncrypto -openssl -tomcrypt
EOF
# The prior plan's verified iPhoneOS packages are pre-existing, not host packages.
python3 - "$proof/verified-target-packages.json" cabal.project <<'PY'
import json,sys
from pathlib import Path
plan=json.loads(Path(sys.argv[1]).read_text())
with Path(sys.argv[2]).open("a") as f:
    boot_constraints = ["base ==4.18.1.0", "base installed", "ghc-prim ==0.10.0", "ghc-prim installed",
                        "ghc-bignum ==1.3", "ghc-bignum installed", "rts ==1.0.2", "rts installed",
                        "template-haskell ==2.20.0.0", "template-haskell installed",
                        "integer-simple installed", "integer-gmp ==1.1"]
    verified = [p["name"]+" =="+p["version"]+", "+p["name"]+" installed" for p in plan]
    f.write("constraints: " + ",\n             ".join(boot_constraints + verified) + "\n")
PY
cp cabal.project "$proof/extra.project"
args=(--with-compiler="$work/target-ghc" --with-hc-pkg="$work/target-ghc-pkg"
  --with-gcc="$work/toolchain/aarch64-apple-ios-clang"
  --with-ar="$(xcrun --sdk iphoneos --find ar)" --with-ld="$(xcrun --sdk iphoneos --find ld)"
  --with-hsc2hs="$boot/bin/hsc2hs" --hsc2hs-option=--cross-compile
  --hsc2hs-option="--cc=$work/toolchain/aarch64-apple-ios-clang" -j2)
while IFS= read -r db; do args+=("--package-db=$db"); done < "$proof/target-db-paths.txt"
"$cabal" update
"$cabal" build "${args[@]}" --dry-run lib:direct-sqlcipher lib:sqlcipher-simple lib:file-embed lib:raw-strings-qq 2>&1 | tee "$proof/extra-plan.log"
cp dist-newstyle/cache/plan.json "$proof/extra-plan.json"
# Stop before building if the solver proposes rebuilding any existing boot library.
python3 - "$proof/extra-plan.json" <<'PY'
import json, sys
from pathlib import Path
items = json.loads(Path(sys.argv[1]).read_text())["install-plan"]
boot = {"base", "ghc-prim", "ghc-bignum", "rts", "template-haskell", "integer-simple"}
unexpected = [p["id"] for p in items if p["pkg-name"] in boot and p["type"] != "pre-existing"]
if unexpected:
    raise SystemExit(f"Existing boot packages must not be rebuilt: {unexpected}")
integer_gmp = [p for p in items if p["pkg-name"] == "integer-gmp"]
if len(integer_gmp) != 1 or integer_gmp[0]["pkg-version"] != "1.1":
    raise SystemExit(f"Expected exactly the official integer-gmp-1.1 compatibility unit: {integer_gmp}")
print("INTEGER_GMP_TARGET_PLAN_VERIFIED", integer_gmp[0]["id"], flush=True)
PY
"$cabal" build "${args[@]}" lib:direct-sqlcipher lib:sqlcipher-simple lib:file-embed lib:raw-strings-qq 2>&1 | tee "$proof/extra-build.log"
cp dist-newstyle/cache/plan.json "$proof/extra-plan.json"
python3 "$repo/scripts/ci/ios-th-integration/audit-target.py" "$root" "$work" "$proof" "$repo" extra
python3 - "$proof/extra-verified-target-packages.json" <<'PY'
import json,sys,subprocess
from pathlib import Path
packages=json.loads(Path(sys.argv[1]).read_text())
matches=[p for p in packages if p["name"]=="direct-sqlcipher"]
assert len(matches)==1
for archive in matches[0]["archives"]:
    symbols=subprocess.check_output(["xcrun","nm","-gU",archive["path"]], text=True)
    if any(line.rstrip().endswith(" _sqlite3_key") for line in symbols.splitlines()):
        print("SQLCIPHER_KEY_SYMBOL_VERIFIED",archive["path"])
        break
else:
    raise SystemExit("Required real SQLCipher key symbol missing")
PY

# Use the narrow validated driver and actual generator libraries.
recipe="$extra_recipe" bash "$repo/scripts/ci/ios-th-integration/build-driver.sh" 2>&1 | tee "$proof/extra-driver.log"
mkdir "$work/extra-fixture"
cp -R "$extra_recipe/fixtures/." "$work/extra-fixture/"
cd "$work/extra-fixture"
shasum -a 256 -c SHA256SUMS
export TEKILI_TARGET_BYTESTRING_UNIT=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["bytestring"])' "$proof/target-selected-units.json")
export TEKILI_TARGET_SQL_UNIT=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["sqlcipher-simple"])' "$proof/extra-target-selected-units.json")
file_embed_unit=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["file-embed"])' "$proof/extra-target-selected-units.json")
raw_unit=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["raw-strings-qq"])' "$proof/extra-target-selected-units.json")
db_args=()
while IFS= read -r db; do db_args+=(-package-db "$db"); done < "$proof/extra-target-db-paths.txt"
"$work/ios-hook-driver" "$target_lib" -v2 -fobject-code -fllvm -no-link -hide-all-packages \
  "${db_args[@]}" -package base -package text -package template-haskell \
  -package-id "$TEKILI_TARGET_BYTESTRING_UNIT" -package-id "$TEKILI_TARGET_SQL_UNIT" \
  -package-id "$file_embed_unit" -package-id "$raw_unit" 2>&1 | tee "$proof/extra-accept.log"
test "$(xcrun lipo -archs Main.o)" = arm64
xcrun vtool -show-build Main.o | tee "$proof/extra-Main.o.platform"
grep -Eq '^[[:space:]]*platform[[:space:]]+(IOS|2)[[:space:]]*$' "$proof/extra-Main.o.platform"
grep -Eq '^[[:space:]]*minos[[:space:]]+15\.0(\.0)?[[:space:]]*$' "$proof/extra-Main.o.platform"
python3 - <<'PY'
from pathlib import Path
data=Path("Main.o").read_bytes()
for p in (Path("migration.sql"),Path("raw.txt"),Path("src/Simplex/Chat/Image/DisplayP3-v4.icc")):
    literal=p.read_bytes()
    assert literal in data, f"Exact embedded payload absent: {p}"
    print("TARGET_LITERAL_BYTES_VERIFIED", p, len(literal))
PY
cp Main.o "$proof/extra-Main.o"
(cd "$proof" && shasum -a 256 extra-Main.o > extra-Main-SHA256SUMS)
echo 'EXTRA_TH_IOS_CODEGEN_PASS; no device runtime execution performed.'

# Prepare the actual core dependency solver using the original pinned
# production cabal.project and verified installed Aeson/SQLCipher units.
cd "$extra"
python3 - "$repo" "$proof" <<'PY'
import json,re,sys
from pathlib import Path
repo,proof=map(Path,sys.argv[1:])
project=(repo/"cabal.project").read_text()
project=re.sub(r"(?m)^packages: \.$",f"packages: {repo}",project,count=1)
# These precise pinned forks were built above. Retain all other source pins.
for name in ("aeson","direct-sqlcipher","sqlcipher-simple"):
    project=re.sub(r"(?m)^source-repository-package\n    type: git\n    location: https://github.com/simplex-chat/"+name+r"\.git\n    tag: [0-9a-f]+\n","",project)
packages=json.loads((proof/"verified-target-packages.json").read_text())+json.loads((proof/"extra-verified-target-packages.json").read_text())
verified={p["name"]:p["version"] for p in packages}
# Append installed constraints to the existing constraints stanza, not the
# production file. Cabal will refuse a plan that cannot use these units.
constraints=", ".join(name+" =="+version+", "+name+" installed" for name,version in sorted(verified.items()))
project=project.replace("constraints: zip +disable-bzip2 +disable-zstd","constraints: zip +disable-bzip2 +disable-zstd, "+constraints,1)
project+="\npackage simplex-chat\n    flags: +swift +client_library +tekili_ios -client_postgres\npackage simplexmq\n    flags: +swift +client_library +commoncrypto -client_postgres -server_postgres\npackage entropy\n    flags: +DoNotGetEntropy\ntests: False\nbenchmarks: False\nshared: False\nlibrary-profiling: False\n"
Path("core.project").write_text(project)
PY
cp core.project "$proof/core.project"
core_args=("${args[@]}")
while IFS= read -r db; do core_args+=("--package-db=$db"); done < "$proof/extra-target-db-paths.txt"
"$cabal" build "${core_args[@]}" --project-file=core.project --builddir=core-dist --dry-run lib:simplex-chat 2>&1 | tee "$proof/core-plan.log"
cp core-dist/cache/plan.json "$proof/core-plan.json"
# Compile the actual dependencies first. Production splice execution still
# requires a reviewed general capture/reify bridge; a failure stays visible.
"$cabal" build "${core_args[@]}" --project-file=core.project --builddir=core-dist --only-dependencies lib:simplex-chat 2>&1 | tee "$proof/core-dependencies.log"
