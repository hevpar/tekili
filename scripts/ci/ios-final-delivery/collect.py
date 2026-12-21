"""Preserve experiment evidence without packaging the whole build tree."""

import hashlib
import os
from pathlib import Path
import shutil
import subprocess


runner_temp = Path(os.environ["RUNNER_TEMP"])
work = runner_temp / "ghc963-stage1"
src = work / "ghc-9.6.3"
output = runner_temp / "ghc963-stage1-evidence"
output.mkdir(exist_ok=True)
repo = Path(__file__).resolve().parents[3]
previous = repo / "scripts/ci/ghc963-ios-source-probe"
budget = 175 * 1024 * 1024
records = []


def preserve(path, destination):
    global budget
    if not path.is_file() or path.is_symlink():
        return
    size = path.stat().st_size
    if size > budget:
        records.append(f"OMITTED (size budget) {size} bytes {destination}")
        return
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    target = output / destination
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(path, target)
    budget -= size
    records.append(f"{digest.hexdigest()}  {destination}  ({size} bytes)")


for name in ("TorRuntime", "Info.plist"):
    preserve(runner_temp / "tekili-frameworks/TorRuntime.framework" / name, f"components/TorRuntime.framework/{name}")
preserve(runner_temp / "tekili-tor.log", "verification/tor-link.log")
(output / "source-commit.txt").write_text(os.environ.get("GITHUB_SHA", "") + "\n")
for path in (previous / "SHA256SUMS", previous / "ghc-9.6.3-ios.patch",
             Path(__file__).with_name("ghc-23385.patch"),
             Path(__file__).with_name("build-toolchain.sh"), Path(__file__)):
    preserve(path, f"recipe/{path.name}")
for name in ("config.log", "hadrian/cfg/system.config", "_build/stage1/lib/settings"):
    preserve(src / name, f"configuration/{Path(name).name}")
for name in ("host-ghc-info.txt", "cross-info.txt", "c-target.txt", "llc-version.txt",
             "opt-version.txt", "ffi-build-version.txt", "rts-loadcmds.txt",
             "stage0-original.log", "stage0-corrected.log", "stage0-link.log", "target-clang-argv.log",
             "target-original.rsp", "target-corrected.rsp", "rts-argument-reproduction.log",
             "rts-argument-corrected.log", "rts-base-archive-verification.log", "layout-probe.ll"):
    preserve(work / name, f"verification/{name}")

log = runner_temp / "ghc963-stage1.log"
if log.is_file():
    # Keep the head (provenance) and tail (latest progress/error) if the log grows.
    limit = 12 * 1024 * 1024
    if log.stat().st_size <= limit:
        preserve(log, "build.log")
    else:
        with log.open("rb") as stream:
            head = stream.read(limit // 2)
            stream.seek(-limit // 2, os.SEEK_END)
            tail = stream.read()
        excerpt = output / "build-excerpt.log"
        excerpt.write_bytes(head + b"\n--- middle omitted; see Actions logs ---\n" + tail)
        digest = hashlib.sha256(excerpt.read_bytes()).hexdigest()
        records.append(f"{digest}  build-excerpt.log (truncated log)")
        budget -= excerpt.stat().st_size

# Preserve completed outputs first. A partial build can leave candidate files;
# their Mach-O inspection and the workflow's result determine validation.
for name in ("Probe.hs", "Probe.o", "Probe.hi", "Probe_stub.h", "ProbeTH.hs", "ProbeTH.o", "template-haskell.log"):
    preserve(work / "ffi" / name, f"components/ffi/{name}")
for name in ("ghc-stage1", "stage0/bin/aarch64-apple-ios-ghc-pkg",
             "stage0/bin/aarch64-apple-ios-ghc"):
    preserve(src / "_build" / name, f"components/{name}")
for conf in sorted((src / "_build/stage1/lib/package.conf.d").glob("*.conf")):
    preserve(conf, f"components/stage1/lib/package.conf.d/{conf.name}")
for archive in sorted((src / "_build/stage1/lib").rglob("libHSrts*.a")):
    result = subprocess.run(["xcrun", "lipo", "-archs", str(archive)],
                            text=True, capture_output=True, check=False)
    if result.returncode == 0 and result.stdout.strip() == "arm64":
        preserve(archive, f"components/{archive.relative_to(src / '_build')}")
    else:
        records.append(f"OMITTED (unverified ARM64 archive) {archive.name}")
for archive in sorted((src / "_build/stage1/lib").rglob("libHSbase*.a")):
    result = subprocess.run(["xcrun", "lipo", "-archs", str(archive)],
                            text=True, capture_output=True, check=False)
    if result.returncode == 0 and result.stdout.strip() == "arm64":
        preserve(archive, f"components/{archive.relative_to(src / '_build')}")
    else:
        records.append(f"OMITTED (unverified ARM64 archive) {archive.name}")

(output / "manifest.txt").write_text("\n".join(records) + "\n")
print("\n".join(records))
print(f"Remaining artifact budget: {budget} bytes")
