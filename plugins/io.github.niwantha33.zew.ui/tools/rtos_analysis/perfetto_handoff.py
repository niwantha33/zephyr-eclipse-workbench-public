# SPDX-License-Identifier: Apache-2.0
"""Offline Perfetto handoff receipt plus original-CTF task deadline evidence."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import uuid

from causal_drift import analyze_drift
from semantic_trace import SemanticTraceParser

MAX_FILE = 128 * 1024 * 1024
DAY_US = 86_400_000_000
SHA256 = re.compile(r"[0-9a-f]{64}")


def digest(path, limit=MAX_FILE):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Expected regular local evidence file")
    total = 0
    sha = hashlib.sha256()
    with path.open("rb") as stream:
        while True:
            chunk = stream.read(65536)
            if not chunk:
                break
            total += len(chunk)
            if total > limit:
                raise ValueError("Evidence exceeds size limit")
            sha.update(chunk)
    return sha.hexdigest()


def snapshot(ctf, elf, export, design):
    if ctf.is_symlink() or not ctf.is_dir():
        raise ValueError("Expected local CTF directory")
    if {entry.name for entry in ctf.iterdir()} != {"metadata", "channel0_0"}:
        raise ValueError("Only a single-stream metadata/channel0_0 capture is supported")
    paths = {"ctf_metadata": ctf / "metadata", "ctf_stream": ctf / "channel0_0",
             "elf": elf, "perfetto_export": export, "design": design}
    # The packed CTF decoder also consults a sibling capture receipt for
    # buffer-full evidence. Its presence and bytes are part of the inputs.
    receipt = ctf.parent / "capture.json"
    if receipt.is_symlink() or receipt.exists():
        paths["capture_receipt"] = receipt
    if len({p.resolve(strict=True) for p in paths.values()}) != len(paths):
        raise ValueError("Evidence files must be distinct")
    result = {name: digest(path, 256 * 1024 if name == "capture_receipt" else MAX_FILE)
              for name, path in paths.items()}
    result.setdefault("capture_receipt", None)
    return result


def inspect(ctf, elf, export, design, *, expected_elf_sha256, thread_uuid,
            tag, period_us, deadline_us, parse=None):
    """Associate local artifacts explicitly; calculate timing from CTF only."""
    if not SHA256.fullmatch(expected_elf_sha256):
        raise ValueError("Expected lowercase capture ELF SHA-256")
    node = str(uuid.UUID(thread_uuid))
    if type(tag) is not int or not 0 <= tag <= 0xFFFFFFFF:
        raise ValueError("Expected uint32 marker tag")
    if any(type(v) is not int or not 1 <= v <= DAY_US
           for v in (period_us, deadline_us)):
        raise ValueError("Period and deadline must be positive bounded microseconds")
    before = snapshot(ctf, elf, export, design)
    if before["elf"] != expected_elf_sha256:
        raise ValueError("ELF differs from declared capture identity")
    trace = (parse or SemanticTraceParser().parse)(ctf)
    result = analyze_drift(trace, tag=tag, period_ns=period_us * 1000,
                           deadline_ns=deadline_us * 1000)
    if snapshot(ctf, elf, export, design) != before:
        raise ValueError("Evidence changed during analysis")
    cycles = result["cycles"] if result["status"] == "ok" else []
    # Without an explicit release marker the existing analyzer returns unknown.
    known = [cycle["deadline_missed"] for cycle in cycles
             if type(cycle["deadline_missed"]) is bool]
    return {
        "schema_version": 1,
        "kind": "perfetto-handoff",
        "artifact_sha256": before,
        "capture_receipt": "present-not-attested" if before["capture_receipt"] is not None
                           else "absent-buffer-loss-unknown",
        "elf_identity": "matches-user-declared-hash-not-target-attestation",
        "export_relationship": "user-associated-not-converter-verified",
        "export_format": "not-validated",
        "design_thread_uuid": node,
        "design_mapping": "user-declared-not-parsed-from-design",
        "task_tag": tag,
        "period_us": period_us,
        "deadline_us": deadline_us,
        "timing_source": "original-ctf-not-perfetto",
        "timing_status": result["status"],
        "observed_cycles": len(cycles),
        "evaluated_deadlines": len(known),
        "observed_deadline_misses": sum(known) if known else None,
        "unknown_deadlines": len(cycles) - len(known) if cycles else None,
        "schedulability": "unknown",
        "cycles": cycles,
    }


def summary(report):
    """Preserve provenance and unknowns while excluding detailed cycle rows."""
    return {key: value for key, value in report.items() if key != "cycles"}


def main(argv=None):
    cli = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    for key in ("ctf", "elf", "export", "design"):
        cli.add_argument("--" + key, type=Path, required=True)
    cli.add_argument("--expected-elf-sha256", required=True)
    cli.add_argument("--thread-uuid", required=True)
    for key in ("tag", "period-us", "deadline-us"):
        cli.add_argument("--" + key, type=int, required=True)
    cli.add_argument("--summary-only", action="store_true", help="Omit detailed cycle rows from preview")
    args = cli.parse_args(argv)
    try:
        result = inspect(args.ctf, args.elf, args.export, args.design,
                         expected_elf_sha256=args.expected_elf_sha256,
                         thread_uuid=args.thread_uuid, tag=args.tag,
                         period_us=args.period_us, deadline_us=args.deadline_us)
    except (OSError, ValueError):
        print('{"status":"error","message":"Invalid, mismatched or changed local evidence"}',
              file=sys.stderr)
        return 2
    if args.summary_only:
        result = summary(result)
    print(json.dumps(result, ensure_ascii=True, sort_keys=True, allow_nan=False,
                     indent=2 if args.summary_only else None))
    return 0 if result["timing_status"] == "ok" else 3


if __name__ == "__main__":
    raise SystemExit(main())
