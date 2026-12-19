#!/usr/bin/env python3
"""Verify that an APK's signer is registered for Android Google Sign-In.

Google Identity Services only issues an ID token to an APK whose package name and
signing certificate SHA-1 are registered as an Android OAuth client. A mismatch
still installs cleanly, but Google Sign-In fails with an error such as
"[28444] Developer console is not set up correctly".

This check runs after the release APK is built and before CI publishes it.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[1]
ANSI_ESCAPE_PATTERN = re.compile(r"\x1b\[[0-?]*[ -/]*[@-~]")
SHA1_PATTERN = re.compile(
    # Build-tools 37 prefixes these lines with "V2 Signer:" instead of the
    # older "Signer #1" label, so match the stable certificate suffix.
    r"certificate\s+SHA-?1\s+digest\s*:\s*([0-9a-fA-F:]+)",
    re.IGNORECASE,
)


def normalise_sha1(value: str) -> str:
    return value.replace(":", "").strip().lower()


def find_apksigner() -> Path:
    override = os.environ.get("APKSIGNER")
    if override:
        candidate = Path(override)
        if candidate.is_file():
            return candidate
        raise SystemExit(f"APKSIGNER does not point to a file: {override}")

    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        local_properties = REPO_ROOT / "local.properties"
        if local_properties.is_file():
            for raw_line in local_properties.read_text(encoding="utf-8").splitlines():
                line = raw_line.strip()
                if line.startswith("sdk.dir="):
                    # local.properties uses Java-property escaping for ':' and '\'.
                    sdk = re.sub(r"\\(.)", r"\1", line.split("=", 1)[1])
                    break

    candidates: list[Path] = []
    if sdk:
        build_tools = Path(sdk) / "build-tools"
        if build_tools.is_dir():
            for version_dir in sorted(build_tools.iterdir(), reverse=True):
                for name in ("apksigner", "apksigner.bat", "apksigner.exe"):
                    candidate = version_dir / name
                    if candidate.is_file():
                        candidates.append(candidate)
                        break

    for name in ("apksigner", "apksigner.bat"):
        found = shutil.which(name)
        if found:
            candidates.append(Path(found))

    if not candidates:
        raise SystemExit(
            "apksigner was not found. Set ANDROID_HOME/ANDROID_SDK_ROOT or APKSIGNER."
        )
    return candidates[0]


def read_signer_sha1(apk: Path, apksigner: Path) -> str:
    command = [str(apksigner), "verify", "--print-certs", str(apk)]
    if os.name == "nt" and apksigner.suffix.lower() in {".bat", ".cmd"}:
        command = ["cmd", "/c", *command]
    result = subprocess.run(command, capture_output=True, text=True)
    combined_output = ANSI_ESCAPE_PATTERN.sub(
        "", result.stdout + "\n" + result.stderr
    )
    if result.returncode != 0:
        sys.stderr.write(combined_output)
        raise SystemExit(f"apksigner could not verify {apk}")

    matches = SHA1_PATTERN.findall(combined_output)
    if not matches:
        sys.stderr.write(
            f"apksigner path: {apksigner}\n"
            f"apksigner exit code: {result.returncode}\n"
            "apksigner output:\n"
            f"{combined_output[:4000]}\n"
        )
        raise SystemExit(
            f"Could not read a signer SHA-1 from apksigner output for {apk}"
        )
    # Release builds have exactly one signer; checking the first is sufficient.
    return normalise_sha1(matches[0])


def registered_sha1s(google_services: Path, package_name: str | None) -> tuple[set[str], set[str]]:
    try:
        data = json.loads(google_services.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise SystemExit(f"Could not read {google_services}: {error}") from error

    hashes: set[str] = set()
    packages: set[str] = set()
    for client in data.get("client", []):
        client_info = client.get("client_info", {})
        android_info = client_info.get("android_client_info", {})
        client_package = android_info.get("package_name")
        if not client_package:
            continue
        packages.add(client_package)
        if package_name and client_package != package_name:
            continue
        for oauth_client in client.get("oauth_client", []):
            cert = oauth_client.get("android_info", {}).get("certificate_hash")
            if cert:
                hashes.add(normalise_sha1(cert))
    return hashes, packages


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument(
        "google_services",
        nargs="?",
        type=Path,
        default=REPO_ROOT / "app" / "google-services.json",
    )
    parser.add_argument(
        "--package",
        help="Only accept fingerprints registered for this Android package name",
    )
    args = parser.parse_args()

    if not args.apk.is_file():
        raise SystemExit(f"APK not found: {args.apk}")
    if not args.google_services.is_file():
        raise SystemExit(f"google-services.json not found: {args.google_services}")

    actual = read_signer_sha1(args.apk, find_apksigner())
    registered, packages = registered_sha1s(args.google_services, args.package)
    if actual in registered:
        print(f"Google Sign-In signing check passed: {actual} is registered in {args.google_services}.")
        return 0

    print(
        "Google Sign-In signing check FAILED: this APK's signer is not registered "
        "for an Android OAuth client in google-services.json.",
        file=sys.stderr,
    )
    print(f"  APK SHA-1: {actual}", file=sys.stderr)
    if registered:
        print(
            "  Registered SHA-1 values: " + ", ".join(sorted(registered)),
            file=sys.stderr,
        )
    else:
        print("  Registered SHA-1 values: none", file=sys.stderr)
    if args.package:
        print(f"  Package: {args.package}", file=sys.stderr)
    elif packages:
        print("  google-services.json packages: " + ", ".join(sorted(packages)), file=sys.stderr)
    print(
        "\nAdd this APK's SHA-1 to the Android app in Firebase Console (Project settings "
        "-> Your apps -> Add fingerprint), download the refreshed google-services.json, "
        "replace app/google-services.json, and rebuild. An APK signed by a certificate "
        "that is not registered will install but Google Sign-In will fail at runtime.",
        file=sys.stderr,
    )
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
