# SPDX-License-Identifier: Apache-2.0
"""Record files from a disposable Windows managed-tool qualification install."""
import argparse
import json
from pathlib import Path
import re
import stat

if __package__:
    from .eclipse_host_inventory import MAX_ENTRIES, category, checked_path, record_file
else:
    from eclipse_host_inventory import MAX_ENTRIES, category, checked_path, record_file

REQUIRED_ROOTS = ("python", "git", "sdk")
OPTIONAL_ROOTS = ("board-python/esp32s3", "board-python/mcuboot")
TOTAL_BYTES = 16 * 1024**3


LOCK_ROOT = Path(__file__).resolve().parents[1] / "plugins/io.github.niwantha33.zew.ui/tools"
PROFILES = {"python": "setup-lock.json",
            "board-python/esp32s3": "esp32s3-python-lock.json",
            "board-python/mcuboot": "mcuboot-python-lock.json"}
EMPTY_SHA = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"


def normalise(name):
    return re.sub(r"[-_.]+", "-", name).lower()


def compare_notices(records, files, prefixes, observed):
    """Compare exact allowed installed paths; never match by basename/digest alone."""
    results = []
    seen = set()
    for record in records:
        path = record["path"]
        sha = record["sha256"]
        if (not isinstance(path, str) or not path or "\\" in path or ":" in path
                or any(p in ("", ".", "..") for p in path.split("/"))
                or not re.fullmatch(r"[a-f0-9]{64}", sha) or path in seen):
            raise ValueError("Invalid or duplicate locked notice")
        seen.add(path)
        candidates = sorted({prefix + path for prefix in prefixes} & files.keys())
        if not observed:
            status = "installation-not-observed"
        elif len(candidates) > 1:
            status = "ambiguous-installed-path"
        elif not candidates:
            status = "not-observed-at-expected-path"
        elif files[candidates[0]]["sha256"] != sha:
            status = "digest-mismatch"
        elif sha == EMPTY_SHA or files[candidates[0]]["bytes"] == 0:
            status = "empty-notice"
        else:
            status = "matching-bytes-review-pending"
        results.append({"archive_path": path, "expected_sha256": sha,
                        "observations": [files[p] for p in candidates],
                        "status": status, "locked_empty_notice": sha == EMPTY_SHA})
    return results


def python_review(group, lock):
    if lock.get("schema") != 1 or not isinstance(lock.get("packages"), list) or not lock["packages"]:
        raise ValueError("Invalid Python lock")
    files = {f["path"]: f for f in group["files"]}
    installed = {}
    for path in files:
        # Distribution metadata identities are directory-name evidence, not
        # execution/import or a verified METADATA Name/Version field.
        match = re.fullmatch(r"(?:Lib/site-packages/|lib/site-packages/)?([^/]+)-([^/]+)\.dist-info/METADATA", path)
        if match:
            installed.setdefault(normalise(match[1]), []).append((match[2], path))
    seen = set()
    rows = []
    for pkg in lock["packages"]:
        name, version = normalise(pkg["name"]), pkg["version"]
        if name in seen or not re.fullmatch(r"[a-f0-9]{64}", pkg["sha256"]):
            raise ValueError("Duplicate or unpinned Python package")
        seen.add(name)
        identities = sorted(installed.get(name, []))
        observed = group["status"] == "observed"
        if not observed:
            status = "installation-not-observed"
        elif not identities:
            status = "distribution-metadata-not-observed"
        elif len(identities) != 1:
            status = "ambiguous-distribution-metadata"
        elif identities[0][0] != version:
            status = "version-directory-mismatch"
        else:
            status = "version-directory-match-review-pending"
        notices = compare_notices(pkg.get("license_files", []), files,
                                  ("", "Lib/site-packages/", "lib/site-packages/"), observed)
        rows.append({"name": name, "version": version, "archive": pkg["file"],
                     "archive_sha256": pkg["sha256"], "declared_licence": pkg.get("license"),
                     "metadata_paths": [p for _, p in identities], "status": status,
                     "locked_notices": notices,
                     "notice_lock_status": "recorded" if notices else "no-pinned-notice-record",
                     "decision": "pending", "redistribution_approved": False})
    return {"root": group["root"], "status": group["status"], "packages": rows,
            "unlocked_distribution_metadata": [
                {"name": name, "version": ver, "path": p}
                for name, identities in sorted(installed.items()) if name not in seen
                for ver, p in sorted(identities)]}


def licence_review(groups, lock_root):
    by_root = {g["root"]: g for g in groups}
    locks = {name: json.loads((lock_root / name).read_text(encoding="utf-8"))
             for name in PROFILES.values()}
    profiles = [python_review(by_root[root], locks[name]) for root, name in PROFILES.items()]
    setup = locks["setup-lock.json"]
    artifacts = []
    sdk_prefix = "zephyr-sdk-" + setup["sdk"] + "/"
    for row in setup["external_artifact_reviews"]:
        name = row["artifact"]
        if not re.fullmatch(r"[a-f0-9]{64}", row["sha256"]):
            raise ValueError("Unpinned external archive")
        if name.startswith("python-"):
            root, prefixes = "python", ("",)
        elif name.startswith("MinGit-"):
            root, prefixes = "git", ("",)
        elif name.startswith("zephyr-sdk-"):
            root, prefixes = "sdk", ("", sdk_prefix)
        elif name.startswith("toolchain_gnu_"):
            # Managed SDK 1.0.1 places the architecture directory under gnu/.
            root, prefixes = "sdk", ("", sdk_prefix, "gnu/", sdk_prefix + "gnu/")
        else:
            raise ValueError("Unknown external archive mapping")
        group = by_root[root]
        files = {f["path"]: f for f in group["files"]}
        records = row.get("licence_files", [])
        # SDK minimal archive paths include a versioned root that may be
        # removed by installation. Compare only these explicit layouts.
        if name.startswith("zephyr-sdk-"):
            records = [{**r, "path": r["path"].removeprefix(sdk_prefix)} for r in records]
        artifacts.append({"archive": name, "archive_sha256": row["sha256"],
                          "installed_root": root,
                          "locked_notices": compare_notices(records, files, prefixes, group["status"] == "observed"),
                          "decision": "pending", "redistribution_approved": False})
    counts = {}
    for notice in [n for p in profiles for row in p["packages"] for n in row["locked_notices"]] + [
            n for artifact in artifacts for n in artifact["locked_notices"]]:
        counts[notice["status"]] = counts.get(notice["status"], 0) + 1
    return {"python_profiles": profiles, "external_archives": artifacts,
            "summary": {"package_lock_entries": sum(len(p["packages"]) for p in profiles),
                        "external_archive_entries": len(artifacts),
                        "notice_status_counts": counts,
                        "packages_without_notice_pins": sum(row["notice_lock_status"] != "recorded"
                            for p in profiles for row in p["packages"])},
            "limitations": ["Installed files are not original archive member inventories",
                            "Directory-name metadata matches do not establish installed distribution identity",
                            "sdist or wheel installation may relocate or transform notices",
                            "Native and nested dependency terms and corresponding source remain unreviewed",
                            "No redistribution approval"]}


def collect(root, commit):
    if not re.fullmatch(r"[a-f0-9]{40}", commit):
        raise ValueError("Expected the qualification commit SHA")
    root = root.absolute()
    checked_path(Path(root.anchor), root)
    root = root.resolve(strict=True)
    ready = checked_path(root, root / ".zew-ready")
    if not ready.is_file():
        raise ValueError("Expected a qualified managed installation")

    budget = [TOTAL_BYTES]
    remaining = MAX_ENTRIES
    groups = []
    for name in (*REQUIRED_ROOTS, *OPTIONAL_ROOTS):
        directory = checked_path(root, root / name)
        files = []
        if not directory.exists() and name in OPTIONAL_ROOTS:
            groups.append({"root": name, "status": "not-observed", "files": files})
            continue
        if not directory.is_dir():
            raise ValueError(f"Missing managed tool directory: {name}")
        pending = [directory]
        while pending:
            for path in pending.pop().iterdir():
                remaining -= 1
                if remaining < 0:
                    raise ValueError("Managed tool entry count exceeds inspection budget")
                checked_path(root, path)
                mode = path.stat().st_mode
                if stat.S_ISDIR(mode):
                    pending.append(path)
                elif stat.S_ISREG(mode):
                    relative = path.relative_to(directory).as_posix()
                    files.append({"path": relative, "kind": category(relative) or "other",
                                  **record_file(path, budget)})
                else:
                    raise ValueError("Unsupported managed tool entry")
        if not files:
            raise ValueError(f"Empty managed tool directory: {name}")
        groups.append({"root": name, "status": "observed",
                       "files": sorted(files, key=lambda row: row["path"])})
    return {"schema": 1, "commit": commit, "installations": groups,
            "licence_review": licence_review(groups, LOCK_ROOT),
            "approval_scope": "external build use only",
            "redistribution_review": "open"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    report = collect(args.root, args.commit)
    with args.output.open("x", encoding="utf-8") as stream:
        json.dump(report, stream, indent=2)
        stream.write("\n")
    print("P05 review queue: " + json.dumps(report["licence_review"]["summary"], sort_keys=True))


if __name__ == "__main__":
    main()
