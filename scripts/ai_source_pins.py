#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""AI01-P01: collect candidate source pins from one prepared Zephyr release.

This is source evidence, not an approval, dependency closure or build result.
No downloads, installation, model execution or workspace modification.
"""
import argparse
import json
from pathlib import Path
import re
import sys
from urllib.parse import urlsplit

TOOLS = Path(__file__).resolve().parents[1] / "plugins/io.github.niwantha33.zew.ui/tools"
RELEASES = {"v3.7.0": "0.16.8", "v4.3.0": "0.17.4", "v4.5.0": "1.0.1"}
CANDIDATES = ("cmsis", "cmsis_6", "cmsis-nn", "cmsis-dsp", "tflite-micro", "executorch")
SHA = re.compile(r"[0-9a-f]{40}")
DIGEST = re.compile(r"[0-9a-f]{64}")


def public_origin(url):
    # Record only credential-free HTTPS repository URLs; do not echo rejected values.
    if not isinstance(url, str) or not url or any(c.isspace() for c in url):
        return None
    try:
        parsed = urlsplit(url)
        if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None
                or parsed.password is not None or parsed.query or parsed.fragment
                or not parsed.path or parsed.port not in (None, 443)
                or "%" in url or "\\" in url):
            return None
    except ValueError:
        return None
    return url


def collect(record, release):
    if release not in RELEASES or record.get("release") != release:
        raise ValueError("Select the exact supported source release")
    if (record.get("status") != "SOURCE_VERIFIED_ONLY"
            or record.get("kind") != "zephyr-source-only" or record.get("schema") != 1
            or record.get("firmware_built") is not False
            or not SHA.fullmatch(str(record.get("zephyr_commit", "")))
            or not DIGEST.fullmatch(str(record.get("west_manifest_sha256", "")))):
        raise ValueError("Invalid source identity")
    modules = record.get("modules")
    if not isinstance(modules, list) or not 0 < len(modules) <= 2048:
        raise ValueError("Invalid source module list")
    by_name = {}
    for module in modules:
        name = module.get("name")
        if (not isinstance(name, str) or not name or name in by_name
                or not SHA.fullmatch(str(module.get("commit", "")))
                or module.get("installed_at_snapshot") is not True):
            raise ValueError("Incomplete or ambiguous module identity")
        by_name[name] = module
    rows = []
    for name in CANDIDATES:
        module = by_name.get(name)
        if module is None:
            rows.append({"name": name, "state": "not-in-verified-manifest"})
            continue
        origin = public_origin(module.get("url"))
        rows.append({"name": name, "state": "candidate-pin-only" if origin else "origin-review-required",
                     "commit": module["commit"], "origin": origin, "review": "pending"})
    return {"schema": 1, "kind": "ai-source-pin-evidence",
            "status": "SOURCE_PINS_ONLY", "release": release,
            "zephyr_commit": record["zephyr_commit"],
            "manifest_sha256": record["west_manifest_sha256"],
            "sdk_candidate": RELEASES[release],
            "sdk_source_recommendation": record.get("recommended_sdk_version"),
            "sdk_verified": False, "candidates": rows,
            "host_dependencies_qualified": False, "licence_approved": False,
            "runtime_qualified": False, "firmware_built": False,
            "hardware_tested": False}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--release", required=True, choices=sorted(RELEASES))
    parser.add_argument("--python", required=True, type=Path)
    parser.add_argument("--git", required=True, type=Path)
    args = parser.parse_args(argv)
    root = args.root.resolve(strict=True)
    python, git = args.python.resolve(strict=True), args.git.resolve(strict=True)
    if not all(path.is_file() and path.is_relative_to(root) for path in (python, git)):
        raise ValueError("Select tools from the same managed installation")
    sys.path.insert(0, str(TOOLS))
    import release_sources
    record = release_sources.verify_candidate(root / "workspace", python, git, tool_root=root)
    return collect(record, args.release)


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True, indent=2))
    except (ValueError, OSError, KeyError, TypeError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
