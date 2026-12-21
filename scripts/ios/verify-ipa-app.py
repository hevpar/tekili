#!/usr/bin/env python3
"""Verify an archived or extracted device application's identity and binaries."""

import plistlib
from pathlib import Path
import re
import subprocess
import sys


app = Path(sys.argv[1])
with (app / "Info.plist").open("rb") as stream:
    info = plistlib.load(stream)
assert info["CFBundleIdentifier"] == "chat.tekili.app"
assert info["CFBundleDisplayName"] == "Têkilî"
assert info["CFBundleShortVersionString"] == "7.1.3"
assert set(info["UIDeviceFamily"]) == {1, 2}
assert info["MinimumOSVersion"] == "15.0"
assert info["CFBundleSupportedPlatforms"] == ["iPhoneOS"]

frameworks = app / "Frameworks"
binaries = [app / info["CFBundleExecutable"]]
for framework in sorted(frameworks.glob("*.framework")):
    with (framework / "Info.plist").open("rb") as stream:
        framework_info = plistlib.load(stream)
    binaries.append(framework / framework_info["CFBundleExecutable"])
binaries.extend(sorted(frameworks.glob("*.dylib")))
core = frameworks / "SimpleXChat.framework/SimpleXChat"
tor = frameworks / "TorRuntime.framework/TorRuntime"
assert core in binaries and tor in binaries

for binary in binaries:
    print(subprocess.check_output(["file", str(binary)], text=True).strip())
    arch = subprocess.check_output(["xcrun", "lipo", "-archs", str(binary)], text=True).strip()
    assert arch == "arm64", (binary, arch)
    build = subprocess.check_output(["xcrun", "vtool", "-show-build", str(binary)], text=True)
    print(build)
    assert re.search(r"^\s*platform\s+(IOS|2)\s*$", build, re.MULTILINE), binary
    minimum = re.search(r"^\s*minos\s+(\d+\.\d+(?:\.\d+)?)", build, re.MULTILINE)
    assert minimum and tuple(map(int, minimum.group(1).split("."))) <= (15, 0, 0), binary
    dependencies = subprocess.check_output(["xcrun", "otool", "-L", str(binary)], text=True)
    print(dependencies)
    for line in dependencies.splitlines()[1:]:
        name = line.strip().split(" (", 1)[0]
        if name.startswith("@rpath/"):
            assert (frameworks / name.removeprefix("@rpath/")).exists(), (binary, name)
        else:
            assert name.startswith(("/usr/lib/", "/System/Library/", "@loader_path/", "@executable_path/")), (binary, name)

for binary, expected in ((core, ["_chat_tekili_tor_policy_ready", "_chat_migrate_init_key",
                                "_chat_send_cmd_retry", "_haskell_init", "_hs_init_with_rtsopts"]),
                         (tor, ["_tekili_tor_start", "_tekili_tor_port"])):
    symbols = subprocess.check_output(["xcrun", "nm", "-gU", str(binary)], text=True)
    present = {line.split()[-1] for line in symbols.splitlines() if line.split()}
    for symbol in expected:
        assert symbol in present, (binary, symbol)
    print(f"{binary.name}: required symbols present: {', '.join(expected)}")
