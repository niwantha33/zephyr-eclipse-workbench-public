# SPDX-License-Identifier: Apache-2.0
"""Narrow REL06-P07 packaging boundary, not an exhaustive licence scanner."""
import json
import lzma
import xml.etree.ElementTree as ET
from pathlib import PurePosixPath
import re
import zipfile

if __package__:
    from .ai_ci_policy import reject_packaged_ai
else:
    from ai_ci_policy import reject_packaged_ai

# These are not permitted payloads in our Workbench-only p2 distribution.
# Outer p2 metadata/bundle/feature JARs are inspected separately.
FORBIDDEN = (".svd", ".svd.xml", ".svd.gz", ".pdsc", ".pdsc.xml", ".cpdsc",
             ".pack", ".pack.zip", ".atpack", ".dfp", ".exe", ".dll", ".pyd",
             ".dylib", ".a", ".lib", ".o", ".obj", ".elf", ".hex", ".bin",
             ".uf2", ".axf", ".jar", ".zip", ".7z", ".whl", ".tar", ".tgz", ".tar.gz",
             ".msi", ".msp", ".msix", ".msixbundle", ".appx", ".appxbundle",
             ".cab", ".deb", ".rpm", ".dmg", ".pkg", ".iso", ".rar",
             ".gz", ".bz2", ".xz", ".zst", ".lz4", ".com", ".sys", ".ocx", ".drv")
VENDOR_DIRS = {"svd-vendors", "vendor-svd", "vendor-binaries", "vendor-tools"}
NATIVE_MAGIC = (b"MZ", b"\x7fELF", b"\x37\x7a\xbc\xaf\x27\x1c",
                b"PK\x03\x04", b"PK\x05\x06", b"!<arch>\n",
                b"\xfe\xed\xfa\xce", b"\xfe\xed\xfa\xcf",
                b"\xce\xfa\xed\xfe", b"\xcf\xfa\xed\xfe",
                b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1",  # MSI/OLE
                b"MSCF", b"\xed\xab\xee\xdb",  # CAB / RPM
                b"Rar!\x1a\x07", b"\x1f\x8b", b"BZh",
                b"\xfd7zXZ\x00", b"\x28\xb5\x2f\xfd", b"\x04\x22\x4d\x18")
CATALOG = "svd-download-catalog.json"
REVISION = "be20aa12560889d6125d144cdb48cf615ac17628"
LICENCE_BLOB = "fb8dfb87d8c21ddf8e884cb48340b2dc8d8541fe"


def validate_catalog(catalog, register):
    if register.get("schema") != 1 or not isinstance(catalog, list):
        raise ValueError("Invalid vendor download review register")
    rows = register.get("records")
    if not isinstance(rows, list) or not rows or len(rows) != len(catalog):
        raise ValueError("Vendor catalogue/review count differs")
    keyed = {}
    for row in rows:
        entry = row["catalog"]
        key = (entry["part"], entry.get("qualifier", ""))
        if key in keyed or row.get("redistribution_approved") is not False or row.get("per_file_review") != "pending":
            raise ValueError("Unexpected vendor review decision or duplicate")
        keyed[key] = row
    seen = set()
    for entry in catalog:
        key = (entry["part"], entry.get("qualifier", ""))
        if key in seen or key not in keyed or entry != keyed[key]["catalog"]:
            raise ValueError("Vendor catalogue entry differs from review register")
        seen.add(key)
        row = keyed[key]
        if entry["type"] == "pack":
            if entry["sha256"] or row["scope"] != "blocked-unreviewed-pack":
                raise ValueError("Unreviewed pack must remain disabled")
        elif entry["type"] == "svd":
            prefix = f"https://raw.githubusercontent.com/espressif/svd/{REVISION}/svd/"
            if (row["scope"] != "existing-opt-in-upstream-fetch-only"
                    or row["upstream_revision"] != REVISION
                    or row["upstream_root_licence"] != "Apache-2.0"
                    or row["upstream_licence_git_blob"] != LICENCE_BLOB
                    or entry["url"] != prefix + entry["part"] + ".svd"
                    or not re.fullmatch(r"[a-f0-9]{64}", entry["sha256"])):
                raise ValueError("Unreviewed SVD origin or digest")
        else:
            raise ValueError("Unsupported vendor download type")


def reject_payload(archive, label):
    reject_packaged_ai(archive, label)
    seen = set()
    for item in archive.infolist():
        name = item.filename
        path = PurePosixPath(name)
        if (name in seen or "\\" in name or path.is_absolute()
                or ".." in path.parts or not path.parts):
            raise ValueError(f"Unsafe or duplicate archive member in {label}: {name}")
        seen.add(name)
        if any(part.lower() in VENDOR_DIRS for part in path.parts):
            raise ValueError(f"Vendor payload directory in {label}: {name}")
        if item.is_dir():
            continue
        lower = name.lower()
        if (lower.endswith(FORBIDDEN) or re.search(r"\.so(?:\.[0-9]+)*$", lower)
                or re.fullmatch(r"(?:jlink(?:gdbserver(?:cl)?|arm|exe)?|jlinkusb)(?:[._-].*)?", path.name.lower())):
            raise ValueError(f"Excluded vendor/native/archive payload in {label}: {name}")
        # Class files have a different magic. No extraction or recursive unpack.
        with archive.open(item) as stream:
            header = stream.read(8)
        if any(header.startswith(magic) for magic in NATIVE_MAGIC):
            raise ValueError(f"Unexpected executable/archive signature in {label}: {name}")


def verify_vendor_boundary(site, root):
    expected = {"content.jar", "artifacts.jar"}
    expected.update(p.relative_to(site).as_posix()
                    for folder in ("plugins", "features") for p in (site / folder).glob("*.jar"))
    # P2 root supports only expected metadata and bundle locations. Check
    # all remaining files as well so loose native/vendor payloads cannot hide.
    for path in site.rglob("*"):
        if path.is_symlink():
            raise ValueError("Unexpected symlink in p2 site")
        if path.is_dir():
            continue
        name = path.relative_to(site).as_posix()
        if name in expected:
            continue
        if name in ("content.xml.xz", "artifacts.xml.xz"):
            # Existing Tycho compressed metadata, not a vendor archive.
            with lzma.open(path, "rb") as stream:
                data = stream.read(16 * 1024 * 1024 + 1)
            if (len(data) > 16 * 1024 * 1024 or b"<!DOCTYPE" in data.upper()
                    or b"<!ENTITY" in data.upper() or ET.fromstring(data).tag != "repository"):
                raise ValueError("Invalid compressed p2 metadata: " + name)
        elif name != "p2.index":
            raise ValueError("Unexpected loose p2 payload: " + name)
    source = root / "plugins/io.github.niwantha33.zew.core/src" / CATALOG
    reviewed = json.loads((root / "docs/vendor-download-review.json").read_text(encoding="utf-8"))
    validate_catalog(json.loads(source.read_text(encoding="utf-8")), reviewed)
    found = 0
    for name in sorted(expected):
        with zipfile.ZipFile(site / name) as archive:
            reject_payload(archive, name)
            if CATALOG in archive.namelist():
                if not name.startswith("plugins/io.github.niwantha33.zew.core_"):
                    raise ValueError("Vendor catalogue in unexpected bundle")
                if archive.read(CATALOG) != source.read_bytes():
                    raise ValueError("Packaged vendor catalogue differs from reviewed source")
                found += 1
    if found != 1:
        raise ValueError("Expected one exact vendor catalogue")
    print("Verified P07 vendor payload exclusion and opt-in catalogue boundary.")
