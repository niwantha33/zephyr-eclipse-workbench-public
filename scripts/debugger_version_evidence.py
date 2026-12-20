# SPDX-License-Identifier: Apache-2.0
"""Probe installed debugger versions; never install optional tools.

Records the exact version string each installed debugger reports about
itself. A version is only ever what the binary printed: unparseable
output records "unknown", never a guess from an SDK or GCC label.
Discovery covers the managed layout on Windows (.exe) and POSIX hosts.
"""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

MAX_INSTANCES = 32
MAX_LINE_CHARS = 512
UNKNOWN = "unknown"

# Each pattern anchors on the tool's own banner so a stray number in
# licence or copyright lines can never be mistaken for the version.
VERSION_PATTERNS = {
    "gdb": re.compile(r"^GNU gdb \([^)]*\)\s+(\S+)"),
    "openocd": re.compile(r"^Open On-Chip Debugger\s+(\S+)"),
    "pyocd": re.compile(r"^(\d+\.\d+(?:\.\d+)?(?:[+.-]\S*)?)$"),
    "jlink": re.compile(r"SEGGER J-Link Commander\s+V(\S+)"),
}


def parse_version(tool, lines):
    """Exact version from recorded --version lines, or "unknown"."""
    pattern = VERSION_PATTERNS.get(tool)
    if pattern is None:
        return UNKNOWN
    for line in lines or []:
        match = pattern.search(line.strip())
        if match:
            return match.group(1)
    return UNKNOWN


def sha(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def probe(tool, path, args):
    try:
        result = subprocess.run([str(path), *args], capture_output=True,
                                text=True, errors="replace", timeout=15)
        lines = [line[:MAX_LINE_CHARS] for line in
                 (result.stdout or result.stderr).strip().splitlines()[:5]]
        observed = result.returncode == 0
        return {"status": "version-observed" if observed
                else "version-command-failed",
                "returncode": result.returncode, "lines": lines,
                "parsed_version": parse_version(tool, lines)
                if observed else UNKNOWN}
    except Exception as error:
        return {"status": "probe-failed", "reason": type(error).__name__,
                "parsed_version": UNKNOWN}


def _candidates(root, patterns):
    found = []
    for pattern in patterns:
        found.extend(p for p in sorted(root.glob(pattern)) if p.is_file())
    return found[:MAX_INSTANCES]


def _instance(root, tool, path, args):
    return {"path": path.relative_to(root).as_posix(),
            "bytes": path.stat().st_size, "sha256": sha(path),
            "version": probe(tool, path, args)}


def collect(root):
    # Root label is the directory name only: evidence must not leak the
    # maintainer's home path.
    report = {"schema": 1, "root": root.name, "tools": {}}

    gdb = [_instance(root, "gdb", path, ["--version"])
           for path in _candidates(root, ["sdk/gnu/*/bin/*gdb.exe",
                                          "sdk/gnu/*/bin/*gdb"])]
    report["tools"]["gdb"] = {"status": "observed" if gdb else "not-observed",
                              "instances": gdb}

    openocd = _candidates(root, ["hosttools/openocd/bin/openocd.exe",
                                 "hosttools/openocd/bin/openocd"])
    report["tools"]["openocd"] = (
        {"status": "observed", **_instance(root, "openocd", openocd[0],
                                           ["--version"])}
        if openocd else {"status": "not-observed"})

    optional_python = _candidates(root, ["python/python.exe", "python/python3",
                                         "python/python",
                                         "board-python/*/python.exe",
                                         "board-python/*/python3",
                                         "board-python/*/python"])
    pyocd = []
    for python in optional_python:
        result = probe("pyocd", python, ["-m", "pyocd", "--version"])
        if result["status"] == "version-observed":
            pyocd.append({"python": python.relative_to(root).as_posix(),
                          "version": result})
    report["tools"]["pyocd"] = {
        "status": "installed" if pyocd else "not-observed-in-managed-environments",
        "instances": pyocd}

    jlink = [_instance(root, "jlink", path, ["-version"])
             for path in _candidates(root, ["**/JLink.exe", "**/JLinkExe",
                                            "**/JLink"])]
    report["tools"]["jlink"] = {
        "status": "observed" if jlink else "not-observed-in-managed-root",
        "instances": jlink}

    manifest = root / "workspace/zephyr/west.yml"
    segger = {"status": "manifest-not-observed"}
    if manifest.is_file() and "name: segger" in manifest.read_text(
            encoding="utf-8", errors="replace"):
        source = root / "workspace/modules/debug/segger"
        segger = {"status": "checkout-observed" if source.is_dir()
                  else "manifest-pinned-checkout-not-observed",
                  "path": "workspace/modules/debug/segger",
                  "manifest_revision": "50892fdbcf2f570e67baa72b8894a66b16946f72"}
    report["tools"]["segger_rtt"] = segger
    return report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    report = collect(args.root.resolve())
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
