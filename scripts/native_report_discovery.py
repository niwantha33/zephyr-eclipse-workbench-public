# SPDX-License-Identifier: Apache-2.0
"""Inventory native Zephyr report targets from a saved Ninja target listing."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import sys

MAX_BYTES = 16 * 1024 * 1024
TARGETS = ("ram_report", "rom_report", "traceconfig", "hardenconfig")
ENTRY = re.compile(r"(ram_report|rom_report|traceconfig|hardenconfig): [A-Za-z0-9_.-]+\Z")


def inspect(data):
    """Report exact root target observations, never infer executable readiness."""
    if len(data) > MAX_BYTES or b"\x00" in data:
        raise ValueError("Invalid or oversized target listing")
    text = data.decode("utf-8", errors="strict")
    counts = dict.fromkeys(TARGETS, 0)
    for line in text.splitlines():
        match = ENTRY.fullmatch(line)
        if match:
            counts[match.group(1)] += 1
    return {
        "schema_version": 1,
        "source": "user-supplied-ninja-target-listing",
        "sha256": hashlib.sha256(data).hexdigest(),
        "build_identity": "unverified",
        "execution": "not-attempted",
        "targets": [
            {"target": target,
             "state": "listed" if counts[target] == 1 else
                      "ambiguous" if counts[target] > 1 else "not-listed",
             "readiness": "unknown"}
            for target in TARGETS
        ],
    }


def read_listing(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Expected a regular local target-listing file")
    with path.open("rb") as stream:
        if not stat.S_ISREG(os.fstat(stream.fileno()).st_mode):
            raise ValueError("Expected a regular local target-listing file")
        return stream.read(MAX_BYTES + 1)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--listing", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        report = inspect(read_listing(args.listing))
    except (OSError, ValueError):
        print('{"status":"error","message":"Unreadable or invalid target listing"}',
              file=sys.stderr)
        return 2
    print(json.dumps(report, sort_keys=True, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
