#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Local scoped SPDX candidate exports and upstream firmware evidence bundles."""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import stat
import sys
import uuid

import ai_source_pins as pins
import ai_asset_provenance as assets

life = assets.life
REPO = Path(__file__).resolve().parents[1]
MAX_REPORT = 64 * 1024**2
MAX_NOTICE = 2 * 1024**2
MAX_NOTICE_TOTAL = 64 * 1024**2
MAX_ARTIFACT = 512 * 1024**2


def read_json(path):
    info = life.plain(path)
    if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= MAX_REPORT:
        raise ValueError("Invalid bounded evidence report")
    def unique(items):
        result = {}
        for key, value in items:
            if key in result:
                raise ValueError("Duplicate JSON evidence field")
            result[key] = value
        return result
    with path.open("rb") as stream:
        raw = stream.read(MAX_REPORT + 1)
    if len(raw) != info.st_size or len(raw) > MAX_REPORT:
        raise ValueError("Evidence report changed or exceeds bound")
    return json.loads(raw, object_pairs_hook=unique)


def require_report(report, kind, status):
    if (report.get("schema") != 1 or report.get("kind") != kind
            or report.get("status") != status or report.get("release") not in pins.RELEASES
            or report.get("licence_approved") is not False):
        raise ValueError("Expected unapproved scoped AI evidence")


def package(key, name, version=None, checksum=None, comment=""):
    if not isinstance(key, str) or not key or len(key) > 1024:
        raise ValueError("Invalid component identity")
    entry = {"SPDXID": "SPDXRef-Package-" + hashlib.sha256(key.encode()).hexdigest(),
             "name": name, "downloadLocation": "NOASSERTION", "filesAnalyzed": False,
             "licenseConcluded": "NOASSERTION", "licenseDeclared": "NOASSERTION",
             "copyrightText": "NOASSERTION", "comment": comment}
    if version:
        entry["versionInfo"] = version
    if checksum is not None:
        if not isinstance(checksum, str) or not pins.DIGEST.fullmatch(checksum):
            raise ValueError("Invalid component SHA-256")
        entry["checksums"] = [{"algorithm": "SHA256", "checksumValue": checksum}]
    return entry


def notice(component, path, sha):
    if not isinstance(path, str) or not path or len(path) > 4096:
        raise ValueError("Invalid notice path")
    if not isinstance(sha, str) or not pins.DIGEST.fullmatch(sha):
        raise ValueError("Invalid notice SHA-256")
    return {"component": component, "original_path": path, "sha256": sha}


def document(scope, packages, relations, evidence_sha, created=None):
    ids = [p["SPDXID"] for p in packages]
    if not ids or len(ids) != len(set(ids)) or len(ids) > 20000:
        raise ValueError("Invalid or duplicate component inventory")
    known = set(ids)
    relationships = [{"spdxElementId": "SPDXRef-DOCUMENT", "relationshipType": "DESCRIBES",
                      "relatedSpdxElement": i} for i in ids]
    for a, b, kind in sorted(set(relations)):
        if a not in known or b not in known:
            raise ValueError("Relationship endpoint missing")
        relationships.append({"spdxElementId": a, "relationshipType": kind, "relatedSpdxElement": b})
    return {"spdxVersion": "SPDX-2.3", "dataLicense": "CC0-1.0", "SPDXID": "SPDXRef-DOCUMENT",
            "name": "Zephyr Embedded AI Studio " + scope + " candidate inventory",
            "documentNamespace": "https://github.com/niwantha33/zephyr-eclipse-workbench-community/spdx/" + str(uuid.uuid4()),
            "creationInfo": {"created": created or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
                             "creators": ["Tool: Zephyr-Embedded-AI-Studio"]},
            "comment": "Partial candidate inventory; not a validated complete SBOM or licence approval. "
                       + "Canonical input SHA-256: " + evidence_sha,
            "packages": packages, "relationships": relationships}


def source_export(report):
    require_report(report, "ai-source-licence-evidence", "PARTIAL_SOURCE_GRAPH")
    packages, notices = [], []
    ids = set()
    for node in report["nodes"]:
        key, commit = node["id"], node["commit"]
        if key in ids or not pins.SHA.fullmatch(commit):
            raise ValueError("Invalid source component identity")
        ids.add(key)
        packages.append(package(key, key, commit, comment="Observed source identity; "
                                + node["scope"] + "; not proof of compilation or distribution."))
        if node["evidence"] is not None:
            for item in node["evidence"]["notices"]:
                if item.get("state") == "review-required":
                    notices.append(notice(key, item["path"], item["sha256"]))
    # West membership and ambiguous declared module edges are deliberately
    # not represented as actual dependencies in SPDX.
    return packages, [], notices


def host_export(report):
    require_report(report, "ai-host-wheel-evidence", "REVIEW_REQUIRED")
    packages, notices, ids = [], [], {}
    for row in report["rows"]:
        item = row["artifact"]
        name = item["name"]
        if name in ids:
            raise ValueError("Duplicate host distribution")
        entry = package("wheel:" + name, name, item["version"], item["sha256"],
                        "Candidate wheel: " + item["file"] + "; not proof of installation. "
                        "Declared licence and native payload require independent review.")
        packages.append(entry)
        ids[name] = entry["SPDXID"]
        notices.extend(notice(name, n["path"], n["sha256"]) for n in row["notices"])
    relations = []
    for edge in report["dependency_graph"]["edges"]:
        if edge["from"] == "@root":
            if edge["to"] not in ids:
                raise ValueError("Unknown host root dependency")
            continue
        relations.append((ids[edge["from"]], ids[edge["to"]], "DEPENDS_ON"))
    return packages, relations, notices


def release_export(report, root):
    # Explicit exact release containers, not recursive package contents.
    if (report.get("schema") != 1 or report.get("kind") != "ai-workbench-release-artifacts"
            or not pins.SHA.fullmatch(report["source_commit"])
            or not isinstance(report["artifacts"], list) or not 1 <= len(report["artifacts"]) <= 64):
        raise ValueError("Invalid exact release artifact request")
    packages, notices, seen = [], [], set()
    total = 0
    for item in report["artifacts"]:
        path = item["path"]
        if path.casefold() in seen or type(item["size"]) is not int or not 0 < item["size"] <= MAX_ARTIFACT:
            raise ValueError("Invalid or duplicate release artifact")
        seen.add(path.casefold())
        total += item["size"]
        if total > 2 * 1024**3:
            raise ValueError("Release artifact inventory exceeds bound")
        actual = assets.identity(root, path, item["size"])
        if actual != {"size": item["size"], "sha256": item["sha256"]}:
            raise ValueError("Release artifact identity differs")
        packages.append(package("release:" + path, path, checksum=actual["sha256"],
                                comment="Exact outer artifact only; nested contents not inventoried."))
        for n in item.get("notices", []):
            notices.append(notice(path, n["path"], n["sha256"]))
    return packages, [], notices


def fixed_config(build):
    path = build / "zephyr/.config"
    if not stat.S_ISDIR(life.plain(build / "zephyr").st_mode):
        raise ValueError("Invalid firmware directory")
    before = life.plain(path)
    if not stat.S_ISREG(before.st_mode) or before.st_nlink != 1 or before.st_size > MAX_REPORT:
        raise ValueError("Unsafe firmware configuration")
    with path.open("rb") as stream:
        raw = stream.read(MAX_REPORT + 1)
    after = life.plain(path)
    if (len(raw) != before.st_size or len(raw) > MAX_REPORT
            or (before.st_dev, before.st_ino, before.st_size, before.st_mtime_ns)
            != (after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns)):
        raise ValueError("Firmware configuration changed")
    return {"size": len(raw), "sha256": hashlib.sha256(raw).hexdigest()}


def firmware_export(build, report):
    require_report(report, "ai-asset-provenance-evidence", "REVIEW_REQUIRED")
    sys.path.insert(0, str(REPO))
    from zew_evidence.spdx import inspect_build
    from zew_evidence.link_audit import audit
    build = life.existing_directory(build)
    paths = ("zephyr/zephyr.elf", "zephyr/zephyr.map", "zephyr/.config", "compile_commands.json")
    observed = {}
    for path in paths:
        candidate = assets.safe_path(build, path) if path != "zephyr/.config" else build / path
        if not os.path.lexists(candidate):
            if path == paths[0]:
                raise ValueError("Exact firmware ELF required")
            continue
        # Existing .config is a known fixed filename; inspect separately
        # because generic asset path syntax excludes leading-dot names.
        if path == "zephyr/.config":
            observed[path] = fixed_config(build)
        else:
            observed[path] = assets.identity(build, path, MAX_ARTIFACT)
    elf = observed[paths[0]]
    matches = [a for a in report["assets"] if a["kind"] == "firmware"
               and a["sha256"] == elf["sha256"] and a["size"] == elf["size"]]
    if len(matches) != 1:
        raise ValueError("ELF must match exactly one declared firmware asset")
    upstream = inspect_build(build)
    link = audit(build)
    for image in link.get("images", []):
        for key, path in (("map", paths[1]), ("elf", paths[0])):
            provenance = image.get("provenance", {}).get(key)
            if provenance and (path not in observed or provenance["sha256"] != observed[path]["sha256"]):
                raise ValueError("Link audit differs from observed firmware identity")
    raw_docs = {}
    for image in upstream["images"]:
        for doc in image["documents"]:
            if doc["state"] != "observed":
                continue
            extension = ".jsonld" if doc["format"] == "spdx3" else ".spdx"
            name = doc["document"] + extension
            path = build / "spdx" / name
            life.plain(build / "spdx")
            info = life.plain(path)
            if not stat.S_ISREG(info.st_mode) or info.st_size > 16 * 1024**2:
                raise ValueError("Unsafe upstream document")
            with path.open("rb") as stream:
                raw = stream.read(16 * 1024**2 + 1)
            if (len(raw) != info.st_size or len(raw) > 16 * 1024**2
                    or hashlib.sha256(raw).hexdigest() != doc["provenance"]["sha256"]):
                raise ValueError("Upstream SPDX changed during observation")
            raw_docs[name] = raw
    for path, item in observed.items():
        candidate = build / path
        if path == "zephyr/.config":
            actual = fixed_config(build)
        else:
            actual = assets.identity(build, path, MAX_ARTIFACT)
        if actual != item:
            raise ValueError("Firmware build artifact changed during observation")
    by_id = {a["id"]: a for a in report["assets"]}
    notices = []
    for a in report["assets"]:
        for ident in a["licence_evidence"]:
            n = by_id[ident]
            if n["kind"] != "licence":
                raise ValueError("Wrong asset notice kind")
            notices.append(notice(a["id"], n["path"], n["sha256"]))
    return {"artifacts": observed, "upstream": upstream, "link_audit": link,
            "declared_firmware_asset": matches[0]["id"], "linked_inputs_complete": False,
            "upstream_bound_to_elf": False}, raw_docs, notices


def notice_bundle(notices, root):
    result, payload = [], {}
    total = 0
    for row in notices:
        sha = row["sha256"]
        state = "not-supplied"
        if root is not None and os.path.lexists(root / sha):
            if sha not in payload:
                path = root / sha
                info = life.plain(path)
                if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_size > MAX_NOTICE:
                    raise ValueError("Unsafe notice snapshot")
                with path.open("rb") as stream:
                    raw = stream.read(MAX_NOTICE + 1)
                if len(raw) != info.st_size or len(raw) > MAX_NOTICE or hashlib.sha256(raw).hexdigest() != sha:
                    raise ValueError("Notice snapshot hash mismatch")
                total += len(raw)
                if total > MAX_NOTICE_TOTAL:
                    raise ValueError("Notice bundle exceeds size bound")
                payload[sha] = raw
            state = "exact-bytes-observed"
        result.append(dict(row, state=state))
    return result, payload


def export(scope, report, output, artifact_root=None, notice_root=None):
    if not output.is_absolute() or ".." in output.parts or output.exists() or output.is_symlink():
        raise ValueError("Choose a fresh absolute export directory")
    output = life.existing_directory(output.parent) / output.name
    roots = [REPO.resolve()]
    if artifact_root is not None:
        artifact_root = life.existing_directory(artifact_root)
        roots.append(artifact_root)
    if notice_root is not None:
        notice_root = life.existing_directory(notice_root)
        roots.append(notice_root)
    if any(life.overlap(output, r) for r in roots):
        raise ValueError("Export directory must be separate from evidence inputs and checkout")
    evidence_sha = life.fingerprint(report)
    raw_docs = {}
    observation = None
    if scope == "source":
        packages, relations, notices = source_export(report)
    elif scope == "host":
        packages, relations, notices = host_export(report)
    elif scope == "release" and artifact_root is not None:
        packages, relations, notices = release_export(report, artifact_root)
    elif scope == "firmware" and artifact_root is not None:
        observation, raw_docs, notices = firmware_export(artifact_root, report)
    else:
        raise ValueError("Select a supported scope and required artifact root")
    if len(notices) > 20000:
        raise ValueError("Notice index exceeds bound")
    index, payload = notice_bundle(notices, notice_root)
    output.mkdir()
    if observation is None:
        life.write_once(output / "candidate.spdx.json", document(scope, packages, relations, evidence_sha))
    else:
        life.write_once(output / "firmware-observation.json", observation)
        upstream = output / "upstream-spdx"
        upstream.mkdir()
        for name, raw in raw_docs.items():
            with (upstream / name).open("xb") as stream:
                stream.write(raw)
    folder = output / "notice-by-sha256"
    folder.mkdir()
    for sha, raw in payload.items():
        with (folder / sha).open("xb") as stream:
            stream.write(raw)
    life.write_once(output / "notice-index.json", {"schema": 1, "scope": scope, "notices": index,
                    "applicability_review_complete": False})
    # Receipt is last; a failed export is retained without a success receipt.
    receipt = {"schema": 1, "status": "PARTIAL_EVIDENCE_EXPORTED", "scope": scope,
               "input_evidence_sha256": evidence_sha, "notice_candidates": len(index),
               "missing_notice_snapshots": sum(n["state"] != "exact-bytes-observed" for n in index),
               "upstream_documents": len(raw_docs), "schema_validated": False,
               "complete_sbom": False, "licence_approved": False, "distribution_approved": False,
               "hardware_tested": False}
    life.write_once(output / "receipt.json", receipt)
    return receipt


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--scope", choices=("source", "host", "release", "firmware"), required=True)
    parser.add_argument("--evidence", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--artifact-root", type=Path)
    parser.add_argument("--notice-root", type=Path)
    args = parser.parse_args(argv)
    return export(args.scope, read_json(args.evidence), args.output, args.artifact_root, args.notice_root)


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True, indent=2))
    except (ValueError, OSError, KeyError, TypeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
