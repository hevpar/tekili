"""Restore the verified target package units without modifying their binaries."""
import hashlib
import json
import shutil
import subprocess
import sys
import tarfile
import zipfile
from pathlib import Path, PurePosixPath

OLD_ROOT = "/Users/runner/work/_temp/ghc963-stage1"
OLD_XCODE = "/Applications/Xcode_16.4.app/Contents/Developer"
PACKAGES_SHA = "3a2e322af57bf5697d8eb7aa96c406c2ae3306875f91ed9bd163e3788f2c756d"
BUNDLES = {
    "base-verified-target-packages.tar.gz": "9f837a80a0dcd417d39e1fe84da1294cd213d90d9207a31a35ec07bbf4e24ef6",
    "verified-target-packages.tar.gz": "57ca7d9665ab57fb68390d7807a3b7dfe035101a67ac9c1a57a558d5fb4187d1",
}
PATH_FIELDS = {"import-dirs", "library-dirs", "library-dirs-static", "dynamic-library-dirs", "data-dir", "include-dirs", "haddock-interfaces", "haddock-html", "framework-dirs"}


def require_hash(path, expected):
    with path.open("rb") as source:
        actual = hashlib.file_digest(source, "sha256").hexdigest()
    if actual != expected:
        raise ValueError(f"SHA-256 mismatch: {path}")


def relocated_path(value, root):
    if not value.startswith(OLD_ROOT + "/"):
        raise ValueError(f"unexpected archived path: {value}")
    result = (root / value.removeprefix(OLD_ROOT + "/")).resolve()
    if not result.is_relative_to(root):
        raise ValueError(f"path escapes staging: {value}")
    return result


def relocate_conf(path, root, xcode):
    field = ""
    lines = []
    for line in path.read_text().splitlines(keepends=True):
        if line.strip() and not line[0].isspace():
            field = line.split(":", 1)[0]
        if OLD_ROOT in line or OLD_XCODE in line:
            if field not in PATH_FIELDS:
                raise ValueError(f"unexpected absolute path in {path.name} field {field}")
            line = line.replace(OLD_ROOT + "/", str(root) + "/").replace(OLD_XCODE + "/", str(xcode) + "/")
            if OLD_ROOT in line or OLD_XCODE in line:
                raise ValueError(f"unresolved absolute path in {path.name} field {field}")
        lines.append(line)
    result = "".join(lines)
    if result != path.read_text():
        path.write_text(result)


def restore(archive, root, proof, xcode):
    root = root.resolve(strict=True)
    proof = proof.resolve(strict=True)
    if not root.is_relative_to(Path.cwd().resolve()) or not root.name.startswith(".tekili-ghc-stage1."):
        raise ValueError("unsafe staging directory")
    target_db = root / "ghc-9.6.3/_build/stage1/lib/package.conf.d"
    if not target_db.is_dir():
        raise ValueError("verified target toolchain missing")
    require_hash(archive, PACKAGES_SHA)
    with zipfile.ZipFile(archive) as source:
        for name, sha in BUNDLES.items():
            bundle = proof / name
            with source.open(name) as original, bundle.open("xb") as output:
                shutil.copyfileobj(original, output)
            require_hash(bundle, sha)
            with tarfile.open(bundle, "r:gz") as tar:
                for member in tar.getmembers():
                    path = PurePosixPath(member.name)
                    if not member.isfile() or path.is_absolute() or ".." in path.parts or not member.name.startswith(("target-packages/", "ghc-9.6.3/_build/stage1/lib/package.conf.d/")):
                        raise ValueError(f"unexpected target package archive member: {member.name}")
                tar.extractall(root, filter="data")
        manifests = {}
        for name in ("base-verified-target-packages.json", "verified-target-packages.json"):
            packages = json.loads(source.read(name))
            for package in packages:
                for item in package["archives"] + package["interfaces"]:
                    item["path"] = str(relocated_path(item["path"], root))
                manifests[package["unit"]] = package
            (proof / name).write_text(json.dumps(packages, indent=2))
        if len(manifests) != 51:
            raise ValueError(f"expected 51 verified target units, found {len(manifests)}")
        for package in manifests.values():
            for item in package["archives"] + package["interfaces"]:
                require_hash(Path(item["path"]), item["sha256"])
            subprocess.run([sys.executable, "scripts/ios/verify-device-archives.py", *[item["path"] for item in package["archives"]]], check=True)
        (proof / "target-selected-units.json").write_bytes(source.read("target-selected-units.json"))
        dbs = [relocated_path(line, root) for line in source.read("target-db-paths.txt").decode().splitlines() if line]
    for db in [target_db, *dbs]:
        if not db.is_dir():
            raise ValueError(f"target package database missing: {db}")
        for conf in db.glob("*.conf"):
            relocate_conf(conf, root, xcode)
    (proof / "target-db-paths.txt").write_text("".join(f"{db}\n" for db in dbs))
    for conf in (root / "ghc-9.6.3/_build/stage0/lib/package.conf.d").glob("*.conf"):
        relocate_conf(conf, root, xcode)
    (proof / "restored-verified-target-units.json").write_text(json.dumps(list(manifests.values()), indent=2))
    print(f"TARGET_PACKAGE_SHA256_VERIFIED {len(manifests)} units")


if __name__ == "__main__":
    restore(*map(Path, sys.argv[1:]))
