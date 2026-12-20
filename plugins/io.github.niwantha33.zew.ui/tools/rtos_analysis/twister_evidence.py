# SPDX-License-Identifier: Apache-2.0
"""Read-only Twister JSON result and explicit VSD requirement association."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import stat
import os
import sys
import uuid

MAX_BYTES = 16 * 1024 * 1024
MAX_ROWS = 100_000
MAX_LINKS = 2_000
STATUSES = {"passed", "failed", "error", "skipped", "filtered",
            "not run", "blocked", "started", None}
IDENT = re.compile(r"[A-Za-z0-9_./:+@-]{1,256}")


def unique_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON key")
        result[key] = value
    return result


def reject_constant(value):
    raise ValueError("Invalid JSON constant")


def load(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Expected a regular local JSON file")
    with path.open("rb") as stream:
        if not stat.S_ISREG(os.fstat(stream.fileno()).st_mode):
            raise ValueError("Expected a regular local JSON file")
        data = stream.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        raise ValueError("Input too large")
    obj = json.loads(data.decode("utf-8"), object_pairs_hook=unique_keys,
                     parse_constant=reject_constant)
    if not isinstance(obj, dict):
        raise ValueError("Expected JSON object")
    return obj, hashlib.sha256(data).hexdigest()


def ident(value):
    if not isinstance(value, str) or not IDENT.fullmatch(value):
        raise ValueError("Invalid or unsupported identifier")
    return value


def key(row, case):
    toolchain = row.get("toolchain")
    return (ident(row.get("platform")), ident(row.get("name")),
            ident(case), ident(toolchain) if toolchain is not None else None)


def status(row):
    value = row.get("status")
    if value is not None and not isinstance(value, str):
        raise ValueError("Invalid status type")
    return value if value in STATUSES else "unknown"


def outcome(suite, case, runnable, build_only):
    if suite in ("failed", "error") or case in ("failed", "error"):
        return "reported-failure"
    if build_only and suite in ("passed", "not run"):
        return "no-runtime-pass-evidence"
    if suite == "passed" and case == "passed" and runnable is True:
        return "reported-runnable-pass"
    if runnable is False and suite in ("passed", "not run"):
        return "no-runtime-pass-evidence"
    return "not-established"


def inspect(report, mapping):
    suites = report.get("testsuites")
    links = mapping.get("links")
    if (type(mapping.get("schema_version")) is not int or mapping["schema_version"] != 1
            or not isinstance(links, list) or len(links) > MAX_LINKS
            or not isinstance(suites, list) or len(suites) > MAX_ROWS):
        raise ValueError("Invalid report or mapping")
    options = report.get("environment", {}).get("options", {}) if isinstance(
        report.get("environment"), dict) else {}
    device_requested = (isinstance(options, dict) and options.get("device_testing") is True)
    build_only = isinstance(options, dict) and options.get("build_only") is True
    index = {}
    total = 0
    for suite in suites:
        if not isinstance(suite, dict) or not isinstance(suite.get("testcases"), list):
            raise ValueError("Invalid testsuite")
        runnable = suite.get("runnable")
        if runnable is not None and type(runnable) is not bool:
            raise ValueError("Invalid runnable flag")
        suite_status = status(suite)
        for case in suite["testcases"]:
            total += 1
            if total > MAX_ROWS or not isinstance(case, dict):
                raise ValueError("Invalid or excessive testcases")
            identity = key(suite, case.get("identifier"))
            value = (suite_status, status(case), runnable)
            if identity in index:
                index[identity] = None
            else:
                index[identity] = value
    output = []
    seen = set()
    for link in links:
        if not isinstance(link, dict):
            raise ValueError("Invalid mapping entry")
        requirement = ident(link.get("requirement"))
        raw_uuid = link.get("thread_uuid")
        if not isinstance(raw_uuid, str) or len(raw_uuid) != 36:
            raise ValueError("Expected design node UUID")
        node = str(uuid.UUID(raw_uuid))
        identity = key(link, link.get("testcase"))
        platform, suite_name, testcase, toolchain = identity
        # Naming is only a platform hint; a report is not execution attestation.
        hint = ("qemu" if platform.startswith("qemu_") else
                "native_sim" if platform.split("/")[0] == "native_sim" else "other")
        if device_requested:
            hint = "device-testing-requested"
        link_key = (requirement, node, identity)
        if link_key in seen:
            raise ValueError("Duplicate requirement association")
        seen.add(link_key)
        match = index.get(identity)
        if match is None:
            state = "ambiguous" if identity in index else "missing"
            suite_status = case_status = runnable = None
        else:
            suite_status, case_status, runnable = match
            state = outcome(suite_status, case_status, runnable, build_only)
        output.append({"requirement": requirement, "thread_uuid": node,
                       "platform": platform, "suite": suite_name, "testcase": testcase,
                       "toolchain": toolchain, "platform_hint": hint,
                       "suite_status": suite_status, "case_status": case_status,
                       "runnable": runnable, "state": state})
    return {"schema_version": 1, "kind": "twister-requirement-observations",
            "build_only_requested": build_only,
            "source_authenticity": "unverified", "execution_attestation": "none",
            "requirement_coverage": "user-declared-links-not-verified",
            "physical_hardware_qualification": "unknown",
            "links": output,
            "counts": {state: sum(row["state"] == state for row in output)
                       for state in ("reported-runnable-pass", "reported-failure",
                                     "no-runtime-pass-evidence", "not-established",
                                     "missing", "ambiguous")}}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--report", required=True, type=Path)
    parser.add_argument("--mapping", required=True, type=Path)
    parser.add_argument("--pretty", action="store_true", help="Readable local JSON preview")
    args = parser.parse_args(argv)
    try:
        report, report_hash = load(args.report)
        mapping, mapping_hash = load(args.mapping)
        result = inspect(report, mapping)
        result["artifact_sha256"] = {"twister_report": report_hash, "mapping": mapping_hash}
    except (OSError, ValueError, RecursionError):
        print('{"status":"error","message":"Invalid local Twister evidence or mapping"}',
              file=sys.stderr)
        return 2
    print(json.dumps(result, sort_keys=True, ensure_ascii=True, allow_nan=False,
                     indent=2 if args.pretty else None))
    # Exit 0 is successful import, not successful test execution.
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
