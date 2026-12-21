"""Verify official prefetched dependencies against the GHC source release plan."""

import hashlib
import json
import sys
import tarfile
from pathlib import Path

plan_path = Path(sys.argv[1])
archive_path = Path(sys.argv[2])
plan = json.loads(plan_path.read_text(encoding="utf-8"))

with tarfile.open(archive_path) as archive:
    files = {
        member.name.removeprefix("./"): member
        for member in archive.getmembers()
        if member.isfile()
    }

    def contents(name):
        return archive.extractfile(files[name]).read()

    if json.loads(contents("plan-bootstrap.json")) != plan:
        sys.exit("Bootstrap plan differs from the verified GHC source release")

    checked = 0
    for dependency in plan["dependencies"]:
        if dependency["source"] != "hackage":
            continue
        package = dependency["package"]
        version = dependency["version"]
        for filename, hash_key in (
            (f"{package}-{version}.tar.gz", "src_sha256"),
            (f"{package}.cabal", "cabal_sha256"),
        ):
            calculated = hashlib.sha256(contents(filename)).hexdigest()
            if calculated != dependency[hash_key]:
                sys.exit(f"SHA-256 mismatch: {filename}")
            print(f"Verified {calculated}  {filename}")
            checked += 1
    print(f"Verified {checked} dependency files against the official plan")
