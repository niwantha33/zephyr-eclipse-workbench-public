#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""AI01-P06: narrow, fail-closed policy for managed AI catalogue and packaged payloads.

No external acquisition, scanner, licence decision or release authorisation.
Optional unshipped candidates remain review items, not core release failures.
"""
import argparse
from datetime import date
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import stat
import subprocess
import sys
from urllib.parse import urlsplit
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REGISTER = "ai/dependency-review.json"
SHA = re.compile(r"[a-f0-9]{64}")
COMMIT = re.compile(r"[a-f0-9]{40}")
ID = re.compile(r"[a-z0-9][a-z0-9._-]{0,95}")
MAX_REGISTER = 2 * 1024**2
MAX_RECORDS = 512
MAX_NOTICE = 2 * 1024**2
MAX_TREE = 32 * 1024**2
MODEL_SUFFIXES = (".zewai", ".pte", ".pt", ".pth", ".ptl", ".tflite", ".onnx", ".safetensors",
                  ".gguf", ".ggml", ".npy", ".npz", ".h5", ".hdf5", ".ckpt",
                  ".pb", ".pbtxt", ".pkl", ".pickle", ".joblib", ".parquet")
EXTERNAL_SUFFIXES = (".whl", ".pack", ".atpack", ".pdsc", ".pdsc.xml", ".pack.zip")
PAYLOAD_DIRS = {"ai-models", "ai-datasets", "ai-wheels", "ai-runtime-cache", "model-weights"}
PROHIBITED_DEFAULT = re.compile(
    r"(?:^|[-_.])(?:cuda|cudnn|cublas|tensorrt|rocm|hip|nvidia)(?:$|[-_.])", re.I)
# A deliberately small policy allowlist for managed CPU-only defaults. Other
# expressions, including copyleft/dual-licensing, need an explicit policy
# extension after independent review, not an automatic rejection of OSS.
DEFAULT_EXPRESSIONS = {"Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "ISC",
                       "Python-2.0", "PSF-2.0", "Zlib", "0BSD", "Unlicense"}
KINDS = {"host-wheel", "target-source", "model", "dataset", "template", "vendor-pack"}


def text_field(value):
    return isinstance(value, str) and 0 < len(value) <= 2048 and bool(value.strip())


def digest(value):
    return isinstance(value, str) and SHA.fullmatch(value) is not None


def safe_path(value):
    if not isinstance(value, str) or len(value) > 1024:
        raise ValueError("Invalid review path")
    p = PurePosixPath(value)
    if (not p.parts or p.is_absolute() or p.as_posix() != value or ".." in p.parts
            or "\\" in value or ":" in value or any(ord(c) < 32 or ord(c) == 127 for c in value)):
        raise ValueError("Unsafe review path")
    return p


def payload_path(value):
    p = safe_path(value.rstrip("/"))
    lower = p.as_posix().lower()
    return (lower.endswith(MODEL_SUFFIXES + EXTERNAL_SUFFIXES)
            or any(part.lower() in PAYLOAD_DIRS for part in p.parts))


def approved_origin(value):
    if not text_field(value):
        return False
    try:
        p = urlsplit(value)
        return (p.scheme == "https" and p.hostname in {"files.pythonhosted.org", "codeload.github.com"}
                and p.netloc == p.hostname and not p.query and not p.fragment
                and p.path.startswith("/") and "%" not in value
                and all(part not in ("", ".", "..") for part in p.path[1:].split("/"))
                and not any(c.isspace() for c in value) and "\\" not in value)
    except ValueError:
        return False


def read_notice(root, row):
    path = safe_path(row["path"])
    if path.parts[:2] != ("ai", "notices") or len(path.parts) < 3 or not digest(row.get("sha256")):
        raise ValueError("Notice must be an exact reviewed ai/notices file")
    current = root
    for part in path.parts:
        current = current / part
        info = current.lstat()
        if stat.S_ISLNK(info.st_mode) or getattr(info, "st_file_attributes", 0) & 0x400:
            raise ValueError("Linked notice refused")
    if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or not 0 < info.st_size <= MAX_NOTICE:
        raise ValueError("Missing or oversized applicable notice")
    with current.open("rb") as stream:
        raw = stream.read(MAX_NOTICE + 1)
    if len(raw) != info.st_size or not raw.strip() or hashlib.sha256(raw).hexdigest() != row["sha256"]:
        raise ValueError("Applicable notice bytes differ")


def validate_register(doc, root):
    if (not isinstance(doc, dict) or doc.get("schema") != 1
            or doc.get("kind") != "ai-dependency-review-register"
            or not isinstance(doc.get("records"), list) or len(doc["records"]) > MAX_RECORDS):
        raise ValueError("Invalid AI dependency review register")
    ids, notices, pending, defaults = set(), set(), [], []
    for row in doc["records"]:
        name = row["id"]
        if (not isinstance(name, str) or not ID.fullmatch(name) or name in ids
                or row.get("kind") not in KINDS or not text_field(row.get("version"))
                or row.get("distribution_approved") is not False
                or type(row.get("managed_default")) is not bool):
            raise ValueError("Invalid or duplicate AI review identity")
        ids.add(name)
        if row.get("scope") not in {"optional-external", "local-cpu-build-use"}:
            raise ValueError("No bundled AI dependency scope is supported")
        if row.get("kind") == "vendor-pack" and row["scope"] != "optional-external":
            raise ValueError("Vendor pack must remain external")
        if row.get("review") not in {"pending", "approved-build-use"}:
            raise ValueError("Unknown review decision")
        if row.get("sha256") is not None and not digest(row["sha256"]):
            raise ValueError("Invalid artifact checksum")
        if row.get("commit") is not None and not COMMIT.fullmatch(row["commit"]):
            raise ValueError("Invalid source commit")
        applicable = row.get("notices", [])
        if not isinstance(applicable, list) or len(applicable) > 256:
            raise ValueError("Invalid notice list")
        used = set()
        for item in applicable:
            read_notice(root, item)
            path = item["path"]
            if path.casefold() in used:
                raise ValueError("Duplicate notice identity")
            used.add(path.casefold())
            notices.add(path)
        if row["managed_default"]:
            artifact = row.get("artifact")
            if not text_field(artifact) or not re.fullmatch(r"[A-Za-z0-9_.+-]+", artifact):
                raise ValueError("Exact default artifact filename required")
            if (row["scope"] != "local-cpu-build-use" or row["review"] != "approved-build-use"
                    or row["kind"] not in {"host-wheel", "target-source"}
                    or row.get("cpu_only_reviewed") is not True or row.get("mandatory_fees") is not False
                    or PROHIBITED_DEFAULT.search(name) or PROHIBITED_DEFAULT.search(artifact)
                    or not digest(row.get("sha256"))
                    or not approved_origin(row.get("url"))
                    or row.get("licence_expression") not in DEFAULT_EXPRESSIONS
                    or not applicable or not text_field(row.get("reviewer"))
                    or not text_field(row.get("obligations"))
                    or not text_field(row.get("source_availability"))
                    or not digest(row.get("review_evidence_sha256"))
                    or not text_field(row.get("review_date"))):
                raise ValueError("Managed default lacks exact independent CPU/licence evidence: " + name)
            date.fromisoformat(row["review_date"])
            origin = urlsplit(row["url"])
            if row["kind"] == "host-wheel":
                if (origin.hostname != "files.pythonhosted.org" or not artifact.endswith(".whl")
                        or origin.path.rsplit("/", 1)[-1] != artifact):
                    raise ValueError("Default host wheel origin/filename differs")
            else:
                repositories = {"executorch": "pytorch/executorch", "cmsis-nn": "ARM-software/CMSIS-NN",
                                "cmsis-dsp": "ARM-software/CMSIS-DSP", "tflite-micro": "tensorflow/tflite-micro"}
                if (name not in repositories or origin.hostname != "codeload.github.com"
                        or origin.path != "/" + repositories[name] + "/tar.gz/" + str(row.get("commit"))
                        or artifact != name + "-" + str(row.get("commit")) + ".tar.gz"):
                    raise ValueError("Default target origin/commit differs")
            if row["kind"] == "target-source" and not COMMIT.fullmatch(str(row.get("commit", ""))):
                raise ValueError("Managed target source requires exact commit")
            defaults.append(name)
        else:
            pending.append(name)
    return {"default_candidates": sorted(defaults), "optional_nondefault": sorted(pending),
            "notice_paths": sorted(notices)}


def read_register(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size > MAX_REGISTER:
        raise ValueError("Missing or oversized AI review register")
    def unique(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError("Duplicate register key")
            result[key] = value
        return result
    with path.open("rb") as stream:
        raw = stream.read(MAX_REGISTER + 1)
    if len(raw) > MAX_REGISTER:
        raise ValueError("AI review register exceeds bound")
    return json.loads(raw, object_pairs_hook=unique)


def git(root, args, limit=MAX_TREE):
    # Local exact checked-out tree only; no fetching or external commands.
    import tempfile
    with tempfile.TemporaryFile() as stream:
        subprocess.run(["git", "--no-replace-objects", "-C", str(root), *args],
                       stdin=subprocess.DEVNULL, stdout=stream, stderr=subprocess.DEVNULL,
                       check=True, timeout=60)
        if stream.tell() > limit:
            raise ValueError("Git inventory exceeds bound")
        stream.seek(0)
        return stream.read()


def tree(root):
    raw = git(root, ["ls-tree", "-rz", "--full-tree", "HEAD"])
    if raw and not raw.endswith(b"\0"):
        raise ValueError("Incomplete Git inventory")
    rows = {}
    for item in raw.split(b"\0")[:-1]:
        header, path = item.split(b"\t", 1)
        mode, kind, sha = header.decode("ascii").split()
        name = path.decode("utf-8")
        if name in rows:
            raise ValueError("Duplicate Git entry")
        rows[name] = (mode, kind, sha)
    return rows


def check_tree(root, rows, doc, summary):
    allowed = {REGISTER, "ai/README.md"} | set(summary["notice_paths"])
    for name, (mode, kind, sha) in rows.items():
        if name.startswith("ai/"):
            if name not in allowed or kind != "blob" or mode != "100644":
                raise ValueError("Unregistered AI content: " + name)
            path = root / name
            if path.is_symlink() or not path.is_file() or path.stat().st_size > MAX_REGISTER:
                raise ValueError("Invalid AI register/notice checkout")
            raw = path.read_bytes()
            if hashlib.sha1(b"blob " + str(len(raw)).encode() + b"\0" + raw).hexdigest() != sha:
                raise ValueError("AI checkout differs from exact Git tree")
        # Existing non-AI firmware and assets retain their own policy.
        if name.startswith("ai/") and payload_path(name):
            raise ValueError("AI payload must not be committed: " + name)
    if not ({REGISTER} | set(summary["notice_paths"])).issubset(rows):
        raise ValueError("AI register or applicable notice is not committed")
    return doc


def changes(previous, current):
    before = {r["id"]: r for r in previous.get("records", [])}
    after = {r["id"]: r for r in current["records"]}
    changed = sorted(name for name in set(before) & set(after) if before[name] != after[name])
    identity_fields = ("kind", "version", "artifact", "commit", "url", "sha256", "licence_expression",
                       "notices", "scope", "obligations", "source_availability", "cpu_only_reviewed",
                       "mandatory_fees", "managed_default")
    for name in changed:
        old, new = before[name], after[name]
        if (new.get("managed_default") is True
                and any(old.get(k) != new.get(k) for k in identity_fields)
                and old.get("review_evidence_sha256") == new.get("review_evidence_sha256")):
            raise ValueError("Changed managed default requires fresh exact review evidence: " + name)
    return {"added": sorted(set(after) - set(before)), "removed": sorted(set(before) - set(after)),
            "changed": changed}


def reject_packaged_ai(archive, label):
    for item in archive.infolist():
        if payload_path(item.filename):
            raise ValueError("Unapproved AI payload in " + label + ": " + item.filename)
        # Register/acquisition configuration is not a shipped product feature.
        if any(part.lower() == "dependency-review.json" for part in PurePosixPath(item.filename).parts):
            raise ValueError("Local AI review register unexpectedly packaged")
        if not item.is_dir():
            with archive.open(item) as stream:
                prefix = stream.read(16)
            if prefix[:4] == b"GGUF" or prefix[4:8] in (b"TFL3", b"ET12"):
                raise ValueError("Unapproved AI model signature in " + label + ": " + item.filename)


def audit(root, previous=None):
    root = root.resolve(strict=True)
    doc = read_register(root / REGISTER)
    summary = validate_register(doc, root)
    check_tree(root, tree(root), doc, summary)
    result = {"schema": 1, "status": "AI_POLICY_CHECKED", "commit": git(root, ["rev-parse", "HEAD"], 128).decode().strip(),
              **summary, "licence_approved": False, "release_approved": False}
    if previous is not None:
        result["dependency_changes"] = changes(previous, doc)
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--base", help="Exact locally available base commit for change evidence")
    args = parser.parse_args(argv)
    previous = None
    if args.base:
        if not COMMIT.fullmatch(args.base):
            raise ValueError("Select an exact base commit")
        # The introductory commit has no base register. Distinguish that
        # case from inaccessible Git objects and malformed existing data.
        names = git(args.root, ["ls-tree", "-z", args.base, "--", REGISTER])
        previous = json.loads(git(args.root, ["show", args.base + ":" + REGISTER], MAX_REGISTER)) if names else {}
    print(json.dumps(audit(args.root, previous), indent=2, sort_keys=True))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
