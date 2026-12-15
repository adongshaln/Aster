#!/usr/bin/env python3
"""Warm only Robolectric's Android SDK files, which Gradle's dependency cache misses."""
import argparse
import hashlib
import os
import re
import subprocess
import tempfile
from pathlib import Path

LOCK = Path(__file__).with_name("robolectric.sha512")
GROUP = "org/robolectric/android-all-instrumented"
REPOSITORIES = (
    "https://repo.maven.apache.org/maven2",
    "https://maven-central.storage-download.googleapis.com/maven2",
)


def matches(path, expected):
    if not path.is_file():
        return False
    digest = hashlib.sha512()
    with path.open("rb") as src:
        for chunk in iter(lambda: src.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest() == expected


def prepare(root, relative, expected, verify_only):
    target = root / relative
    if matches(target, expected):
        print("Verified", relative)
        return
    if verify_only:
        raise SystemExit(f"Missing file or incorrect SHA-512: {relative}")
    target.parent.mkdir(parents=True, exist_ok=True)
    for repo in REPOSITORIES:
        # Never put a partial response, a proxy error page or a mismatched jar on the test classpath.
        with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as stream:
            partial = Path(stream.name)
        try:
            result = subprocess.run([
                "curl", "-q", "--fail", "--silent", "--show-error", "--location", "--proto", "=https",
                "--connect-timeout", "10", "--max-time", "120", "--retry", "2", "--retry-max-time", "180",
                "--output", str(partial), f"{repo}/{GROUP}/{relative}"
            ], check=False)
            if result.returncode == 0 and matches(partial, expected):
                os.replace(partial, target)
                target.with_name(target.name + ".sha512").write_text(expected, encoding="ascii")
                print("Downloaded and verified", relative)
                return
        finally:
            if partial.exists():
                partial.unlink()
    raise SystemExit(f"No verified download for {relative}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify-only", action="store_true", help="Read the local repository without downloading")
    args = parser.parse_args()
    root = Path.home() / ".m2/repository" / GROUP
    lines = LOCK.read_text(encoding="ascii").splitlines()
    if not lines:
        raise SystemExit("Missing Robolectric checksums")
    for line in lines:
        expected, relative = line.split()
        if not re.fullmatch(r"[0-9a-f]{128}", expected) or not re.fullmatch(
            r"(\d+-robolectric-[\d-]+-i\d+)/android-all-instrumented-\1\.(jar|pom)", relative
        ):
            raise SystemExit(f"Invalid lock entry: {relative}")
        prepare(root, relative, expected, args.verify_only)


if __name__ == "__main__":
    main()
