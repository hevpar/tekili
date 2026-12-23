"""Retrieve the two pinned inputs without logging credentials or signed URLs."""
import hashlib
import json
import os
import shutil
import sys
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

GHC = (
    "ghc963-ios15-intel-runner-toolchain.zip",
    "https://api.github.com/repos/benaverdal-alt/tekili-ios-private-artifacts/releases/tags/toolchain-9.6.3-ios15",
    100154770,
    "5e2ab06d2eced1679d33f01d171a2f785ba18f1d7f19dc819e5dd677d7c9c92f",
)
LLVM = (
    "clang+llvm-15.0.7-x86_64-apple-darwin21.0.tar.xz",
    "https://github.com/llvm/llvm-project/releases/download/llvmorg-15.0.7/clang%2Bllvm-15.0.7-x86_64-apple-darwin21.0.tar.xz",
    728344840,
    "d16b6d536364c5bec6583d12dd7e6cf841b9f508c4430d9ee886726bd9983f1c",
)
PACKAGES = (
    "tekili-ios-th-cxx-packages-evidence.zip",
    GHC[1],
    77735828,
    "3a2e322af57bf5697d8eb7aa96c406c2ae3306875f91ed9bd163e3788f2c756d",
)


class IntegrityError(ValueError):
    pass


class HTTPSRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urlsplit(newurl).scheme != "https":
            raise ValueError("non-HTTPS download redirect rejected")
        # Authorization is an unredirected header and must never be copied.
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def private_release_asset(opener, token, source):
    name, release_url, size, digest = source
    request = Request(release_url, headers={"User-Agent": "tekili-ios-preflight", "Accept": "application/vnd.github+json"})
    request.add_unredirected_header("Authorization", "Bearer " + token)
    with opener.open(request, timeout=60) as response:
        release = json.load(response)
    matches = [asset for asset in release.get("assets", []) if asset.get("name") == name]
    if len(matches) != 1:
        raise IntegrityError("private release must contain one matching asset")
    asset = matches[0]
    if asset.get("size") != size or asset.get("state") != "uploaded":
        raise IntegrityError("private release asset has incorrect size or state")
    if asset.get("digest") not in (None, "sha256:" + digest):
        raise IntegrityError("private release asset digest does not match")
    asset_id = asset.get("id")
    if type(asset_id) is not int or asset_id <= 0:
        raise IntegrityError("private release asset ID is invalid")
    # Construct the endpoint within the approved repository instead of trusting a response URL.
    url = f"https://api.github.com/repos/benaverdal-alt/tekili-ios-private-artifacts/releases/assets/{asset_id}"
    return name, url, size, digest


def download(opener, directory, source, token=None):
    name, url, expected_size, expected_hash = source
    partial = directory / (name + ".part")
    final = directory / name
    request = Request(url, headers={"User-Agent": "tekili-ios-preflight"})
    if token:
        request.add_unredirected_header("Authorization", "Bearer " + token)
        request.add_header("Accept", "application/octet-stream")
    sha256 = hashlib.sha256()
    size = 0
    try:
        with opener.open(request, timeout=60) as response, partial.open("xb") as output:
            while chunk := response.read(1024 * 1024):
                size += len(chunk)
                if size > expected_size:
                    raise IntegrityError("archive exceeds pinned size")
                sha256.update(chunk)
                output.write(chunk)
        if size != expected_size or sha256.hexdigest() != expected_hash:
            raise IntegrityError("archive size or SHA-256 mismatch")
        partial.rename(final)
    except Exception:
        partial.unlink(missing_ok=True)
        raise
    print(f"INPUT_VERIFIED {name} {size} bytes SHA256={expected_hash}")


def main():
    directory = Path(sys.argv[1]).resolve(strict=True)
    if not directory.is_dir() or any(directory.iterdir()):
        raise SystemExit("TRANSFER_BLOCKED: input directory must be empty")
    if shutil.disk_usage(directory).free < 10 * 1024**3:
        raise SystemExit("TRANSFER_BLOCKED: less than 10 GiB available for toolchain")
    token = os.environ.get("TEKILI_ARTIFACT_READ_TOKEN")
    if not token:
        raise SystemExit("TRANSFER_BLOCKED: Codemagic read-only artifact secret is missing")
    opener = build_opener(HTTPSRedirect())
    sources = ((PACKAGES, token),) if sys.argv[2:] == ["--packages-only"] else ((GHC, token), (LLVM, None))
    if sys.argv[2:] not in ([], ["--packages-only"]):
        raise SystemExit("TRANSFER_BLOCKED: unexpected input selection")
    for source, credential in sources:
        try:
            if source in (GHC, PACKAGES):
                source = private_release_asset(opener, credential, source)
            download(opener, directory, source, credential)
        except HTTPError as error:
            raise SystemExit(f"TRANSFER_BLOCKED: {source[0]} HTTP {error.code}") from None
        except IntegrityError as error:
            raise SystemExit(f"TRANSFER_BLOCKED: {source[0]} {error}") from None
        except (URLError, OSError, ValueError) as error:
            # Avoid printing exception details that may contain a signed URL.
            raise SystemExit(f"TRANSFER_BLOCKED: {source[0]} {type(error).__name__}; network or integrity check failed") from None


if __name__ == "__main__":
    main()
