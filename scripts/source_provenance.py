#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Commit-bound source inventory; not an ownership or licence determination.

Read committed Git objects, never working-tree file content, Git author emails,
or user workspace data. The device-data check is deliberately narrow: it is
a tracked-path policy, not a detector for every possible copied code or asset.
"""
import argparse
import collections
from datetime import date
import hashlib
import json
import math
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
LEDGER = "docs/source-provenance-ledger.json"
OBJECT_ID = re.compile(r"(?:[0-9a-f]{40}|[0-9a-f]{64})\Z")
MAX_ENTRIES = 100_000
MAX_TREE_BYTES = 32 * 1024 * 1024
MAX_BLOB_BYTES = 2 * 1024 * 1024
MAX_SCAN_BYTES = 64 * 1024 * 1024
HEADER_BYTES = 8192
SPDX_LINE = re.compile(r'^\s*(?:(?:#|//|/\*|\*|<!--)\s*)?SPDX-License-Identifier:\s*([A-Za-z0-9.+() -]{1,128}?)(?:\s*(?:\*/|-->)\s*)?$')
DEVICE_SUFFIXES = (".svd", ".svd.xml", ".svd.gz", ".pdsc", ".pdsc.xml",
                   ".cpdsc", ".pack", ".pack.zip", ".atpack")


def git(root, *args, stdin=None):
    return subprocess.run(
        ["git", "--no-replace-objects", "-C", str(root), *args],
        check=True, input=stdin, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60,
    ).stdout


def parse_tree(raw):
    if len(raw) > MAX_TREE_BYTES or not raw.endswith(b"\0"):
        raise ValueError("Incomplete or oversized Git tree listing")
    entries = []
    seen = set()
    for record in raw[:-1].split(b"\0"):
        metadata, path = record.split(b"\t", 1)
        mode, kind, blob, size = metadata.decode("ascii").split()
        name = path.decode("utf-8", errors="surrogateescape")
        if (not name or name in seen or not OBJECT_ID.fullmatch(blob)
                or (mode, kind) not in {("100644", "blob"), ("100755", "blob"),
                                        ("120000", "blob"), ("160000", "commit")}
                or (kind == "blob" and not size.isdecimal())
                or (kind == "commit" and size != "-")):
            raise ValueError("Invalid or duplicate Git tree entry")
        seen.add(name)
        entries.append({"path": name, "mode": mode, "type": kind,
                        "object": blob, "bytes": int(size) if size != "-" else None})
        if len(entries) > MAX_ENTRIES:
            raise ValueError("Too many Git tree entries")
    return sorted(entries, key=lambda row: row["path"])


def declarations(blob):
    """Read limited header declarations only; never export arbitrary source text."""
    sample = blob[:HEADER_BYTES]
    if b"\0" in sample:
        return {"header_state": "binary", "declared_spdx": [], "copyright_marker": False}
    try:
        lines = sample.decode("utf-8").splitlines()[:64]
    except UnicodeDecodeError:
        return {"header_state": "non-utf8", "declared_spdx": [], "copyright_marker": False}
    labels = sorted({match.group(1).strip() for line in lines
                     if (match := SPDX_LINE.fullmatch(line))})
    return {"header_state": "declaration-only" if labels else "no-header-declaration",
            "declared_spdx": labels,
            "copyright_marker": any("copyright" in line.casefold() for line in lines)}


def inspect_blobs(root, entries):
    """Read a bounded batch of committed blobs and retain hashes, not contents."""
    sizes = {}
    for row in entries:
        if row["type"] == "blob" and row["bytes"] <= MAX_BLOB_BYTES:
            sizes[row["object"]] = row["bytes"]
    if sum(sizes.values()) > MAX_SCAN_BYTES:
        raise ValueError("Source inspection exceeds batch budget; split review explicitly")
    if not sizes:
        return {}
    ids = sorted(sizes)
    raw = git(root, "cat-file", "--batch", stdin=("\n".join(ids) + "\n").encode("ascii"))
    offset = 0
    observed = {}
    for oid in ids:
        end = raw.find(b"\n", offset)
        expected = f"{oid} blob {sizes[oid]}".encode("ascii")
        if end < 0 or raw[offset:end] != expected:
            raise ValueError("Unexpected Git blob response")
        start = end + 1
        stop = start + sizes[oid]
        if raw[stop:stop+1] != b"\n":
            raise ValueError("Incomplete Git blob response")
        blob = raw[start:stop]
        observed[oid] = dict(declarations(blob), sha256=hashlib.sha256(blob).hexdigest())
        offset = stop + 1
    if offset != len(raw):
        raise ValueError("Unexpected trailing Git blob response")
    return observed


def validate_rights_review(review):
    """Validate metadata shape only, never authenticate a reviewer or legal rights."""
    if not isinstance(review, dict) or set(review) != {"reviewer", "date", "decision", "evidence"}:
        raise ValueError("Invalid rights review fields")
    if review["decision"] not in ("evidence-recorded", "unresolved"):
        raise ValueError("Invalid rights review decision")
    reviewer = review["reviewer"]
    if (not isinstance(reviewer, str) or not reviewer.strip() or len(reviewer) > 128
            or any(ord(c) < 32 or ord(c) == 127 for c in reviewer)):
        raise ValueError("Invalid rights reviewer label")
    day = review["date"]
    if not isinstance(day, str) or not re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", day):
        raise ValueError("Invalid rights review date")
    date.fromisoformat(day)
    refs = review["evidence"]
    if not isinstance(refs, list) or not 1 <= len(refs) <= 16:
        raise ValueError("Invalid rights review references")
    for ref in refs:
        if (not isinstance(ref, str) or not ref.strip() or len(ref) > 512
                or any(ord(c) < 32 or ord(c) == 127 for c in ref)):
            raise ValueError("Invalid rights review reference")


def rights_evidence(entry, record, same):
    """An exact blob match and a record are not independent authorization."""
    if record is None:
        return "missing-record"
    if not same:
        return "stale-record"
    if entry["mode"] not in ("100644", "100755"):
        return "unsupported-object"
    review = record.get("rights_review")
    if review is None:
        return "review-evidence-missing"
    return ("review-evidence-recorded" if review["decision"] == "evidence-recorded"
            else "review-unresolved")


def change_review(base_commit, base_entries, current_entries):
    """Compare exact committed paths, modes and objects; no rename inference."""
    before = {row["path"]: row for row in base_entries}
    after = {row["path"]: row for row in current_entries}
    changes = []
    for path in sorted(before.keys() | after.keys()):
        old, new = before.get(path), after.get(path)
        if old is not None and new is not None:
            if all(old[key] == new[key] for key in ("mode", "type", "object")):
                continue
            kind = "modified"
        else:
            kind = "added" if old is None else "removed"
        changes.append({
            "rule": "R-01", "path": path, "change": kind,
            "base_object": old["object"] if old else None,
            "base_mode": old["mode"] if old else None,
            "head_object": new["object"] if new else None,
            "head_mode": new["mode"] if new else None,
            "rights_evidence": new["rights_evidence"] if new else "removed-not-reviewed",
            "ledger_status": new["status"] if new else None,
            "review_authenticated": False,
        })
    return {
        "base_commit": base_commit,
        "change_count": len(changes),
        "counts": dict(sorted(collections.Counter(row["rights_evidence"]
                                                   for row in changes).items())),
        "changes": changes,
        "meaning": "Recorded metadata only; independent human rights review remains necessary.",
    }


SOURCE_SUFFIXES = (".c", ".h", ".cc", ".hh", ".cpp", ".hpp", ".cxx", ".hxx",
                   ".c++", ".h++", ".inl", ".ipp", ".tpp", ".inc")
DECLARATION_ORIGINS = ("human", "ai-assisted", "ai-generated", "unknown")
MAX_CHANGE_DECLARATIONS = 10000
CHANGE_SHA256 = re.compile(r"[0-9a-f]{64}\Z")


def source_path(path):
    return path.lower().endswith(SOURCE_SUFFIXES)


def valid_declaration_path(path):
    return (isinstance(path, str) and 0 < len(path) <= 4096
            and all(part not in ("", ".", "..") for part in path.split("/"))
            and not any(ord(c) < 32 or ord(c) == 127 or 0xD800 <= ord(c) <= 0xDFFF
                        for c in path)
            and source_path(path))


def parse_change_declarations(ledger):
    """Untrusted self-declarations, not authenticated authorship or sign-off."""
    if not isinstance(ledger, dict):
        raise ValueError("Invalid provenance ledger")
    records = ledger.get("change_declarations", [])
    if not isinstance(records, list) or len(records) > MAX_CHANGE_DECLARATIONS:
        raise ValueError("Invalid or oversized R-04 change declarations")
    by_key = {}
    for record in records:
        if not isinstance(record, dict) or set(record) != {
                "path", "base_commit", "change_sha256", "origin"}:
            raise ValueError("Invalid R-04 declaration fields")
        path, base = record["path"], record["base_commit"]
        digest, origin = record["change_sha256"], record["origin"]
        if (not valid_declaration_path(path)
                or not isinstance(base, str) or not OBJECT_ID.fullmatch(base)
                or not isinstance(digest, str) or not CHANGE_SHA256.fullmatch(digest)
                or origin not in DECLARATION_ORIGINS):
            raise ValueError("Invalid R-04 declaration value")
        key = (path, base)
        if key in by_key:
            raise ValueError("Duplicate R-04 path/base declaration")
        by_key[key] = record
    return by_key


def change_identity(base_commit, row):
    """Hash the exact path/object/mode transition, not mutable HEAD metadata."""
    identity = {
        "schema": 1, "base_commit": base_commit,
        **{key: row[key] for key in ("path", "change", "base_object", "base_mode",
                                     "head_object", "head_mode")},
    }
    encoded = json.dumps(identity, sort_keys=True, ensure_ascii=True,
                         separators=(",", ":")).encode("ascii")
    return hashlib.sha256(encoded).hexdigest()


def declaration_review(change_report, declarations):
    base = change_report["base_commit"]
    declared_paths = {path for path, _ in declarations}
    changes = []
    out_of_scope = 0
    for row in change_report["changes"]:
        path = row["path"]
        if not source_path(path):
            out_of_scope += 1
            continue
        digest = change_identity(base, row)
        declaration = declarations.get((path, base))
        regular = all(row[key] in (None, "100644", "100755")
                      for key in ("base_mode", "head_mode"))
        origin = "unknown"
        if not regular or not valid_declaration_path(path):
            state = "unsupported-change"
        elif declaration is None:
            state = "stale-declaration" if path in declared_paths else "missing-declaration"
        elif declaration["change_sha256"] != digest:
            state = "stale-declaration"
        else:
            origin = declaration["origin"]
            state = "declared-unknown" if origin == "unknown" else "declaration-recorded"
        changes.append({
            "rule": "R-04", "path": path, "change": row["change"],
            "base_commit": base, "base_object": row["base_object"],
            "base_mode": row["base_mode"], "head_object": row["head_object"],
            "head_mode": row["head_mode"], "change_sha256": digest,
            "state": state, "declared_origin": origin, "authorship_verified": False,
        })
    return {
        "schema": 1, "base_commit": base, "state": "comparison-recorded",
        "scope": "C/C++ source and header suffixes only",
        "change_count": len(changes), "out_of_scope_changes": out_of_scope,
        "counts": dict(sorted(collections.Counter(row["state"] for row in changes).items())),
        "changes": changes, "authorship_verified": False,
        "meaning": "Self-declared change origin only; not human sign-off or verified authorship.",
    }


def inventory(commit, entries, ledger, observed=None):
    if (not isinstance(ledger, dict) or type(ledger.get("schema")) is not int
            or ledger["schema"] != 1 or not isinstance(ledger.get("records"), list)
            or len(ledger["records"]) > MAX_ENTRIES):
        raise ValueError("Invalid provenance ledger")
    change_declarations = parse_change_declarations(ledger)
    records = {}
    for record in ledger["records"]:
        if not isinstance(record, dict):
            raise ValueError("Invalid provenance record")
        key, blob = record.get("path"), record.get("blob")
        if (not isinstance(key, str) or not 1 <= len(key) <= 4096
                or any(part in ("", ".", "..") for part in key.split("/"))
                or "\0" in key or key in records
                or not isinstance(blob, str) or not OBJECT_ID.fullmatch(blob)):
            raise ValueError("Duplicate or invalid provenance record")
        for field in ("origin", "source", "declared_license", "status", "scope"):
            if not isinstance(record.get(field), str) or not record[field].strip():
                raise ValueError("Incomplete provenance record")
        if "rights_review" in record:
            validate_rights_review(record["rights_review"])
        records[key] = record
    observed = observed or {}
    result = []
    violations = []
    remaining = set(records)
    for entry in entries:
        path = entry["path"]
        previous = records.get(path)
        remaining.discard(path)
        same = previous is not None and entry["object"] == previous["blob"]
        disposition = (previous["status"] if same else
                       "changed-review-pending" if previous is not None else "unreviewed")
        row = dict(entry, status=disposition,
                   rights_evidence=rights_evidence(entry, previous, same))
        row.update(observed.get(entry['object'], {'header_state': 'not-inspected',
                                                  'declared_spdx': [], 'sha256': None}))
        if same:
            row["record"] = previous
        elif previous is not None:
            row["previous_object"] = previous["blob"]
        # No committed device-data files, including formerly allowed excerpts.
        # Real SVDs/DFPs are obtained externally; tests generate fictional XML.
        if path.lower().endswith(DEVICE_SUFFIXES):
            violations.append(path)
        result.append(row)
    return {
        "schema": 1, "commit": commit,
        "meaning": "Git object inventory and recorded declarations only; no legal approval",
        "entry_count": len(result),
        "counts": dict(sorted(collections.Counter(row["status"] for row in result).items())),
        "entries": result,
        "r01_evidence_counts": dict(sorted(collections.Counter(
            row["rights_evidence"] for row in result).items())),
        "r01_review_authenticated": False,
        "r04_change_review": {"schema": 1, "state": "base-required",
                              "declaration_count": len(change_declarations),
                              "authorship_verified": False},
        "absent_ledger_records": [records[path] for path in sorted(remaining)],
        "device_data_policy_violations": sorted(violations),
        "ownership_verified": False,
        "redistribution_approved": False,
    }


def unique_json_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate provenance ledger JSON key")
        result[key] = value
    return result


def reject_json_constant(value):
    raise ValueError("Invalid nonfinite provenance JSON number")


def validate_json_depth(value):
    """Keep the decoded ledger within the same bounded shape on all Python versions."""
    pending = [(value, 0)]
    while pending:
        item, depth = pending.pop()
        if depth > 64:
            raise ValueError("Provenance ledger JSON nesting exceeds limit")
        if isinstance(item, dict):
            pending.extend((child, depth + 1) for child in item.values())
        elif isinstance(item, list):
            pending.extend((child, depth + 1) for child in item)
        elif isinstance(item, float) and not math.isfinite(item):
            raise ValueError("Invalid nonfinite provenance JSON number")


def scan(root, base_commit=None):
    commit = git(root, "rev-parse", "--verify", "HEAD^{commit}").decode("ascii").strip()
    if not OBJECT_ID.fullmatch(commit):
        raise ValueError("Invalid Git commit identity")
    entries = parse_tree(git(root, "ls-tree", "-r", "-l", "-z", commit))
    ledger_entry = next((row for row in entries if row["path"] == LEDGER), None)
    if (ledger_entry is None or ledger_entry["mode"] not in ("100644", "100755")
            or ledger_entry["type"] != "blob" or ledger_entry["bytes"] > MAX_BLOB_BYTES):
        raise ValueError("Missing, unsupported or oversized source provenance ledger")
    ledger_bytes = git(root, "cat-file", "blob", ledger_entry["object"])
    if len(ledger_bytes) != ledger_entry["bytes"]:
        raise ValueError("Provenance ledger size mismatch")
    try:
        ledger = json.loads(ledger_bytes, object_pairs_hook=unique_json_object,
                            parse_constant=reject_json_constant)
        validate_json_depth(ledger)
    except (RecursionError, UnicodeError) as error:
        raise ValueError("Invalid provenance ledger JSON") from error
    report = inventory(commit, entries, ledger, inspect_blobs(root, entries))
    if base_commit is not None:
        if not isinstance(base_commit, str) or not OBJECT_ID.fullmatch(base_commit):
            raise ValueError("R-01 base must be an exact full commit object ID")
        resolved = git(root, "rev-parse", "--verify", base_commit + "^{commit}").decode("ascii").strip()
        if resolved != base_commit:
            raise ValueError("R-01 base must identify a commit, not a tag or other object")
        git(root, "merge-base", "--is-ancestor", base_commit, commit)
        raw_base = git(root, "ls-tree", "-r", "-l", "-z", base_commit)
        base_entries = parse_tree(raw_base) if raw_base else []
        report["r01_change_review"] = change_review(base_commit, base_entries, report["entries"])
        report["r04_change_review"] = declaration_review(
            report["r01_change_review"], parse_change_declarations(ledger))
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check-device-data", action="store_true",
                        help="Fail on any tracked device-data path")
    parser.add_argument("--base-commit", help="Compare HEAD with an exact ancestor commit; no fetch")
    args = parser.parse_args()
    try:
        report = scan(ROOT, args.base_commit)
    except (ValueError, OSError, subprocess.SubprocessError):
        print("Source provenance evidence unavailable or invalid", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2, ensure_ascii=True, sort_keys=True))
    if args.check_device_data and report["device_data_policy_violations"]:
        print("Device data prohibited in committed tree", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
