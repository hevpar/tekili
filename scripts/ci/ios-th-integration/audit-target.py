"""Audit the actual target plan, package DB, interface and archive files."""
import hashlib
import json
import shlex
import subprocess
import sys
import tarfile
from pathlib import Path

root, work, proof, repo = map(Path, sys.argv[1:5])
phase = sys.argv[5]
if phase not in ("base", "full", "extra"):
    raise SystemExit(f"Unknown verification phase: {phase}")
plan_name = {"base": "base-plan.json", "full": "target-plan.json", "extra": "extra-plan.json"}[phase]
prefix = {"base": "base-", "full": "", "extra": "extra-"}[phase]
requested = {"base": ("bytestring", "text"), "full": ("bytestring", "text", "aeson"), "extra": ("direct-sqlcipher", "sqlcipher-simple", "file-embed", "raw-strings-qq")}[phase]
plan = json.loads((proof / plan_name).read_text())
items = {item["id"]: item for item in plan["install-plan"]}
closure = set()

def visit(unit):
    if unit in closure:
        return
    if unit not in items:
        raise SystemExit(f"Missing dependency in solver plan: {unit}")
    closure.add(unit)
    for dependency in items[unit].get("depends", []):
        visit(dependency)

for name in requested:
    matches = [item["id"] for item in items.values() if item["pkg-name"] == name
               and item.get("component-name", "lib") == "lib"]
    if len(matches) != 1:
        raise SystemExit(f"Ambiguous root library in target plan: {name}: {matches}")
    visit(matches[0])
dbs = sorted({p.parent for p in root.rglob("package.cache") if
              p.parent.name == "package.db" or p.parent.parent.name == "packagedb"})
if not dbs:
    raise SystemExit("No target Cabal package database found")

def fields(path):
    result = {}
    key = None
    for line in path.read_text().splitlines():
        if line.startswith((" ", "\t")) and key:
            result[key] += " " + line.strip()
        elif ":" in line:
            key, value = line.split(":", 1)
            result[key] = value.strip()
    return result

target_db = work / "ghc-9.6.3/_build/stage1/lib/package.conf.d"
units = {}
for db in [target_db, *dbs]:
    for conf in db.glob("*.conf"):
        data = fields(conf)
        if "id" not in data:
            raise SystemExit(f"Invalid target package record: {conf}")
        if data["id"] in units:
            raise SystemExit(f"Duplicate target unit: {data['id']}")
        units[data["id"]] = (db, data)

def paths(db, value):
    for item in shlex.split(value):
        p = Path(item.replace("${pkgroot}", str(db.parent))).resolve()
        if not p.is_relative_to(work.resolve()):
            raise SystemExit(f"Unexpected foreign library path: {p}")
        yield p

verified = []
for unit in sorted(closure):
    item = items[unit]
    if item.get("component-name", "lib") != "lib":
        raise SystemExit(f"Non-library component in target closure: {unit}")
    unit = item["id"]
    if unit not in units:
        raise SystemExit(f"Planned library missing its target registration: {unit}")
    db, data = units[unit]
    if item["type"] == "pre-existing":
        continue
    if data["name"] != item["pkg-name"] or data["version"] != item["pkg-version"]:
        raise SystemExit(f"Plan and registered unit disagree: {unit}")
    archives = []
    for lib in shlex.split(data.get("hs-libraries", "")):
        matches = [p / ("lib" + lib + ".a") for p in paths(db, data.get("library-dirs", "")) if (p / ("lib" + lib + ".a")).is_file()]
        if not matches:
            raise SystemExit(f"Missing target archive for {unit}: {lib}")
        archives.extend(matches)
    interfaces = sorted({p for directory in paths(db, data.get("import-dirs", "")) for p in directory.rglob("*.hi")})
    if not archives or not interfaces:
        raise SystemExit(f"No archive or interfaces for {unit}")
    subprocess.run([sys.executable, str(repo / "scripts/ios/verify-device-archives.py"), *map(str, archives)], check=True)
    subprocess.run([str(work / "target-ghc"), "--show-iface", str(interfaces[0])], check=True, stdout=subprocess.DEVNULL)
    def digest(p):
        return {"path": str(p), "sha256": hashlib.sha256(p.read_bytes()).hexdigest()}
    verified.append({"name": data["name"], "unit": unit, "version": data["version"], "abi": data.get("abi"),
                     "archives": [digest(p) for p in archives], "interfaces": [digest(p) for p in interfaces]})
    print(f"TARGET_PACKAGE_VERIFIED {unit}, {len(interfaces)} interfaces")
    (proof / (prefix + "verified-target-packages.json")).write_text(json.dumps(verified, indent=2))

selected = {}
for name in requested:
    matches = [x["unit"] for x in verified if x["name"] == name]
    if len(matches) != 1:
        raise SystemExit(f"No unique verified unit for {name}: {matches}")
    selected[name] = matches[0]
(proof / (prefix + "target-db-paths.txt")).write_text("".join(str(p) + "\n" for p in dbs))
(proof / (prefix + "target-selected-units.json")).write_text(json.dumps(selected, indent=2))
args = [str(work / "target-ghc-pkg"), "--no-user-package-db", *[f"--package-db={p}" for p in dbs]]
with (proof / (prefix + "target-package-dump.txt")).open("w") as out:
    subprocess.run([*args, "dump"], check=True, stdout=out)
subprocess.run([*args, "check"], check=True)

# Store path-preserving verified target package files and registrations.
# Restore at the original runner toolchain root, never into a host DB.
files = set()
for pkg in verified:
    for entry in pkg["archives"] + pkg["interfaces"]:
        files.add(Path(entry["path"]).resolve())
    db, metadata = units[pkg["unit"]]
    for field in ("include-dirs", "data-dir"):
        for directory in paths(db, metadata.get(field, "")):
            if directory.is_dir():
                files.update(p.resolve() for p in directory.rglob("*") if p.is_file())
for db in [target_db, *dbs]:
    files.update(p.resolve() for p in db.iterdir() if p.is_file())
if any(not p.is_relative_to(work.resolve()) for p in files):
    raise SystemExit("Package export contains an unexpected external path")
size = sum(p.stat().st_size for p in files)
if size <= 250 * 1024 * 1024:
    bundle = proof / (prefix + "verified-target-packages.tar.gz")
    with tarfile.open(bundle, "w:gz", compresslevel=5) as archive:
        for path in sorted(files):
            archive.add(path, arcname=path.relative_to(work.resolve()), recursive=False)
    digest = hashlib.sha256(bundle.read_bytes()).hexdigest()
    (proof / (prefix + "verified-target-package-bundle-SHA256")).write_text(
        f"{digest}  {bundle.name}\n"
    )
    print(f"TARGET_PACKAGE_BUNDLE {bundle.name} {size} uncompressed bytes")
else:
    print(f"Target package artifact budget exceeded: {size} bytes; verified manifest preserved.")
