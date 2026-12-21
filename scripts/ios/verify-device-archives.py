#!/usr/bin/env python3
"""Read-only verification of every object in a genuine device static archive."""

import argparse
import collections
import mmap
import struct
from pathlib import Path


def verify_archive(path):
    versions = collections.Counter()
    with path.open("rb") as stream, mmap.mmap(stream.fileno(), 0, access=mmap.ACCESS_READ) as data:
        if data[:8] != b"!<arch>\n":
            raise ValueError(f"{path}: not an ar archive")
        offset = 8
        while offset < len(data):
            header = data[offset:offset + 60]
            if len(header) != 60 or header[58:60] != b"`\n":
                raise ValueError(f"{path}: malformed archive header at {offset}")
            name = header[:16].decode("ascii").strip()
            size = int(header[48:58])
            start = offset + 60
            end = start + size
            if size < 0 or end > len(data):
                raise ValueError(f"{path}: malformed member size")
            if name.startswith("#1/"):
                name_size = int(name[3:])
                if not 0 <= name_size <= size:
                    raise ValueError(f"{path}: malformed member name")
                name = data[start:start + name_size].rstrip(b"\0").decode("utf-8", "replace")
                start += name_size
            if not (name.startswith("__.SYMDEF") or name in ("/", "//", "/SYM64/", "ARFILENAMES/")):
                member = f"{path.name}({name})"
                if end - start < 32:
                    raise ValueError(f"{member}: truncated Mach-O header")
                magic, cpu, _, kind, commands, command_size, _, _ = struct.unpack_from("<8I", data, start)
                if (magic, cpu, kind) != (0xFEEDFACF, 0x0100000C, 1):
                    raise ValueError(f"{member}: expected ARM64 Mach-O object")
                position = start + 32
                command_end = position + command_size
                if command_end > end:
                    raise ValueError(f"{member}: invalid load commands")
                platforms = []
                for _ in range(commands):
                    if position + 8 > command_end:
                        raise ValueError(f"{member}: truncated load command")
                    command, length = struct.unpack_from("<II", data, position)
                    if length < 8 or position + length > command_end:
                        raise ValueError(f"{member}: invalid command length")
                    if command == 0x32 and length >= 24:
                        platforms.append(struct.unpack_from("<III", data, position + 8))
                    elif command == 0x25 and length >= 16:
                        platforms.append((2, *struct.unpack_from("<II", data, position + 8)))
                    elif command in (0x24, 0x2F, 0x30):
                        raise ValueError(f"{member}: foreign platform")
                    position += length
                if len(platforms) != 1 or platforms[0][0] != 2:
                    raise ValueError(f"{member}: no unique iPhoneOS platform record")
                _, minimum, sdk = platforms[0]
                if not 0 < minimum <= 15 << 16:
                    raise ValueError(f"{member}: incompatible deployment version {minimum:#x}")
                versions[(minimum, sdk)] += 1
            offset = end + (end & 1)
        if not versions:
            raise ValueError(f"{path}: no device objects")
    print(f"{path}: {sum(versions.values())} ARM64 iPhoneOS objects; min/sdk counts {dict(versions)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+")
    arguments = parser.parse_args()
    for archive in arguments.archives:
        verify_archive(archive)
