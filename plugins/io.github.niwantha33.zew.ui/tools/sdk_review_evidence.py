#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Collect review evidence from exact legacy SDK archives, never approve them.

Use only official archives with independently established published SHA-256.
Collect member names and notice bytes without executing an installer/compiler.
The output is a review input, not an artifact catalogue or licence conclusion.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import stat
import sys
import tempfile

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

import installation_lifecycle as life
import sdk_compatibility as compatibility

NOTICE = re.compile(r"(^|/)(?:licen[cs]e[^/]*|copying[^/]*|copyright[^/]*|notice[^/]*|exceptions[^/]*)(?:/|$)", re.I)
MAX_NOTICE = 16 * 1024**2
MAX_NOTICES = 256


def evidence(version, cache, catalogue):
    import py7zr
    cache = life.existing_directory(cache)
    matches = [row for row in catalogue["review_candidates"] if row["version"] == version]
    if len(matches) != 1:
        raise ValueError("No unique upstream review candidate")
    candidate = matches[0]
    artifacts = compatibility.validate_legacy(candidate)
    # Never use a hash calculated only from the file being reviewed as provenance.
    for item in artifacts:
        if not isinstance(item.get("sha256"), str) or not life.HEX.fullmatch(item["sha256"]):
            raise ValueError("Published archive SHA-256 unavailable; independent provenance required")
    rows = []
    for item in artifacts:
        path = cache / item["file"]
        info = life.plain(path)
        if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_size != item["size"]:
            raise ValueError("Invalid candidate archive: " + path.name)
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != item["sha256"]:
                raise ValueError("Candidate archive digest differs from published identity")
        with tempfile.TemporaryDirectory(prefix="zew-sdk-notices-") as directory:
            folder = Path(directory).resolve()
            with py7zr.SevenZipFile(path) as archive:
                entries = archive.list()
                compatibility.archive_members(entries)
                notices = [entry for entry in entries if not entry.is_directory and NOTICE.search(entry.filename)]
                if (len(notices) > MAX_NOTICES or any(entry.uncompressed is None or entry.uncompressed > MAX_NOTICE for entry in notices)
                        or sum(entry.uncompressed for entry in notices) > 64 * 1024**2):
                    raise ValueError("Candidate notice inventory exceeds review bounds")
                if notices:
                    archive.extract(path=folder, targets=[entry.filename for entry in notices])
            notice_rows = []
            for entry in notices:
                notice = folder / entry.filename
                life.existing_directory(notice.parent)
                info = life.plain(notice)
                if not stat.S_ISREG(info.st_mode) or info.st_size != entry.uncompressed or info.st_nlink != 1:
                    raise ValueError("Unexpected extracted notice file")
                data = notice.read_bytes()
                notice_rows.append({"path": entry.filename, "sha256": hashlib.sha256(data).hexdigest(),
                                    "size": len(data), "text": data.decode("utf-8", errors="replace")})
            with path.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != item["sha256"]:
                    raise ValueError("Archive changed during review")
            rows.append({"file": item["file"], "size": item["size"], "sha256": item["sha256"],
                         "member_count": len(entries), "notice_candidates": notice_rows,
                         "review": "pending"})
    return {"schema": 1, "kind": "legacy-sdk-review-evidence", "version": version,
            "status": "REVIEW_EVIDENCE_ONLY", "artifacts": rows,
            "approved": False, "compiler_executed": False,
            "limitations": "Name-based notice discovery is not complete licence analysis. Review upstream components, distribution terms, missing notices and applicable obligations independently."}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--cache", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    catalogue = json.loads(Path(__file__).with_name(compatibility.CATALOG).read_text(encoding="utf-8"))
    result = evidence(args.version, args.cache, catalogue)
    life.existing_directory(args.output.parent)
    life.write_once(args.output, result)
    print("REVIEW_EVIDENCE_ONLY", args.output)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
