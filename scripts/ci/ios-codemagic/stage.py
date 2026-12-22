"""Stage only the previously verified GHC artifact in an empty checkout directory."""
import hashlib
import shutil
import sys
import tarfile
import zipfile
from pathlib import Path

OUTER_SHA256 = "5e2ab06d2eced1679d33f01d171a2f785ba18f1d7f19dc819e5dd677d7c9c92f"
INNER_SHA256 = "2701665f989a70b6818385f7281a3d093490ba10d590386db17d2028bee44a37"
OLD_ROOT = b"/Users/runner/work/_temp/ghc963-stage1"
OLD_XCODE = b"/Applications/Xcode_16.4.app/Contents/Developer"
SETTINGS_SHA256 = "8aed7e7f0dff1f469974c62e722bc36d18b78df8b13f527508af376ec15b591c"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def require_hash(path, expected):
    actual = digest(path)
    if actual != expected:
        raise ValueError(f"SHA-256 mismatch: {path.name}: {actual}")
    print(f"SHA256_VERIFIED {path.name} {actual}")


def main():
    archive, root, developer = map(Path, sys.argv[1:])
    root = root.resolve(strict=True)
    if not root.is_relative_to(Path.cwd().resolve()) or any(root.iterdir()):
        raise ValueError("staging directory must be empty and inside checkout")
    if shutil.disk_usage(root).free < 10 * 1024**3:
        raise ValueError("less than 10 GiB available for toolchain and LLVM")
    require_hash(archive, OUTER_SHA256)
    inner = root / "ghc963-ios15-intel-runner.tar.gz"
    with zipfile.ZipFile(archive) as source, source.open(inner.name) as src, inner.open("xb") as dst:
        shutil.copyfileobj(src, dst)
    require_hash(inner, INNER_SHA256)
    with tarfile.open(inner, "r:gz") as source:
        source.extractall(root, filter="data")
    build = root / "ghc-9.6.3" / "_build"
    # Only the target settings need relocation. The Stage0 host package DB
    # contains bootstrap paths and must never be used as the target DB.
    settings = build / "stage1/lib/settings"
    require_hash(settings, SETTINGS_SHA256)
    original = settings.read_bytes()
    changed = original.replace(OLD_ROOT, str(root).encode()).replace(OLD_XCODE, str(developer).encode())
    settings.write_bytes(changed)
    print(f"RELOCATED_TEXT {settings}: root={original.count(OLD_ROOT)}, Xcode={original.count(OLD_XCODE)}")
    for package in sorted((build / "stage1/lib/package.conf.d").glob("*.conf")):
        data = package.read_bytes()
        if OLD_ROOT in data or OLD_XCODE in data:
            raise ValueError(f"unexpected absolute path in target package metadata: {package.name}")
    print("Target package metadata contains no original absolute prefixes; recache required")
    require_hash(build / "stage0/bin/aarch64-apple-ios-ghc", "a2e05059cc642ec4a49e8c1805d0bb47180282e9b0f50ff08c387829587e5dfc")
    require_hash(build / "stage0/bin/aarch64-apple-ios-ghc-pkg", "a9f92e2c575f9f4d99e5f701d90452128f17330b507c5aceadfaf1dd8f16ead8")


if __name__ == "__main__":
    main()
