#!/usr/bin/env python3
"""Fetch the pinned native Projections CLI for plugin builds."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import tempfile
from urllib.request import Request, urlopen

REPO = "githubnext/projections"
TAG = "v0.7.0"
RELEASE = f"https://github.com/{REPO}/releases/download/{TAG}"
# Digests from https://github.com/githubnext/projections/releases/expanded_assets/v0.7.0
SHA256 = {
    "darwin-amd64": "e4bb713626b044b3e4536b3adf6d32132d25e87c0eb7063a2387ee172f5bae0c",
    "darwin-arm64": "8c979a528b4fe6518a3f668307dec604a10b1fb9ade6af8e9ee91fa8280615b0",
    "linux-amd64": "fe8c198e579dfd583bbc53a38438128ffa6c1ba20ac784239e2383186b4525c6",
    "linux-arm64": "ff9dfd7634ad22cc3389565ab4ba970dd4146e78ee67e4fdbdfd80b2e587e6da",
    "windows-amd64": "9ab8ac596b21befa8e67fd1661c0e606a43a38a4cf5f3b5019439ea5433f2226",
    "windows-arm64": "389baa2987ef3e0898ef1ca665d84df5698f25e38e23587c649c2e9ac275d7fa",
}
LICENSE_SHA256 = "67cc4ef5b7e49996d467f1e4337bcb1b6f4862047b67277730be2735e0945c38"
REPOSITORY_ID = "1457238537"


def native_target():
    system = platform.system().lower()
    machine = platform.machine().lower()
    arch = {"x64": "amd64", "x86_64": "amd64", "aarch64": "arm64"}.get(machine, machine)
    target = f"{system}-{arch}"
    if target not in SHA256:
        raise ValueError(f"Unsupported host {system}/{machine}; pass --target for cross-packaging.")
    return target


def download(url, path):
    with urlopen(Request(url, headers={"User-Agent": "projections-idea-build"}), timeout=90) as response:
        with path.open("wb") as output:
            shutil.copyfileobj(response, output)


def verify_digest(path, expected):
    with path.open("rb") as source:
        actual = hashlib.file_digest(source, "sha256").hexdigest()
    if actual != expected:
        raise ValueError(f"SHA-256 mismatch for {path.name}: expected {expected}, got {actual}.")


def verify_attestation(binary, bundle):
    gh = shutil.which("gh")
    if gh is None:
        raise ValueError("--verify-attestation requires a GitHub CLI with attestation support.")
    result = subprocess.run(
        [
            gh, "attestation", "verify", str(binary), "--hostname", "github.com", "--repo", REPO,
            "--bundle", str(bundle), "--source-ref", f"refs/tags/{TAG}",
            "--cert-identity", f"https://github.com/{REPO}/.github/workflows/release-approval.yml@refs/tags/{TAG}",
            "--format", "json",
        ],
        check=True,
        capture_output=True,
        text=True,
    )
    attestations = json.loads(result.stdout)
    if not attestations or not all(
        str(item["verificationResult"]["signature"]["certificate"]["sourceRepositoryIdentifier"]) == REPOSITORY_ID
        for item in attestations
    ):
        raise ValueError(f"Unexpected source repository for {binary.name}.")


def fetch(target, attest):
    name = f"gh-projections-{target}" + (".exe" if target.startswith("windows-") else "")
    dest = Path(__file__).resolve().parents[1] / "build" / "upstream"
    dest.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".fetch-", dir=dest) as directory:
        stage = Path(directory)
        binary = stage / name
        license_file = stage / "LICENSE"
        download(f"{RELEASE}/{name}", binary)
        verify_digest(binary, SHA256[target])
        download(f"https://raw.githubusercontent.com/{REPO}/{TAG}/LICENSE", license_file)
        verify_digest(license_file, LICENSE_SHA256)
        if attest:
            bundle = stage / f"{name}.sigstore.json"
            download(f"{RELEASE}/{bundle.name}", bundle)
            verify_attestation(binary, bundle)
        if os.name != "nt":
            binary.chmod(0o755)
        os.replace(license_file, dest / license_file.name)
        os.replace(binary, dest / binary.name)
    print(f"Verified and staged {name} ({TAG}).")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", choices=SHA256, help="target to fetch (default: this host)")
    parser.add_argument("--verify-attestation", action="store_true", help="also verify the GitHub build attestation")
    args = parser.parse_args()
    try:
        fetch(args.target or native_target(), args.verify_attestation)
    except subprocess.CalledProcessError as exc:
        parser.exit(1, f"Attestation verification failed: {exc.stderr or exc}\n")
    except (OSError, ValueError, KeyError, TypeError) as exc:
        parser.exit(1, f"Cannot stage Projections CLI: {exc}\n")


if __name__ == "__main__":
    main()
