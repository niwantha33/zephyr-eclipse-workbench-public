# SPDX-License-Identifier: Apache-2.0
"""Read-only, exact-commit historical p2 inventory. Findings are review items."""
import argparse
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import zipfile

LIMIT = 32 * 1024 * 1024
TOTAL = 2 * 1024**3
EXPANDED = 128 * 1024 * 1024
SNAPSHOT = "03aceb021c162f7a7fc9ebe9b39dc80d3ca34b95"
PREVIEW = "0.1.21.20261028221324"
ASSET = "Zephyr_Eclipse_Workbench_0.1.21.20261028221324_p2.zip"
ASSET_SHA = "c3f136023ace85432e54a95691ffadad92abcafaab7fe26e9d827a40788a1e65"
SHA = re.compile(r"[a-f0-9]{40}\Z")
VERSION = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+\Z")
EXCLUDED = (".svd", ".svd.xml", ".svd.gz", ".pack", ".pdsc", ".atpack",
            ".exe", ".dll", ".pyd", ".dylib", ".elf", ".hex", ".bin",
            ".a", ".lib", ".jar", ".zip", ".7z", ".whl")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def git(root, *args):
    return subprocess.run(["git", "--no-replace-objects", "-C", str(root), *args],
                          check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          timeout=60).stdout


def safe_name(name):
    p = PurePosixPath(name)
    return bool(p.parts) and not p.is_absolute() and "\\" not in name and ".." not in p.parts


def tree(root, ref):
    if not SHA.fullmatch(ref):
        raise ValueError("Require exact historical commit")
    raw = git(root, "ls-tree", "-r", "-l", "-z", ref)
    if len(raw) > 4 * 1024 * 1024 or not raw.endswith(b"\0"):
        raise ValueError("Invalid tree listing")
    rows = {}
    for line in raw[:-1].split(b"\0"):
        meta, name = line.split(b"\t", 1)
        mode, kind, oid, size = meta.decode("ascii").split()
        name = name.decode("utf-8")
        if (mode != "100644" or kind != "blob" or not SHA.fullmatch(oid)
                or not size.isdecimal() or not safe_name(name) or name in rows):
            raise ValueError("Unexpected historical tree entry")
        size = int(size)
        if size > LIMIT:
            raise ValueError("Historical file exceeds bound")
        rows[name] = (oid, size)
    if len(rows) > 10000 or sum(size for _, size in rows.values()) > TOTAL:
        raise ValueError("Historical tree exceeds audit bounds")
    return rows


def read_blob(root, entry):
    oid, size = entry
    data = git(root, "cat-file", "blob", oid)
    if len(data) != size:
        raise ValueError("Blob size differs from tree")
    return data


def zip_entries(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        entries = z.infolist()
        if len(entries) > 20000 or sum(e.file_size for e in entries) > EXPANDED:
            raise ValueError("Archive exceeds inspection bounds")
        names = [e.filename for e in entries]
        if len(set(names)) != len(names) or not all(safe_name(n) for n in names):
            raise ValueError("Unsafe or duplicate historical archive names")
        if z.testzip() is not None:
            raise ValueError("Corrupt historical archive")
        return {e.filename: e.file_size for e in entries if not e.is_dir()}


def git_blob_identity(data):
    # Git SHA-1 object identity is a provenance lookup, not a security check.
    h = hashlib.new("sha1", usedforsecurity=False)
    h.update(f"blob {len(data)}\0".encode("ascii"))
    h.update(data)
    return h.hexdigest()


def review_index(history, ledger):
    """Index exact historical/current objects and packaged source-path hints."""
    by_blob, by_member = {}, {}
    def add(path, blob, disposition):
        if not SHA.fullmatch(blob):
            raise ValueError("Invalid source review blob")
        item = {"source_path": path, "disposition": disposition}
        if item not in by_blob.setdefault(blob, []):
            by_blob[blob].append(item)
        # Plugin resources are normally at their bundle-relative paths.
        parts = path.split("/", 2)
        if len(parts) == 3 and parts[0] == "plugins":
            if path not in by_member.setdefault(parts[2], []):
                by_member[parts[2]].append(path)
    for row in history["historical_objects"]:
        add(row["path"], row["blob"], "historical-removed-or-replaced")
        if row.get("current_blob"):
            add(row["path"], row["current_blob"], "replacement-review-reference")
    for row in ledger["records"]:
        add(row["path"], row["blob"], row["status"])
    return by_blob, by_member


def jar_report(data, licence, review=None):
    entries = zip_entries(data)
    lower = {name.lower(): name for name in entries}
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        licence_match = "LICENSE" in entries and z.read("LICENSE").strip() == licence.strip()
        signatures, known_matches, review_paths, notices = [], [], [], []
        by_blob, by_member = review or ({}, {})
        for name in entries:
            with z.open(name) as stream:
                raw = stream.read(entries[name] + 1)
            if len(raw) != entries[name]:
                raise ValueError("Archive member size changed during inspection")
            header = raw[:8]
            if PurePosixPath(name).name.lower().startswith(("license", "licence", "notice", "third_party_notices", "copying", "copyright")):
                notices.append({"path": name, "sha256": digest(raw), "bytes": len(raw)})
            if by_blob:
                oid = git_blob_identity(raw)
                if oid in by_blob:
                    known_matches.append({"member": name, "git_blob": oid,
                                          "sha256": digest(raw), "source_records": by_blob[oid]})
            if name in by_member:
                review_paths.append({"member": name, "sha256": digest(raw),
                                     "source_paths": by_member[name]})
            if header.startswith((b"MZ", b"\x7fELF", b"PK\x03\x04", b"\x37\x7a\xbc\xaf\x27\x1c", b"!<arch>\n")):
                signatures.append(name)
    return {"members": len(entries), "apache_licence_matches": licence_match,
            "dedicated_notice_present": "third_party_notices.md" in lower,
            "separate_notice_present": "notice" in lower,
            "notice_files": notices,
            "known_source_blob_matches": known_matches,
            "review_path_members": review_paths,
            "cache_members": sorted(n for n in entries if n.lower().endswith(".pyc") or "__pycache__" in n.split("/")),
            "excluded_named_members": sorted(n for n in entries if n.lower().endswith(EXCLUDED)
                                              or re.search(r"\.so(?:\.[0-9]+)*$", n.lower())),
            "selected_binary_signatures": sorted(signatures)}


def properties(text):
    values = {}
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        key, sep, value = line.partition("=")
        if not sep or key in values:
            raise ValueError("Invalid channel property")
        values[key] = value
    return values


def check_channel(text, versions):
    p = properties(text)
    version = p["version"]
    if not VERSION.fullmatch(version) or p["directory"] != "releases/" + version or version not in versions:
        raise ValueError("Channel target not in historical tree")
    files = versions[version]
    if p["files"] != str(len(files)):
        raise ValueError("Channel file count mismatch")
    names = set()
    for i in range(len(files)):
        prefix = f"file.{i}."
        name = p[prefix + "path"]
        if name in names or name not in files:
            raise ValueError("Channel file missing or duplicate")
        names.add(name)
        if str(files[name]["bytes"]) != p[prefix + "size"] or files[name]["sha256"] != p[prefix + "sha256"]:
            raise ValueError("Channel digest or size mismatch")
    return {"version": version, "revision": p["revision"], "matched_files": len(names)}


def inspect(root, ref, licence, downloaded=None, review=None):
    rows = tree(root, ref)
    versions = {}
    for path, entry in sorted(rows.items()):
        if not path.startswith("releases/"):
            continue
        _, version, name = path.split("/", 2)
        if not VERSION.fullmatch(version):
            raise ValueError("Unexpected release version path")
        data = read_blob(root, entry)
        report = {"bytes": len(data), "sha256": digest(data), "git_blob": entry[0]}
        if name.startswith(("features/", "plugins/")) and name.endswith(".jar"):
            report["jar"] = jar_report(data, licence, review)
        versions.setdefault(version, {})[name] = report
    for version, files in versions.items():
        expected = {"artifacts.jar", "artifacts.xml.xz", "content.jar", "content.xml.xz",
                    "p2.index", f"features/io.github.niwantha33.zew.feature_{version}.jar",
                    f"plugins/io.github.niwantha33.zew.core_{version}.jar",
                    f"plugins/io.github.niwantha33.zew.ui_{version}.jar"}
        if set(files) != expected:
            raise ValueError("Unexpected version directory layout: " + version)
    current = check_channel(read_blob(root, rows["channel.properties"]).decode("utf-8"), versions)
    prefix = f"downloads/{PREVIEW}/"
    archive = read_blob(root, rows[prefix + ASSET])
    if digest(archive) != ASSET_SHA:
        raise ValueError("Retained preview archive differs from recorded release checksum")
    sums = read_blob(root, rows[prefix + "SHA256SUMS.txt"]).decode("utf-8")
    checked = set()
    for line in sums.splitlines():
        sha, name = line.split("  ", 1)
        if "/" in name or "\\" in name or not safe_name(name) or name in checked:
            raise ValueError("Invalid preview checksum entry")
        checked.add(name)
        if digest(read_blob(root, rows[prefix + name])) != sha:
            raise ValueError("Preview checksum mismatch")
    if checked != {ASSET, "RTOS_ANALYSIS_ROADMAP.md", "START_HERE.md", "release-provenance.json"}:
        raise ValueError("Incomplete preview checksum set")
    prov = json.loads(read_blob(root, rows[prefix + "release-provenance.json"]))
    historical_channel = check_channel(prov["channel_snapshot"], versions)
    if historical_channel["version"] != PREVIEW:
        raise ValueError("Preview provenance version mismatch")
    entries = zip_entries(archive)
    with zipfile.ZipFile(io.BytesIO(archive)) as z:
        if set(entries) != set(versions[PREVIEW]):
            raise ValueError("Preview archive paths differ from retained site")
        for name in entries:
            if digest(z.read(name)) != versions[PREVIEW][name]["sha256"]:
                raise ValueError("Preview archive member differs from retained site")
    if downloaded is not None:
        if downloaded.stat().st_size > LIMIT or digest(downloaded.read_bytes()) != ASSET_SHA:
            raise ValueError("Downloaded release asset differs from retained preview")
    bundles = [r["jar"] for files in versions.values() for r in files.values() if "jar" in r]
    return {"schema": 1, "updates_commit": ref, "tree_files": len(rows),
            "version_count": len(versions), "channel": current,
            "preview": {"sha256": ASSET_SHA, "matched_members": len(entries),
                        "checksum_entries": len(checked),
                        "github_release_asset_bytes_verified": downloaded is not None},
            "summary": {"jars": len(bundles),
                        "licence_differences": sum(not r["apache_licence_matches"] for r in bundles),
                        "without_dedicated_notice": sum(not r["dedicated_notice_present"] for r in bundles),
                        "known_source_blob_matches": sum(len(r["known_source_blob_matches"]) for r in bundles),
                        "review_path_members": sum(len(r["review_path_members"]) for r in bundles),
                        "cache_members": sum(len(r["cache_members"]) for r in bundles),
                        "excluded_named_members": sum(len(r["excluded_named_members"]) for r in bundles),
                        "selected_binary_signatures": sum(len(r["selected_binary_signatures"]) for r in bundles)},
            "versions": versions,
            "limitations": ["Historical notice absence is a review item, not proof of licence violation",
                            "Exact object matches and path hints are review evidence, not proof of ownership or derivative-work identity",
                            "No source ownership or complete embedded component licence determination",
                            "No website deployment or external mirror verification",
                            "No publication, release deletion or history change"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--commit", default=SNAPSHOT)
    parser.add_argument("--release-archive", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    docs = Path(__file__).resolve().parents[1] / "docs"
    review = review_index(json.loads((docs / "public-history-review.json").read_text(encoding="utf-8")),
                          json.loads((docs / "source-provenance-ledger.json").read_text(encoding="utf-8")))
    report = inspect(args.root, args.commit, (args.root / "LICENSE").read_bytes(), args.release_archive, review)
    with args.output.open("x", encoding="utf-8") as stream:
        json.dump(report, stream, sort_keys=True, indent=2)
        stream.write("\n")
    print(json.dumps({"versions": report["version_count"], **report["summary"]}, sort_keys=True))


if __name__ == "__main__":
    main()
