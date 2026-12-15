#!/usr/bin/env python3
"""Read-only verification of the local Aster 6.0.0 handoff. No device or signing key required."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

PACKAGE = "com.adong.adchat"
CERTIFICATE = "3e4da1d062819d9f1065f85654de71ae5f0ad93aa10c52fc85faad0338a4e3b1"
# Pin the tested release files, not merely their filenames and version codes. A
# different signed rebuild must be reviewed separately, especially the rescue.
FILES = (
    (96, "5.3.1", "rollback/Aster-v5.3.1.apk",
     "ef149f445d070351884f1b11a03e067d6dc3ee38d7cffccd48f8075035e9cc25"),
    (97, "6.0.0", "local/Aster-v6.0.0.apk",
     "25bae6830b02499c9dde82c51bdc932b7b9fc24c2ef66f331d95e8fb71cf0697"),
    (98, "5.3.1-recovery.98", "rollback/Aster-recovery-5.3.1-98.apk",
     "65824f28c4f21fda097204822217ec296d3bd17ca4e9473e1c512a83767e9ecc"),
)


def require(condition, problem):
    if not condition:
        raise ValueError(problem)


def run(*args, data=None):
    result = subprocess.run(args, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode != 0:
        raise ValueError(f"{Path(args[0]).name} rejected input ({result.returncode})")
    return result.stdout


def verify_update(apk, code, name, digest, public_key, directory):
    manifest = apk.with_name("aster-update.json")
    require(0 < manifest.stat().st_size <= 65536, "Unexpected manifest size")
    envelope = json.loads(manifest.read_bytes())
    require(set(envelope) == {"payload", "signature"}, "Unexpected signed envelope")
    payload = base64.b64decode(envelope["payload"], validate=True)
    sig = directory / "update.sig"
    sig.write_bytes(base64.b64decode(envelope["signature"], validate=True))
    run("openssl", "dgst", "-sha256", "-verify", public_key, "-signature", sig, data=payload)
    with zipfile.ZipFile(apk) as archive:
        notes = archive.read(f"assets/{name}.txt").decode("utf-8").strip()
    expected = {
        "schema": 1, "packageName": PACKAGE, "versionCode": code, "versionName": name,
        "minSdk": 26, "apkBytes": apk.stat().st_size, "apkSha256": digest, "notes": notes,
    }
    require(json.loads(payload) == expected, f"Manifest does not match {apk.name}")


def verify(folder, tools):
    with tempfile.TemporaryDirectory(prefix="aster-verify-") as tmp:
        directory = Path(tmp)
        public_key = directory / "release.pub"
        baseline = None
        for code, version, filename, digest in FILES:
            apk = folder / filename
            require(apk.is_file() and not apk.is_symlink(), f"Missing regular file {filename}")
            require(hashlib.sha256(apk.read_bytes()).hexdigest() == digest, f"Unrecognized APK {filename}")
            report = run(tools / "apksigner", "verify", "--verbose", "--print-certs",
                         "--print-certs-pem", apk).decode("utf-8")
            require(f"Signer #1 certificate SHA-256 digest: {CERTIFICATE}" in report, "Certificate mismatch")
            require("Verified using v2 scheme (APK Signature Scheme v2): true" in report,
                    "API 26 signature verification failed")
            require(re.search(r"^Number of signers: 1$", report, re.M), "Unexpected signer count")
            if code == 96:
                pem = re.search(r"-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----", report, re.S)
                require(pem, "No baseline signing certificate")
                public_key.write_bytes(run("openssl", "x509", "-pubkey", "-noout",
                                           data=(pem.group() + "\n").encode("ascii")))
            meta = run(tools / "aapt", "dump", "badging", apk).decode("utf-8")
            title = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
            require(meta.startswith(title), f"Wrong package in {filename}")
            require("sdkVersion:'26'" in meta and "targetSdkVersion:'36'" in meta, "Wrong SDK level")
            permissions = sorted(line for line in meta.splitlines() if line.startswith("uses-permission"))
            if code == 96:
                baseline = permissions
            require(permissions and permissions == baseline, f"Permissions changed in {filename}")
            run(tools / "zipalign", "-c", "-P", "16", "4", apk)
            if code != 98:
                verify_update(apk, code, version, digest, public_key, directory)
            print("OK", code, filename, digest)
    print("Verified all three signed APKs and both release manifests. Only 97 is the daily upgrade.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="Directory containing local/ and rollback/")
    parser.add_argument("--tools", type=Path, help="Android SDK Build Tools 36.0.0 directory")
    args = parser.parse_args()
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if not args.tools and not sdk:
        parser.error("Set ANDROID_HOME or specify --tools")
    try:
        verify(args.folder.resolve(), args.tools or Path(sdk) / "build-tools" / "36.0.0")
    except (ValueError, TypeError, OSError, KeyError, zipfile.BadZipFile) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        sys.exit(1)
