#!/usr/bin/env python3
"""Marks the arm64 macOS objects in static libraries as iOS device objects, in place.

Usage: scripts/ios/tekili-mac2ios.py --min-os 15.0 --sdk 26.2 <lib.a> [<lib.a> ...]

The core library is compiled on an arm64 macOS runner, so its objects say "macOS" in their
LC_BUILD_VERSION (or LC_VERSION_MIN_MACOSX) load command, and the iOS linker refuses them.
The code itself is the same for both platforms. This script sets the platform field to iOS and
the minimum OS and SDK fields to the given versions; LC_VERSION_MIN_MACOSX becomes
LC_VERSION_MIN_IPHONEOS. The fields have the same size on both platforms, so every member keeps
its size and offset, and the archive's symbol table stays valid.

Why not extract, rewrite and repack with ar and vtool: `ar x` writes members to files named after
them, and a Haskell archive has many members with the same name (Types.o, Internal.o, ...), so
extracting loses all but the last of each. vtool edits single Mach-O files only. Patching the
members inside the archive avoids both problems and needs nothing beyond python3 of the
Command Line Tools.

Every member must be a 64-bit arm64 Mach-O object of file type MH_OBJECT (or a symbol table);
anything else is an error,
so a library built for the wrong architecture fails here and not later in the Xcode link.
"""

import argparse
import os
import struct
import sys
import tempfile

AR_MAGIC = b"!<arch>\n"
AR_HEADER_SIZE = 60
MH_MAGIC_64 = 0xFEEDFACF
MACH_HEADER_64_SIZE = 32
CPU_TYPE_ARM64 = 0x0100000C
MH_OBJECT = 1

LC_VERSION_MIN_MACOSX = 0x24
LC_VERSION_MIN_IPHONEOS = 0x25
LC_VERSION_MIN_TVOS = 0x2F
LC_VERSION_MIN_WATCHOS = 0x30
LC_BUILD_VERSION = 0x32

PLATFORM_MACOS = 1
PLATFORM_IOS = 2

SYMBOL_TABLE_NAMES = ("/", "//", "/SYM64/", "ARFILENAMES/")


class PatchError(Exception):
    pass


def encode_version(text):
    """Encodes "15.0" or "26.2.1" as the Mach-O nibble format xxxx.yy.zz."""
    try:
        parts = [int(p) for p in text.split(".")]
    except ValueError:
        raise PatchError(f"not a version: {text!r}")
    if not 1 <= len(parts) <= 3 or any(p < 0 for p in parts):
        raise PatchError(f"not a version: {text!r}")
    parts += [0] * (3 - len(parts))
    major, minor, patch = parts
    if major > 0xFFFF or minor > 0xFF or patch > 0xFF:
        raise PatchError(f"version out of range: {text!r}")
    return major << 16 | minor << 8 | patch


def patch_object(buf, start, end, member, min_os, sdk):
    """Patches one Mach-O object in buf[start:end]; returns the number of version commands found."""
    if end - start < MACH_HEADER_64_SIZE:
        raise PatchError(f"{member}: too small for a Mach-O object")
    magic, cputype = struct.unpack_from("<II", buf, start)
    if magic != MH_MAGIC_64:
        raise PatchError(f"{member}: not a 64-bit Mach-O object (magic {magic:#010x})")
    if cputype != CPU_TYPE_ARM64:
        raise PatchError(f"{member}: not an arm64 object (cputype {cputype:#x})")
    filetype = struct.unpack_from("<I", buf, start + 12)[0]
    if filetype != MH_OBJECT:
        raise PatchError(f"{member}: Mach-O file type {filetype}, expected {MH_OBJECT} (MH_OBJECT)")
    ncmds, sizeofcmds = struct.unpack_from("<II", buf, start + 16)
    off = start + MACH_HEADER_64_SIZE
    cmds_end = off + sizeofcmds
    if cmds_end > end:
        raise PatchError(f"{member}: load commands run past the object")

    found = 0
    for _ in range(ncmds):
        if off + 8 > cmds_end:
            raise PatchError(f"{member}: truncated load command")
        cmd, cmdsize = struct.unpack_from("<II", buf, off)
        if cmdsize < 8 or off + cmdsize > cmds_end:
            raise PatchError(f"{member}: bad load command size {cmdsize}")
        if cmd == LC_BUILD_VERSION:
            if cmdsize < 24:
                raise PatchError(f"{member}: LC_BUILD_VERSION too small")
            platform = struct.unpack_from("<I", buf, off + 8)[0]
            if platform not in (PLATFORM_MACOS, PLATFORM_IOS):
                raise PatchError(f"{member}: unexpected platform {platform}")
            # platform, minos, sdk; the tool list after them is left as it is
            struct.pack_into("<III", buf, off + 8, PLATFORM_IOS, min_os, sdk)
            found += 1
        elif cmd in (LC_VERSION_MIN_MACOSX, LC_VERSION_MIN_IPHONEOS):
            if cmdsize < 16:
                raise PatchError(f"{member}: version load command too small")
            struct.pack_into("<I", buf, off, LC_VERSION_MIN_IPHONEOS)
            struct.pack_into("<II", buf, off + 8, min_os, sdk)
            found += 1
        elif cmd in (LC_VERSION_MIN_TVOS, LC_VERSION_MIN_WATCHOS):
            raise PatchError(f"{member}: built for tvOS or watchOS")
        off += cmdsize
    return found


def patch_archive(path, min_os, sdk):
    with open(path, "rb") as f:
        buf = bytearray(f.read())
    if buf[: len(AR_MAGIC)] != AR_MAGIC:
        raise PatchError(f"{path}: not a static library (an ar archive)")

    objects = 0
    without_version = []
    pos = len(AR_MAGIC)
    while pos < len(buf):
        if pos + AR_HEADER_SIZE > len(buf):
            if all(b == 0x0A for b in buf[pos:]):
                break
            raise PatchError(f"{path}: truncated member header at {pos}")
        header = bytes(buf[pos : pos + AR_HEADER_SIZE])
        if header[58:60] != b"`\n":
            raise PatchError(f"{path}: bad member header at {pos}")
        raw_name = header[0:16].decode("ascii", "replace").rstrip(" ")
        try:
            size = int(header[48:58].decode("ascii").strip())
        except ValueError:
            raise PatchError(f"{path}: bad member size at {pos}")
        body = pos + AR_HEADER_SIZE
        end = body + size
        if end > len(buf):
            raise PatchError(f"{path}: member at {pos} runs past the end")

        if raw_name.startswith("#1/"):
            # BSD long name: the name is stored at the start of the member's data
            try:
                name_len = int(raw_name[3:])
            except ValueError:
                raise PatchError(f"{path}: bad long name at {pos}")
            if name_len > size:
                raise PatchError(f"{path}: long name longer than the member at {pos}")
            name = bytes(buf[body : body + name_len]).rstrip(b"\0").decode("utf-8", "replace")
            obj_start = body + name_len
        else:
            name = raw_name
            obj_start = body

        if name.startswith("__.SYMDEF") or name in SYMBOL_TABLE_NAMES:
            pass
        else:
            member = f"{os.path.basename(path)}({name})"
            if patch_object(buf, obj_start, end, member, min_os, sdk) == 0:
                without_version.append(member)
            objects += 1

        pos = end + (end & 1)

    # write next to the library and rename, so an interrupted run leaves the old file
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(os.path.abspath(path)), prefix=".mac2ios-")
    try:
        with os.fdopen(fd, "wb") as f:
            f.write(buf)
        os.chmod(tmp, os.stat(path).st_mode & 0o7777)
        os.replace(tmp, path)
    except BaseException:
        if os.path.exists(tmp):
            os.unlink(tmp)
        raise

    print(f"{path}: {objects} objects marked for iOS")
    for member in without_version:
        print(f"  warning: {member} has no version load command, left as it is")
    print(f"{path}: {len(without_version)} objects without a version load command")
    return objects


def main():
    parser = argparse.ArgumentParser(description="Mark arm64 macOS objects in static libraries as iOS objects.")
    parser.add_argument("--min-os", required=True, help="minimum iOS version, e.g. 15.0")
    parser.add_argument("--sdk", required=True, help="iOS SDK version, e.g. 26.2")
    parser.add_argument("libraries", nargs="+")
    args = parser.parse_args()
    try:
        min_os = encode_version(args.min_os)
        sdk = encode_version(args.sdk)
        for path in args.libraries:
            if patch_archive(path, min_os, sdk) == 0:
                raise PatchError(f"{path}: no objects found")
    except (PatchError, OSError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
