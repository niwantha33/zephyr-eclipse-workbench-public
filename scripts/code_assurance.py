#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Local committed-source assurance report using the existing Java rule engine.

Run with independently selected JDK/classes. This prototype does not authenticate
build evidence or reviewers; strict mode cannot authorize merge/flash.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import struct
import subprocess
import sys

import source_provenance as provenance

VERSION = "1.0"
MAX_FILES = 256
MAX_FILE = 256 * 1024 - 1
MAX_TOTAL = 16 * 1024 * 1024
MAX_LINE = 4096
MAX_CONFIG = 65536
MAX_FINDINGS = 512
RULES = {f"REL-{i:02}" for i in range(1, 7)} | {f"HP-{i:02}" for i in range(1, 7)} | {
    f"R-{i:02}" for i in range(1, 6)}
REQUIRED = {f"REL-{i:02}" for i in range(1, 7)} | {f"R-{i:02}" for i in range(1, 6)}
SOURCE_RULES = RULES - {"REL-03", "REL-04", "REL-05", "HP-05", "R-01", "R-04", "R-05"}
DEVIATIONS = {"config-invalid-or-unsupported", "rules-disabled", "required-severity-downgrade",
              "naming-exceptions", "relaxed-readability-limits"}


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, ensure_ascii=True,
                                     separators=(",", ":")).encode("ascii")).hexdigest()


def frame(data):
    return struct.pack(">i", len(data)) + data


def engine_input(config, files):
    return (frame(config) + struct.pack(">i", len(files))
            + b"".join(frame(path.encode("utf-8")) + frame(content) for path, content in files))


def parse_engine_output(output, count, profile):
    """Validate all records before using them; absent/truncated output never passes."""
    if type(count) is not int or not 0 <= count <= MAX_FILES or profile not in ("strict", "advisory"):
        raise ValueError("Invalid expected scan scope")
    if len(output) > 8 * 1024 * 1024:
        raise ValueError("Oversized engine output")
    normalized = output.decode("ascii").replace("\r\n", "\n")
    if not normalized.endswith("\n") or re.search(r"[^\x20-\x7e\t\n]", normalized):
        raise ValueError("Invalid engine record framing")
    lines = normalized[:-1].split("\n")

    def decimal(value):
        if not re.fullmatch(r"0|[1-9][0-9]{0,5}", value):
            raise ValueError("Invalid engine decimal field")
        return int(value)
    if not lines or lines[-1] != "END":
        raise ValueError("Incomplete engine output")
    policy, states, findings, deviations = {}, {}, [], []
    limits = None
    per_file = {}
    for line in lines[:-1]:
        fields = line.split("\t")
        kind = fields[0]
        if kind == "D" and len(fields) == 2 and fields[1] in DEVIATIONS:
            if fields[1] in deviations:
                raise ValueError("Duplicate policy deviation")
            deviations.append(fields[1])
        elif kind == "P" and len(fields) == 4:
            _, rule, severity, enabled = fields
            if (rule not in RULES or rule in policy or severity not in ("REQUIRED", "ADVISORY")
                    or enabled not in ("on", "off")):
                raise ValueError("Invalid rule policy")
            policy[rule] = {"severity": severity, "enabled": enabled == "on"}
        elif kind == "L" and len(fields) == 4 and limits is None:
            limits = [decimal(value) for value in fields[1:]]
            if not all(1 <= n <= max_value for n, max_value in zip(limits, (1000, 100, 16))):
                raise ValueError("Invalid readability policy")
        elif kind in ("F", "S") and len(fields) == (5 if kind == "F" else 3):
            index = decimal(fields[1])
            if not 0 <= index < count or index in states:
                raise ValueError("Unexpected file record")
            if kind == "F":
                rule, severity, number = fields[2], fields[3], decimal(fields[4])
                if (rule not in SOURCE_RULES or severity not in ("REQUIRED", "ADVISORY")
                        or not 1 <= number <= MAX_FILE or per_file.get(index, 0) >= MAX_FINDINGS):
                    raise ValueError("Invalid finding")
                per_file[index] = per_file.get(index, 0) + 1
                findings.append({"index": index, "rule": rule, "severity": severity, "line": number})
            elif fields[2] in ("lexical-observation", "partial-observation", "truncated"):
                if (fields[2] == "truncated") != (per_file.get(index, 0) == MAX_FINDINGS):
                    raise ValueError("Finding limit and source state disagree")
                states[index] = fields[2]
            else:
                raise ValueError("Unknown source state")
        else:
            raise ValueError("Unknown engine record")
    if set(policy) != RULES or limits is None or set(states) != set(range(count)):
        raise ValueError("Incomplete policy or scan")
    if profile == "strict" and (
            any(not value["enabled"] for value in policy.values())
            or any(policy[rule]["severity"] != "REQUIRED" for rule in REQUIRED)
            or any(n > maximum for n, maximum in zip(limits, (40, 10, 3)))):
        raise ValueError("Strict policy mismatch")
    if any(not policy[f["rule"]]["enabled"] or policy[f["rule"]]["severity"] != f["severity"]
           for f in findings):
        raise ValueError("Finding policy mismatch")
    return policy, limits, deviations, states, findings


def java_tool():
    home = os.environ.get("JAVA_HOME")
    path = (Path(home) / "bin" / ("java.exe" if os.name == "nt" else "java")
            if home else shutil.which("java"))
    if not path or not Path(path).is_file():
        raise ValueError("JDK unavailable")
    return str(Path(path).resolve())


def engine_identity(classes):
    package = classes
    for component in ("io", "github", "niwantha33", "zew", "core"):
        package = package / component
        if package.is_symlink() or not package.is_dir():
            raise ValueError("Unsupported classpath package")
    paths = sorted(package.glob("*.class"))
    if not (package / "CodeAssuranceMain.class").is_file() or len(paths) > 4096:
        raise ValueError("Assurance classpath unavailable")
    total = 0
    rows = []
    for path in paths:
        if path.is_symlink() or not path.is_file():
            raise ValueError("Unsupported classpath object")
        remaining = 64 * 1024 * 1024 - total
        if path.stat().st_size > remaining:
            raise ValueError("Classpath exceeds inspection budget")
        with path.open("rb") as stream:
            content = stream.read(remaining + 1)
        if len(content) > remaining:
            raise ValueError("Classpath exceeds inspection budget")
        total += len(content)
        rows.append([path.name, hashlib.sha256(content).hexdigest()])
    return digest(rows)


def run_engine(classes, profile, config, files):
    java = java_tool()
    identity = engine_identity(classes)
    # Do not let inherited launcher options alter either invocation or version evidence.
    excluded = {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH"}
    environment = {key: value for key, value in os.environ.items() if key.upper() not in excluded}
    version = subprocess.run([java, "-version"], check=True, capture_output=True, timeout=15,
                             env=environment)
    result = subprocess.run(
        [java, "-Xmx512m", "-cp", str(classes), "io.github.niwantha33.zew.core.CodeAssuranceMain", profile],
        input=engine_input(config, files), capture_output=True, check=True, timeout=120, env=environment)
    if engine_identity(classes) != identity:
        raise ValueError("Classpath changed during engine execution")
    parsed = parse_engine_output(result.stdout, len(files), profile)
    return parsed, {"java": version.stderr.decode("utf-8", "replace")[:512].strip(),
                    "core_classes_sha256": identity}


def read_blob(root, row, limit):
    if (row["mode"] not in ("100644", "100755") or row["type"] != "blob"
            or row["bytes"] > limit or not provenance.OBJECT_ID.fullmatch(row["object"])):
        raise ValueError("Unsupported or oversized source object")
    content = provenance.git(root, "cat-file", "blob", row["object"])
    if (len(content) != row["bytes"] or len(content) > limit
            or hashlib.sha256(content).hexdigest() != row["sha256"]):
        raise ValueError("Committed blob identity mismatch")
    content.decode("utf-8", "strict")
    if b"\0" in content:
        raise ValueError("Binary input")
    return content


def source_line_count(content):
    """Match Java's UTF-16 line budget and ordinary editor line boundaries."""
    text = content.decode("utf-8", "strict")
    if re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f-\x9f\u2028\u2029]", text):
        raise ValueError("Unsupported source control or line separator")
    lines = re.split(r"\r\n|\r|\n", text)
    if any(len(line.encode("utf-16-le")) // 2 > MAX_LINE for line in lines):
        raise ValueError("Line budget exceeded")
    return len(lines)


def validate_finding_locations(files, findings):
    """Do not attribute a finding beyond the exact input file's line extent."""
    counts = {}
    for finding in findings:
        index, line = finding["index"], finding["line"]
        if type(index) is not int or not 0 <= index < len(files) or type(line) is not int:
            raise ValueError("Invalid finding location")
        if index not in counts:
            counts[index] = source_line_count(files[index][1])
        if not 1 <= line <= counts[index]:
            raise ValueError("Finding outside source line extent")


def collect_sources(root, inventory, base):
    entries = {row["path"]: row for row in inventory["entries"]}
    if base:
        changes = inventory["r04_change_review"]["changes"]
        paths = [row["path"] for row in changes if row["head_object"] is not None]
        removed = [row["path"] for row in changes if row["head_object"] is None]
        scope = "changed-c-cpp"
    else:
        paths = [path for path in entries if provenance.source_path(path)]
        removed = []
        scope = "tracked-c-cpp-without-base"
    files, observations = [], []
    total = 0
    for path in sorted(paths):
        row = entries[path]
        entry = {"path": path, "object": row["object"], "sha256": row["sha256"]}
        try:
            if not provenance.valid_declaration_path(path):
                raise ValueError("Unsupported path")
            if len(files) >= MAX_FILES or row["bytes"] is None or row["bytes"] + total > MAX_TOTAL:
                raise ValueError("Scan budget exceeded")
            content = read_blob(root, row, MAX_FILE)
            source_line_count(content)
        except (ValueError, UnicodeError, subprocess.SubprocessError, OSError):
            entry["state"] = "unassessed"
        else:
            entry["state"] = "pending"
            files.append((path, content))
            total += len(content)
        observations.append(entry)
    return entries, files, observations, removed, scope


def assess(root, classes, profile, base=None, expected_head=None, runner=run_engine):
    report = {"schema": 1, "tool_version": VERSION, "profile": profile,
              "commit": None, "base_commit": base, "policy_sha256": None,
              "verdict": "BLOCKED", "merge_authorized": False, "flash_authorized": False,
              "findings": [], "coverage": {}, "blockers": [],
              "meaning": "Local evidence only; not a trusted merge check or semantic safety proof."}
    blockers = report["blockers"]
    if not base:
        blockers.append("exact-base-required")
    if not expected_head:
        blockers.append("expected-head-not-specified")
    try:
        inventory = provenance.scan(root, base)
        report["commit"] = inventory["commit"]
        if expected_head and expected_head != report["commit"]:
            blockers.append("unexpected-head")
        entries, files, observations, removed, scope = collect_sources(root, inventory, base)
        report.update(scope=scope, sources=observations, removed_paths=removed)
        config = b""
        if ".zew-rules" in entries:
            config = read_blob(root, entries[".zew-rules"], MAX_CONFIG)
        nested = [path for path in entries if path.endswith("/.zew-rules")]
        if nested:
            blockers.append("nested-rule-config-unassessed")
        (policy, limits, deviations, states, findings), tools = runner(classes, profile, config, files)
        validate_finding_locations(files, findings)
        report["tool_versions"] = dict(tools, python=platform.python_version(),
                                       git=provenance.git(root, "--version").decode("ascii").strip())
        report["policy"] = {"rules": policy, "readability_limits": limits,
                            "config_sha256": hashlib.sha256(config).hexdigest(), "profile": profile,
                            "policy_version": VERSION, "pack_versions": {
                                "RELIABILITY": "1.0", "HUMAN-PATTERN": "1.0", "RESPONSIBLE": "1.0"}}
        report["policy_sha256"] = digest(report["policy"])
        report["deviations"] = deviations
        if deviations:
            blockers.append("policy-deviations-require-review")
        by_path = {row["path"]: row for row in observations}
        for index, (path, _) in enumerate(files):
            by_path[path]["state"] = states[index]
        for finding in findings:
            path = files[finding.pop("index")][0]
            report["findings"].append(dict(finding, path=path, source_sha256=by_path[path]["sha256"]))
        if any(f["severity"] == "REQUIRED" for f in report["findings"]):
            blockers.append("required-source-findings")
        if any(row["state"] != "lexical-observation" for row in observations):
            blockers.append("source-input-unassessed-or-truncated")
        report["coverage"] = {rule: ("lexical-observation-only" if policy[rule]["enabled"]
                                     else "disabled") for rule in sorted(SOURCE_RULES)}
        report["coverage"].update({rule: "build-evidence-unassessed"
                                   for rule in ("REL-03", "REL-04", "REL-05", "HP-05")})
        report["coverage"].update({"R-01": "ledger-metadata-only", "R-04": "self-declaration-only",
                                   "R-05": "independent-review-unassessed"})
        rights = inventory.get("r01_change_review", {})
        declarations = inventory["r04_change_review"]
        report["provenance"] = {"rights_counts": rights.get("counts", {}),
                                "rights_changes": rights.get("changes", []),
                                "origin_state": declarations["state"],
                                "origin_counts": declarations.get("counts", {}),
                                "origin_changes": declarations.get("changes", []),
                                "rights_review_authenticated": False,
                                "authorship_verified": False}
        if not base or any(row["rights_evidence"] != "review-evidence-recorded"
                           for row in rights.get("changes", []) if row["head_object"] is not None):
            blockers.append("rights-evidence-incomplete")
        if not base or any(row["state"] != "declaration-recorded"
                           for row in declarations.get("changes", [])):
            blockers.append("origin-declarations-incomplete")
        if inventory["device_data_policy_violations"]:
            blockers.append("device-data-policy-violation")
        if provenance.git(root, "rev-parse", "--verify", "HEAD^{commit}").decode("ascii").strip() != report["commit"]:
            blockers.append("head-changed-during-scan")
        # No current trusted build/configuration coverage or independently authenticated review.
        # Lexical no-findings cannot establish that the rule understood the translation unit.
        blockers.extend(["semantic-coverage-not-established", "trusted-build-evidence-missing",
                         "independent-signoff-not-authenticated"])
        report["verdict"] = "BLOCKED" if profile == "strict" else "REVIEW_REQUIRED"
    except (ValueError, KeyError, TypeError, UnicodeError, OSError, subprocess.SubprocessError):
        # Do not echo untrusted config/source, command output or local paths on failure.
        blockers.append("evidence-collection-failed")
        report["verdict"] = "ERROR"
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=provenance.ROOT)
    parser.add_argument("--classes", type=Path, required=True, help="Selected compiled Java core directory")
    parser.add_argument("--profile", choices=("advisory", "strict"), default="strict")
    parser.add_argument("--base-commit", help="Full locally available ancestor commit")
    parser.add_argument("--expected-head", help="Full expected checkout commit")
    args = parser.parse_args()
    report = assess(args.root.resolve(), args.classes.resolve(), args.profile,
                    args.base_commit, args.expected_head)
    print(json.dumps(report, indent=2, ensure_ascii=True, sort_keys=True))
    if report["verdict"] == "ERROR":
        return 2
    return 1 if args.profile == "strict" else 0


if __name__ == "__main__":
    raise SystemExit(main())
