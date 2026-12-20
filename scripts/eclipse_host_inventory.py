#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Read-only evidence for a disposable, self-contained CI Eclipse installation.

Not an SPDX SBOM, runtime activation test or redistribution approval. No network,
Eclipse launch, archive extraction or user-workspace traversal. Report selected
public component metadata, relative paths, sizes and hashes, not notice contents.
"""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import platform
import re
import stat
import xml.etree.ElementTree as ET
import zipfile

MAX_META = 32 * 1024 * 1024
MAX_FILE = 512 * 1024 * 1024
MAX_TOTAL = 4 * 1024 * 1024 * 1024
MAX_ENTRIES = 100_000
IDENTITY = re.compile(r"[A-Za-z0-9_.-]{1,300}\Z")
PROFILE_NAME = re.compile(r"([0-9]+)\.profile(?:\.gz)?\Z")
NATIVE = re.compile(r"(?:\.dll|\.exe|\.dylib|\.jnilib|\.so(?:\.[0-9]+)*|\.a|\.lib)\Z", re.I)
WORKBENCH = "io.github.niwantha33.zew."
FAMILIES = {
    "Eclipse Platform": "org.eclipse.",
    "CDT": "org.eclipse.cdt",
    "Equinox": "org.eclipse.equinox",
    "SWT": "org.eclipse.swt",
    "p2": "org.eclipse.equinox.p2",
    "Trace Compass": "org.eclipse.tracecompass",
}
HEADERS = ("Bundle-SymbolicName", "Bundle-Version", "Bundle-License",
           "Bundle-Vendor", "Eclipse-SourceBundle", "Bundle-DocURL",
           "Bundle-NativeCode", "Require-Bundle", "Import-Package",
           "Fragment-Host")
SOURCE_REFERENCES = {
    "Eclipse Platform": "https://github.com/eclipse-platform",
    "CDT": "https://github.com/eclipse-cdt/cdt",
    "Equinox": "https://github.com/eclipse-equinox",
    "SWT": "https://github.com/eclipse-platform/eclipse.platform.swt",
    "p2": "https://github.com/eclipse-equinox/p2",
    "Trace Compass": "https://github.com/eclipse-tracecompass/org.eclipse.tracecompass",
}


def checked_path(root, path):
    # Refuse links (including Windows junctions), even when pointing inside root.
    for item in (path, *path.parents):
        if item == root:
            break
        if item.is_symlink() or getattr(item, "is_junction", lambda: False)():
            raise ValueError("Linked installation is not qualified")
    if not path.resolve().is_relative_to(root):
        raise ValueError("Component outside selected installation")
    return path


def safe_xml(data):
    if len(data) > MAX_META:
        raise ValueError("Oversized XML metadata")
    # Only UTF-8/ASCII profile and feature metadata is supported. Disallow
    # DTD/entity declarations, including encoded variants.
    text = data.decode("utf-8-sig")
    if "\x00" in text or re.search(r"<!\s*(?:DOCTYPE|ENTITY)\b", text, re.I):
        raise ValueError("Unsupported XML declaration")
    return ET.fromstring(text)


def bounded_read(stream, limit=MAX_META):
    data = stream.read(limit + 1)
    if len(data) > limit:
        raise ValueError("Metadata exceeds inspection limit")
    return data


def identity(value):
    if not isinstance(value, str) or not IDENTITY.fullmatch(value):
        raise ValueError("Invalid component identity")
    return value


def text_digest(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def record_file(path, budget):
    size = path.stat().st_size
    if not path.is_file() or size > MAX_FILE or size > budget[0]:
        raise ValueError("Host file exceeds inspection budget")
    budget[0] -= size
    digest = hashlib.sha256()
    total = 0
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            total += len(chunk)
            if total > size:
                raise ValueError("Host file changed during inspection")
            digest.update(chunk)
    if total != size:
        raise ValueError("Host file changed during inspection")
    return {"bytes": size, "sha256": digest.hexdigest()}


def notice_path(name):
    leaf = name.rsplit("/", 1)[-1].lower()
    parts = name.lower().split("/")
    return (leaf.startswith(("license", "licence", "notice", "copying",
                             "copyright", "third_party", "third-party", "about"))
            or leaf == "epl-v20.html"
            or any(part in ("about_files", "licenses", "licences", "notices") for part in parts[:-1]))


def category(name):
    if NATIVE.search(name) or name in ("eclipse", "eclipsec"):
        return "native"
    if notice_path(name):
        return "notice"
    if name.lower().endswith(".jar"):
        return "nested-jar"
    return None


def manifest_headers(data):
    # Unfold the manifest's byte-level continuation lines before UTF-8 decode.
    data = data.replace(b"\r\n", b"\n").replace(b"\r", b"\n")
    main = data.split(b"\n\n", 1)[0].replace(b"\n ", b"")
    headers = {}
    for line in main.decode("utf-8").splitlines():
        if ": " not in line:
            raise ValueError("Malformed manifest header")
        key, value = line.split(": ", 1)
        if key in headers:
            raise ValueError("Duplicate manifest header")
        headers[key] = value
    return {key: headers[key] for key in HEADERS if key in headers}


def manifest_identity(headers):
    return (identity(headers["Bundle-SymbolicName"].split(";", 1)[0]),
            identity(headers["Bundle-Version"]))


def feature_metadata(data):
    root = safe_xml(data)
    if root.tag != "feature":
        raise ValueError("Not Eclipse feature metadata")
    return (identity(root.attrib["id"]), identity(root.attrib["version"]),
            [{"url": item.attrib.get("url", ""),
              "text_sha256": text_digest("".join(item.itertext()))}
             for item in root.findall("license")])


def profile_inventory(root):
    # CI creates SDKProfile locally with -destination and -roaming.
    directory = checked_path(root, root / "p2/org.eclipse.equinox.p2.engine/profileRegistry/SDKProfile.profile")
    candidates = []
    for path in directory.iterdir():
        match = PROFILE_NAME.fullmatch(path.name)
        if match:
            candidates.append((int(match.group(1)), path))
    if not candidates:
        raise ValueError("Missing local SDKProfile snapshot")
    timestamp = max(item[0] for item in candidates)
    latest = [path for stamp, path in candidates if stamp == timestamp]
    if len(latest) != 1:
        raise ValueError("Ambiguous latest p2 profile")
    path = checked_path(root, latest[0])
    if not path.is_file() or path.stat().st_size > MAX_META:
        raise ValueError("Invalid p2 profile file")
    with (gzip.open(path, "rb") if path.suffix == ".gz" else path.open("rb")) as stream:
        raw = bounded_read(stream)
    xml = safe_xml(raw)
    if xml.tag != "profile" or xml.get("id") != "SDKProfile" or xml.get("timestamp") != str(timestamp):
        raise ValueError("Profile identity mismatch")
    units = xml.find("units")
    if units is None:
        raise ValueError("Missing installed IU collection")
    rows = []
    seen = set()
    for unit in units:
        if unit.tag != "unit":
            raise ValueError("Unexpected installed IU element")
        key = identity(unit.attrib["id"]), identity(unit.attrib["version"])
        if key in seen or len(rows) >= MAX_ENTRIES:
            raise ValueError("Duplicate or oversized installed IU collection")
        seen.add(key)
        rows.append({"id": key[0], "version": key[1],
                     "artifacts": [{"classifier": identity(a.attrib["classifier"]),
                                    "id": identity(a.attrib["id"]),
                                    "version": identity(a.attrib["version"])}
                                   for a in unit.findall("./artifacts/artifact")],
                     "licences": [{"url": item.get("uri", item.get("url", "")),
                                   "text_sha256": text_digest("".join(item.itertext()))}
                                  for item in unit.findall("./licenses/license")]})
    if not rows or int(units.attrib["size"]) != len(rows):
        raise ValueError("Incomplete installed IU collection")
    return {"snapshot": path.name, "xml_sha256": hashlib.sha256(raw).hexdigest(),
            "units": sorted(rows, key=lambda row: (row["id"], row["version"]))}


def archive_component(root, path, group, budget):
    row = {"path": path.relative_to(root).as_posix(), "kind": group,
           "storage": "jar", **record_file(path, budget)}
    records = []
    with zipfile.ZipFile(path) as archive:
        members = archive.infolist()
        if len(members) > MAX_ENTRIES or len({m.filename for m in members}) != len(members):
            raise ValueError("Duplicate or oversized archive member list")
        def metadata(name):
            item = archive.getinfo(name)
            if item.file_size > MAX_META:
                raise ValueError("Oversized component metadata")
            with archive.open(item) as stream:
                return bounded_read(stream)
        if group == "bundle":
            headers = manifest_headers(metadata("META-INF/MANIFEST.MF"))
            row["id"], row["version"] = manifest_identity(headers)
            row["headers"] = headers
        else:
            row["id"], row["version"], row["licences"] = feature_metadata(metadata("feature.xml"))
        for item in sorted(members, key=lambda member: member.filename):
            kind = category(item.filename)
            if not item.is_dir() and kind:
                if item.file_size > MAX_FILE or item.file_size > budget[0]:
                    raise ValueError("Archive member exceeds inspection budget")
                budget[0] -= item.file_size
                digest = hashlib.sha256()
                size = 0
                with archive.open(item) as stream:
                    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                        size += len(chunk)
                        if size > item.file_size:
                            raise ValueError("Archive member size mismatch")
                        digest.update(chunk)
                if size != item.file_size:
                    raise ValueError("Archive member size mismatch")
                records.append({"path": item.filename, "kind": kind,
                                "bytes": size, "sha256": digest.hexdigest()})
    row["related_files"] = records
    return row


def directory_component(root, path, group, budget):
    row = {"path": path.relative_to(root).as_posix(), "kind": group,
           "storage": "directory"}
    files = []
    for member in sorted(path.rglob("*"), key=lambda item: item.as_posix()):
        checked_path(root, member)
        if member.is_dir():
            continue
        if not stat.S_ISREG(member.stat().st_mode) or len(files) >= MAX_ENTRIES:
            raise ValueError("Unsupported directory component entry")
        name = member.relative_to(path).as_posix()
        files.append({"path": name, "kind": category(name) or "other",
                      **record_file(member, budget)})
    metadata = path / ("META-INF/MANIFEST.MF" if group == "bundle" else "feature.xml")
    checked_path(root, metadata)
    with metadata.open("rb") as stream:
        raw = bounded_read(stream)
    if group == "bundle":
        headers = manifest_headers(raw)
        row["id"], row["version"] = manifest_identity(headers)
        row["headers"] = headers
    else:
        row["id"], row["version"], row["licences"] = feature_metadata(raw)
    row["related_files"] = files
    row["tree_sha256"] = text_digest(json.dumps(files, sort_keys=True, separators=(",", ":")))
    return row


def review_queue(components, profile, matches, root_files):
    """Derive review candidates, never infer legal clearance from metadata."""
    units = {(u["id"], u["version"]): u for u in profile["units"]}
    installed_keys = {
        ("osgi.bundle" if c["kind"] == "bundle" else "org.eclipse.update.feature",
         c["id"], c["version"]) for c in components
    }
    artifact_owners = {}
    for unit in units.values():
        for artifact in unit["artifacts"]:
            key = (artifact["classifier"], artifact["id"], artifact["version"])
            artifact_owners.setdefault(key, []).append(unit)
    rows = []
    for c in components:
        key = ("osgi.bundle" if c["kind"] == "bundle" else "org.eclipse.update.feature",
               c["id"], c["version"])
        owners = artifact_owners.get(key, [])
        notices = [r for r in c["related_files"] if r["kind"] == "notice"]
        nested = [r for r in c["related_files"] if r["kind"] == "nested-jar"]
        native = [r for r in c["related_files"] if r["kind"] == "native"]
        headers = c.get("headers", {})
        declarations = bool(headers.get("Bundle-License") or c.get("licences")
                            or any(u["licences"] for u in owners))
        family_matches = [(family, prefix) for family, prefix in FAMILIES.items()
                          if c["id"] == prefix.rstrip(".") or
                          c["id"].startswith(prefix.rstrip(".") + ".")]
        family = max(family_matches, key=lambda pair: len(pair[1]))[0] if family_matches else None
        gaps = ["exact-source-revision-unverified", "human-licence-review-required"]
        if not owners:
            gaps.append("no-profile-artifact-association")
        if not declarations:
            gaps.append("no-observed-licence-declaration")
        if not notices:
            gaps.append("no-component-local-notice-file")
        if nested:
            gaps.append("nested-jar-terms-unreviewed")
        if native or headers.get("Bundle-NativeCode"):
            gaps.append("native-terms-and-linkage-unreviewed")
        match = next((m for m in matches if m["installed_path"] == c["path"]), None)
        if match and not match["jar_bytes_match"]:
            gaps.append("candidate-directory-or-byte-difference-review")
        rows.append({
            "id": c["id"], "version": c["version"], "path": c["path"],
            "boundary": c["boundary"], "storage": c["storage"],
            "sha256": c.get("sha256", c.get("tree_sha256")),
            "family": family,
            "upstream_reference": SOURCE_REFERENCES.get(family),
            "profile_units": sorted({(u["id"], u["version"]) for u in owners}),
            "licence_declaration_observed": declarations,
            "notice_files": len(notices), "nested_jars": len(nested),
            "native_files": len(native), "review_gaps": gaps,
            "decision": "pending", "redistribution_approved": False,
        })
    unmatched = [{"classifier": key[0], "id": key[1], "version": key[2],
                  "profile_units": sorted({(u["id"], u["version"]) for u in owners}),
                  "review": "unmatched-artifact-classifier-or-storage"}
                 for key, owners in sorted(artifact_owners.items()) if key not in installed_keys]
    no_artifact = [{"id": u["id"], "version": u["version"],
                    "licence_declaration_observed": bool(u["licences"])}
                   for u in units.values() if not u["artifacts"]]
    gap_counts = {}
    for row in rows:
        for gap in row["review_gaps"]:
            gap_counts[gap] = gap_counts.get(gap, 0) + 1
    return {"components": rows, "profile_artifacts_unmatched": unmatched,
            "profile_metadata_only_units": no_artifact,
            "root_files_pending": root_files,
            "summary": {"components_pending": len(rows),
                        "unmatched_artifacts": len(unmatched),
                        "metadata_only_units": len(no_artifact),
                        "gap_counts": gap_counts},
            "limitations": ["Missing local notices can be satisfied by an upstream aggregate notice; investigate rather than infer a violation",
                            "Unmatched artifact keys may be legitimate binary or configuration artifacts",
                            "Source reference is not an exact source grant or corresponding-source record",
                            "No redistribution approval"]}


def collect(eclipse, site, commit):
    root = Path(eclipse).resolve(strict=True)
    site = Path(site).resolve(strict=True)
    if root == site or root.is_relative_to(site) or site.is_relative_to(root):
        raise ValueError("Use distinct host and candidate site roots")
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Expected exact Git commit")
    budget = [MAX_TOTAL]
    profile = profile_inventory(root)
    components = []
    candidates = []
    for folder, group in (("plugins", "bundle"), ("features", "feature")):
        installed = checked_path(root, root / folder)
        for path in sorted(installed.iterdir(), key=lambda item: item.name):
            checked_path(root, path)
            if len(components) >= 10_000:
                raise ValueError("Too many installed components")
            if path.is_dir():
                components.append(directory_component(root, path, group, budget))
            elif path.suffix.lower() == ".jar":
                components.append(archive_component(root, path, group, budget))
            else:
                raise ValueError("Unrecognised installed component entry")
        for path in sorted((site / folder).glob("*.jar")):
            checked_path(site, path)
            candidates.append(archive_component(site, path, group, budget))
    expected = {("feature", WORKBENCH + "feature"), ("bundle", WORKBENCH + "core"),
                ("bundle", WORKBENCH + "ui")}
    if len(candidates) != 3 or {(c["kind"], c["id"]) for c in candidates} != expected:
        raise ValueError("Unexpected Workbench candidate components")
    ius = {(u["id"], u["version"]) for u in profile["units"]}
    matches = []
    for candidate in candidates:
        found = [c for c in components if c["kind"] == candidate["kind"]
                 and c["id"] == candidate["id"] and c["version"] == candidate["version"]]
        if len(found) != 1:
            raise ValueError("Candidate missing or ambiguous in installation")
        installed = found[0]
        if candidate["kind"] == "feature":
            if (candidate["id"] + ".feature.group", candidate["version"]) not in ius:
                raise ValueError("Candidate feature root absent from installed profile")
        elif (candidate["id"], candidate["version"]) not in ius:
            raise ValueError("Candidate bundle absent from installed profile")
        matches.append({"id": candidate["id"], "version": candidate["version"],
                        "candidate_sha256": candidate["sha256"], "installed_path": installed["path"],
                        "installed_sha256": installed.get("sha256"),
                        "installed_storage": installed["storage"],
                        "jar_bytes_match": installed.get("sha256") == candidate["sha256"]})
    artifact_keys = {}
    for unit in profile["units"]:
        for artifact in unit["artifacts"]:
            key = artifact["classifier"], artifact["id"], artifact["version"]
            artifact_keys.setdefault(key, []).append(unit["id"])
    for component in components:
        matched = any(component["id"] == match["id"] and component["version"] == match["version"]
                      for match in matches)
        component["boundary"] = ("workbench-candidate-identity" if matched else
                                 "other-workbench-component" if component["id"].startswith(WORKBENCH)
                                 else "host-only-not-in-candidate")
        classifier = "osgi.bundle" if component["kind"] == "bundle" else "org.eclipse.update.feature"
        component["profile_artifact_iu_ids"] = sorted(set(artifact_keys.get(
            (classifier, component["id"], component["version"]), [])))
    root_files = []
    for path in sorted(root.iterdir(), key=lambda item: item.name):
        kind = category(path.name)
        if kind and path.is_file():
            checked_path(root, path)
            root_files.append({"path": path.name, "kind": kind, **record_file(path, budget)})
    family_counts = {}
    for family, prefix in FAMILIES.items():
        rows = [c for c in components if c["id"] == prefix.rstrip(".")
                or c["id"].startswith(prefix if prefix.endswith(".") else prefix + ".")]
        family_counts[family] = {"observed_components": len(rows),
                                 "status": "present" if rows else "not-observed",
                                 "upstream_project_reference": SOURCE_REFERENCES[family]}
    return {"schema": 1, "commit": commit, "platform": platform.system(),
            "architecture": platform.machine(), "profile": profile,
            "components": components, "root_native_and_notices": root_files,
            "candidate_matches": matches, "families": family_counts,
            "review_queue": review_queue(components, profile, matches, root_files),
            "licence_review": "pending", "redistribution_approved": False,
            "limitations": ["Self-contained SDKProfile only; no linked/shared pool",
                            "Upstream project URLs are family references, not exact source revisions",
                            "Filesystem presence and profile membership are not runtime activation",
                            "Notice hashes and declarations are not a full licence determination",
                            "Nested JARs hashed, not recursively inventoried",
                            "OS libraries, JDK and dynamic native linkage not inventoried",
                            "Optional Trace Compass may be absent"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--eclipse", type=Path, required=True)
    parser.add_argument("--site", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    report = collect(args.eclipse, args.site, args.commit)
    with args.output.open("x", encoding="utf-8", newline="\n") as stream:
        json.dump(report, stream, indent=2, sort_keys=True)
        stream.write("\n")
    print(f"PASS host inventory: {len(report['profile']['units'])} IUs, "
          f"{len(report['components'])} installed components; licence review pending")
    summary = report["review_queue"]["summary"]
    print("P04 review queue: " + json.dumps(summary, sort_keys=True))


if __name__ == "__main__":
    main()
