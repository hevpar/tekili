#!/usr/bin/env bash
# Build Têkilî from this repository.
#
#   scripts/build.sh android   unsigned release APKs (arm64-v8a, armeabi-v7a)
#   scripts/build.sh deb       Linux .deb (x86_64) with a clean RUNPATH
#   scripts/build.sh check-deb <file.deb>   only run the RUNPATH check on an existing package
#
# Needs JDK 17 (JAVA_HOME), the Android SDK (ANDROID_HOME) and NDK 23.1.7779620.
# The SimpleX core libraries must be copied in first, see README.md.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MP="$ROOT/apps/multiplatform"
GRADLE_OPTS_JVM="-Dorg.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8"

die() { echo "error: $*" >&2; exit 1; }

need_core_android() {
  local abi
  for abi in arm64-v8a armeabi-v7a; do
    for lib in libsimplex.so libsupport.so; do
      [ -f "$MP/common/src/commonMain/cpp/android/libs/$abi/$lib" ] \
        || die "missing core library $abi/$lib (copy it from the official SimpleX Chat release, see README.md)"
    done
  done
}

need_core_desktop() {
  [ -f "$MP/common/src/commonMain/cpp/desktop/libs/linux-x86_64/libsimplex.so" ] \
    || die "missing core library linux-x86_64/libsimplex.so (see README.md)"
}

# libapp-lib.so is built here and must have exactly $ORIGIN as run path. The core libraries come
# unchanged from the SimpleX Chat release and keep the run paths of the SimpleX build machine; for them
# the check only fails if a path of this machine (repository or home folder) shows up.
check_runpath_tree() {
  local dir="$1" bad=0 f rp
  command -v file >/dev/null || die "file is not installed"
  command -v readelf >/dev/null || die "readelf (binutils) is not installed"
  while IFS= read -r -d '' f; do
    file -b "$f" | grep -q '^ELF' || continue
    rp=$(readelf -d "$f" 2>/dev/null | sed -n 's/.*(R\(UN\)\{0,1\}PATH).*\[\(.*\)\]/\2/p')
    if [ "$(basename "$f")" = libapp-lib.so ]; then
      [ "$rp" = '$ORIGIN' ] && continue
    else
      [ -z "$rp" ] && continue
      case "$rp" in
        *"$ROOT"*|*"$HOME"*) ;;
        *) continue ;;
      esac
    fi
    echo "bad run path in ${f#"$dir"/}: ${rp:-none}" >&2
    bad=1
  done < <(find "$dir" -type f \( -name '*.so' -o -name '*.so.*' \) -print0)
  return $bad
}

check_deb() {
  local deb="$1" tmp
  tmp=$(mktemp -d)
  dpkg-deb -x "$deb" "$tmp"
  if check_runpath_tree "$tmp"; then
    echo "run paths ok: $deb"
    rm -rf "$tmp"
  else
    rm -rf "$tmp"
    die "package contains build paths: $deb"
  fi
}

build_android() {
  need_core_android
  (cd "$MP" && ./gradlew "$GRADLE_OPTS_JVM" assembleFossRelease)
  ls -1 "$MP"/android/build/outputs/apk/foss/release/*.apk
}

build_deb() {
  command -v patchelf >/dev/null || die "patchelf is not installed"
  command -v readelf >/dev/null || die "readelf (binutils) is not installed"
  command -v file >/dev/null || die "file is not installed"
  need_core_desktop
  (cd "$MP" && ./gradlew "$GRADLE_OPTS_JVM" :desktop:packageDeb)
  local deb tmp lib
  deb=$(ls -t "$MP"/release/main/deb/*.deb 2>/dev/null | head -1 || true)
  [ -n "$deb" ] || die "no .deb found in apps/multiplatform/release/main/deb/ (did :desktop:packageDeb fail?)"
  tmp=$(mktemp -d)
  dpkg-deb -R "$deb" "$tmp/pkg"
  while IFS= read -r -d '' lib; do
    patchelf --set-rpath '$ORIGIN' "$lib"
  done < <(find "$tmp/pkg" -type f -name 'libapp-lib.so' -print0)
  # md5sums must match the patched files
  if [ -f "$tmp/pkg/DEBIAN/md5sums" ]; then
    (cd "$tmp/pkg" && find . -path ./DEBIAN -prune -o -type f -print0 | sort -z \
      | xargs -0 md5sum | sed 's#  \./#  #' > DEBIAN/md5sums)
  fi
  dpkg-deb --root-owner-group -b "$tmp/pkg" "$deb" >/dev/null
  rm -rf "$tmp"
  check_deb "$deb"
  echo "$deb"
}

case "${1:-}" in
  android) build_android ;;
  deb) build_deb ;;
  check-deb) check_deb "${2:?usage: scripts/build.sh check-deb <file.deb>}" ;;
  *) echo "usage: scripts/build.sh android|deb|check-deb <file.deb>" >&2; exit 2 ;;
esac
