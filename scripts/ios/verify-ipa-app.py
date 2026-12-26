#!/usr/bin/env python3
"""Verify an archived or extracted device application's identity and binaries."""

import plistlib
from pathlib import Path
import re
import subprocess
import sys


def run_tool(*args):
    print("Inspecting", *args, flush=True)
    return subprocess.check_output(args, text=True, timeout=90)


app = Path(sys.argv[1])
sdk = Path(run_tool("xcrun", "--sdk", "iphoneos", "--show-sdk-path").strip())
swiftc = Path(run_tool("xcrun", "--sdk", "iphoneos", "--find", "swiftc").strip())
swift_stubs = (sdk / "usr/lib/swift", swiftc.parent.parent / "lib/swift/iphoneos")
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
    print(run_tool("file", str(binary)).strip())
    arch = run_tool("xcrun", "lipo", "-archs", str(binary)).strip()
    assert arch == "arm64", (binary, arch)
    build = run_tool("xcrun", "vtool", "-show-build", str(binary))
    print(build)
    assert re.search(r"^\s*platform\s+(IOS|2)\s*$", build, re.MULTILINE), binary
    minimum = re.search(r"^\s*minos\s+(\d+\.\d+(?:\.\d+)?)", build, re.MULTILINE)
    assert minimum and tuple(map(int, minimum.group(1).split("."))) <= (15, 0, 0), binary
    dependencies = run_tool("xcrun", "otool", "-L", str(binary))
    print(dependencies)
    for line in dependencies.splitlines()[1:]:
        name = line.strip().split(" (", 1)[0]
        if name.startswith("@rpath/"):
            relative = name.removeprefix("@rpath/")
            if (frameworks / relative).exists():
                continue
            # iOS 15 provides Swift runtime libraries in the system shared cache.
            # Check the device SDK rather than accepting arbitrary missing libraries.
            assert re.fullmatch(r"libswift[A-Za-z0-9_]+\.dylib", relative), (binary, name)
            stub = Path(relative).with_suffix(".tbd")
            assert any((folder / stub).is_file() for folder in swift_stubs), (binary, name)
            print(f"{binary.name}: system Swift runtime {relative}")
        else:
            assert name.startswith(("/usr/lib/", "/System/Library/", "@loader_path/", "@executable_path/")), (binary, name)

for binary, expected in ((core, ["_chat_tekili_tor_policy_ready", "_chat_migrate_init_key",
                                "_chat_send_cmd_retry", "_haskell_init", "_hs_init_with_rtsopts"]),
                         (tor, ["_tekili_tor_start", "_tekili_tor_port"])):
    # Inspect the dynamic exports used by iOS without scanning the entire
    # Haskell symbol table, which times out on the combined framework.
    symbols = run_tool("xcrun", "dyld_info", "-exports", str(binary))
    present = set(re.findall(r"(?<![\w$])_[A-Za-z0-9_]+(?![\w$])", symbols))
    for symbol in expected:
        assert symbol in present, (binary, symbol)
    print(f"{binary.name}: required symbols present: {', '.join(expected)}")
