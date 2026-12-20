# SPDX-License-Identifier: Apache-2.0
"""Check known attribution payloads against the reviewed checkout.

This is a byte-integrity and inclusion check, not a licence scanner, SBOM
generator or determination of redistribution rights.
"""
from pathlib import Path
import zipfile

NOTICE = "THIRD_PARTY_NOTICES.md"
MAX_NOTICE_BYTES = 256 * 1024
MODULES = {
    "io.github.niwantha33.zew.feature": "features/io.github.niwantha33.zew.feature",
    "io.github.niwantha33.zew.core": "plugins/io.github.niwantha33.zew.core",
    "io.github.niwantha33.zew.ui": "plugins/io.github.niwantha33.zew.ui",
    "cli": "notices/cli",
}


def required_notices(root, scope):
    """Expected archive names and checked-out sources for a specific distribution."""
    base = Path(root) / MODULES[scope]
    paths = {"LICENSE": Path(root) / "LICENSE", NOTICE: base / NOTICE, "NOTICE": base / "NOTICE"}
    if scope == "io.github.niwantha33.zew.ui":
        paths["tools/setup-licences.txt"] = base / "tools/setup-licences.txt"
    return paths


def expected_bytes(source, *, normalize_text=False):
    if not source.is_file() or source.stat().st_size > MAX_NOTICE_BYTES:
        raise ValueError(f"Missing or oversized notice source: {source.name}")
    value = source.read_bytes()
    if normalize_text:
        # Match deterministic zipapp text normalization on Windows and POSIX.
        value = value.decode("utf-8").replace("\r\n", "\n").replace("\r", "\n").encode("utf-8")
    if not value.strip() or len(value) > MAX_NOTICE_BYTES:
        raise ValueError(f"Empty or oversized notice source: {source.name}")
    return value


def verify_notices(archive, root, scope, *, normalize_text=False):
    members = archive.infolist()
    for name, source in required_notices(root, scope).items():
        wanted = expected_bytes(source, normalize_text=normalize_text)
        # Reject duplicate and case-variant names, including directory aliases.
        matches = [entry for entry in members
                   if entry.filename.rstrip("/").casefold() == name.casefold()]
        if len(matches) != 1 or matches[0].filename != name or matches[0].is_dir():
            raise ValueError(f"Missing, duplicate or ambiguous notice in {scope}: {name}")
        member = matches[0]
        if member.file_size != len(wanted) or member.file_size > MAX_NOTICE_BYTES:
            raise ValueError(f"Incorrect notice size in {scope}: {name}")
        with archive.open(member) as stream:
            actual = stream.read(MAX_NOTICE_BYTES + 1)
        if actual != wanted:
            raise ValueError(f"Notice differs from reviewed source in {scope}: {name}")


def verify_file(path, root, scope, *, normalize_text=False):
    with zipfile.ZipFile(path) as archive:
        verify_notices(archive, root, scope, normalize_text=normalize_text)
