# SPDX-License-Identifier: Apache-2.0
"""Generate the exact candidate record for independent review.

A reviewer needs one exact candidate, not a moving main. This script
records, for one commit: the tree inventory summary, every licence and
notice file with its git blob SHA and SHA-256, any bundled release
artefacts with SHA-256, the finalise-gates snapshot from
docs/FINALISE_GATES.md, the evidence that is still missing, and what
the reviewer should check.

Every value is computed from the checkout or observed in it. Missing
evidence is listed as missing, never filled in. Regeneration at
candidate freeze is one command:

    python3 scripts/candidate_record.py --frozen \
        --output docs/CANDIDATE_RECORD.md

Without --frozen the record is labelled provisional. The author of a
candidate cannot be its independent reviewer; this record does not
approve publication.
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

MAX_FILES = 20000
LICENCE_NAME = re.compile(
    r"^([A-Za-z0-9][A-Za-z0-9.-]*-)?(LICENSE|LICENCE|NOTICE|COPYING|COPYRIGHT)"
    r"(-[A-Za-z0-9]+)?(\.(txt|md))?$"
    r"|^THIRD_PARTY_NOTICES(\.md)?$", re.IGNORECASE)
ARTEFACT_SUFFIXES = {
    ".jar", ".zip", ".whl", ".tar", ".gz", ".xz", ".exe", ".dll",
    ".so", ".dylib", ".bin", ".elf", ".hex", ".svd", ".pyc",
}
# Evidence gaps known at the finalise gates; the record repeats them so
# a reviewer never has to guess what does not exist yet. Keep this list
# in step with docs/FINALISE_GATES.md.
MISSING_EVIDENCE = [
    "Exact-head CI: attach actual candidate run outcomes and job evidence; "
    "historical billing failures are not code qualification.",
    "Seven firmware SPDX documents: matrix root cause fixed "
    "(CONFIG_BUILD_OUTPUT_META=y), documents still not observed; a "
    "real matrix rerun must retain the evidence.",
    "Debugger versions: capture probe built and tested, no probe run "
    "against a real managed installation retained yet.",
    "Owner rights confirmation: 5 points for 10 items unanswered "
    "(docs/REL06_OWNER_CONFIRMATION.md).",
    "Hardware qualification on MSPM0G3507 / ESP32-S3 / STM32F446RE "
    "against the exact candidate: not recorded.",
    "Clean install / update / rollback on the exact candidate: not "
    "recorded.",
    "Independent review itself: no reviewer record exists yet, and "
    "the candidate author cannot be the independent reviewer.",
]


def git_blob_sha(data):
    """Git blob SHA-1 of file bytes, as GitHub listings report it."""
    header = b"blob " + str(len(data)).encode() + b"\0"
    return hashlib.sha1(header + data).hexdigest()


def is_licence_file(path):
    return bool(LICENCE_NAME.match(Path(path).name))


def is_artefact(path):
    return Path(path).suffix.lower() in ARTEFACT_SUFFIXES


def parse_gates(text):
    """(gate, state) rows from the FINALISE_GATES.md checklist table."""
    rows = []
    for line in (text or "").splitlines():
        line = line.strip()
        if not line.startswith("|") or "---" in line:
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if len(cells) >= 2 and cells[0] and cells[0] != "Gate":
            rows.append((cells[0], cells[1].replace("**", "")))
    return rows


def inventory_from_checkout(root):
    """File entries for a checkout: git ls-files, else a bounded walk.

    Each entry: path, size, blob_sha, sha256 (licence/artefact only).
    Symlinks are reported, never followed.
    """
    root = Path(root)
    try:
        out = subprocess.run(
            ["git", "-C", str(root), "ls-files", "-z"],
            capture_output=True, timeout=60)
        names = [n for n in out.stdout.decode().split("\0") if n] \
            if out.returncode == 0 else []
    except (OSError, subprocess.SubprocessError):
        names = []
    if not names:
        names = [p.relative_to(root).as_posix() for p in sorted(root.rglob("*"))
                 if p.is_file() and ".git" not in p.parts]
    if len(names) > MAX_FILES:
        raise ValueError(f"tree has {len(names)} files, cap is {MAX_FILES}")
    entries = []
    for name in sorted(names):
        path = root / name
        if path.is_symlink() or not path.is_file():
            entries.append({"path": name, "size": 0, "blob_sha": None,
                            "sha256": None, "symlink_or_missing": True})
            continue
        data = path.read_bytes()
        entry = {"path": name, "size": len(data),
                 "blob_sha": git_blob_sha(data), "sha256": None}
        if is_licence_file(name) or is_artefact(name):
            entry["sha256"] = hashlib.sha256(data).hexdigest()
        entries.append(entry)
    return entries


def git_bytes(root, *args):
    """Read immutable Git objects, without replacement refs or checkout filters."""
    out = subprocess.run(
        ["git", "--no-replace-objects", "-C", str(root), *args],
        capture_output=True, timeout=60, check=True)
    return out.stdout


def inventory_from_commit(root, revision):
    """Resolve one commit and inventory its actual tree, never the worktree."""
    commit = git_bytes(root, "rev-parse", "--verify", "--end-of-options",
                       revision + "^{commit}").decode("ascii").strip()
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("expected a full SHA-1 commit identity")
    raw = git_bytes(root, "ls-tree", "--full-tree", "-r", "-l", "-z", commit)
    rows = raw.split(b"\0")[:-1]
    if not rows or len(rows) > MAX_FILES:
        raise ValueError("empty or oversized candidate tree")
    entries = []
    gates_text = None
    for row in rows:
        metadata, name = row.split(b"\t", 1)
        mode, kind, oid, size = metadata.decode("ascii").split()
        name = name.decode("utf-8")
        if mode not in ("100644", "100755") or kind != "blob":
            raise ValueError("unsupported candidate tree entry: " + name)
        size = int(size)
        entry = {"path": name, "size": size, "blob_sha": oid,
                 "sha256": None}
        if is_licence_file(name) or is_artefact(name) or name == "docs/FINALISE_GATES.md":
            if size > 64 * 1024 * 1024:
                raise ValueError("candidate evidence blob too large: " + name)
            data = git_bytes(root, "cat-file", "blob", oid)
            if len(data) != size or git_blob_sha(data) != oid:
                raise ValueError("candidate blob identity mismatch: " + name)
            if is_licence_file(name) or is_artefact(name):
                entry["sha256"] = hashlib.sha256(data).hexdigest()
            if name == "docs/FINALISE_GATES.md":
                gates_text = data.decode("utf-8")
        entries.append(entry)
    if gates_text is None or not parse_gates(gates_text):
        raise ValueError("candidate gate checklist missing or empty")
    return commit, entries, gates_text


def commit_of(root, override=None):
    if override:
        return override
    try:
        out = subprocess.run(
            ["git", "-C", str(root), "rev-parse", "HEAD"],
            capture_output=True, timeout=30)
        if out.returncode == 0:
            return out.stdout.decode().strip()
    except (OSError, subprocess.SubprocessError):
        pass
    return None


def build_record(commit, entries, gates_rows, frozen, generated,
                 method):
    """Assemble the record dict from observed values only."""
    licence = [e for e in entries if is_licence_file(e["path"])]
    artefacts = [e for e in entries if is_artefact(e["path"])]
    top = Counter(e["path"].split("/")[0] for e in entries)
    return {
        "candidate_commit": commit,
        "status": "frozen" if frozen else "provisional",
        "generated_utc": generated,
        "method": method,
        "file_count": len(entries),
        "total_bytes": sum(e["size"] for e in entries),
        "empty_files": [e["path"] for e in entries if e["size"] == 0],
        "symlink_or_missing": [e["path"] for e in entries
                               if e.get("symlink_or_missing")],
        "top_level": dict(sorted(top.items())),
        "licence_files": licence,
        "artefacts": artefacts,
        "gates": [{"gate": g, "state": s} for g, s in gates_rows],
        "missing_evidence": list(MISSING_EVIDENCE),
    }


def render_markdown(record):
    r = record
    lines = [
        "<!-- SPDX-License-Identifier: Apache-2.0 -->",
        "# Exact candidate record for independent review",
        "",
        f"- Candidate commit: `{r['candidate_commit']}`",
        f"- Status: **{r['status']}**"
        + ("" if r["status"] == "frozen" else
           " — not frozen; regenerate at freeze with "
           "`python3 scripts/candidate_record.py --frozen "
           "--output docs/CANDIDATE_RECORD.md`"),
        f"- Generated: {r['generated_utc']}",
        f"- Method: {r['method']}",
        "- This record does not approve publication. The candidate "
        "author cannot be its independent reviewer.",
        "",
        "## Tree inventory",
        "",
        f"- Files: {r['file_count']}",
        f"- Total bytes: {r['total_bytes']}",
        f"- Empty files: {len(r['empty_files'])}"
        + (f" ({', '.join(r['empty_files'])})" if r["empty_files"]
           else ""),
        "- Top level: " + ", ".join(
            f"{k} {v}" for k, v in r["top_level"].items()),
        "",
        "## Licence and notice files",
        "",
        "| Path | Bytes | Git blob SHA | SHA-256 |",
        "|---|---:|---|---|",
    ]
    for e in r["licence_files"]:
        lines.append(
            f"| {e['path']} | {e['size']} | `{e['blob_sha']}` | "
            f"`{e['sha256'] or 'not observed'}` |")
    lines += ["", "## Bundled release artefacts", ""]
    if r["artefacts"]:
        lines += ["| Path | Bytes | SHA-256 |", "|---|---:|---|"]
        for e in r["artefacts"]:
            lines.append(f"| {e['path']} | {e['size']} | "
                         f"`{e['sha256'] or 'not observed'}` |")
    else:
        lines.append(
            "None in the tree: no recognized jar/zip/wheel/binary/SVD artefact "
            "is bundled at this commit. Release artefacts, when "
            "built, must be hashed into the frozen record.")
    lines += ["", "## Finalise gates snapshot", "",
              "From docs/FINALISE_GATES.md at generation time; the "
              "gates document remains authoritative.", "",
              "| Gate | State |", "|---|---|"]
    for g in r["gates"]:
        lines.append(f"| {g['gate']} | {g['state']} |")
    lines += ["", "## Evidence still missing", ""]
    lines += [f"- {item}" for item in r["missing_evidence"]]
    lines += [
        "",
        "## Review instructions",
        "",
        "Review the tree at the candidate commit above, not a "
        "moving branch. Check:",
        "",
        "1. Licence accuracy: every licence/notice file above "
        "matches the code it covers; Apache-2.0 claims hold; "
        "third-party notices are complete.",
        "2. Provenance: source ledger and owner confirmation "
        "cover the snapshot content; unconfirmed items are "
        "excluded or replaced.",
        "3. Vendor boundaries: no vendor binaries, SVD files or "
        "SDK archives bundled; external tools stay external.",
        "4. Document honesty: README, RELEASE_STATUS and gates "
        "documents claim no more than the evidence supports.",
        "5. Missing evidence above is either produced or "
        "explicitly accepted by the maintainer before publication.",
        "",
        "Record the review outcome against this candidate commit. "
        "Any later commit is a new candidate and needs a "
        "regenerated record.",
        "",
    ]
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=str(
        Path(__file__).resolve().parents[1]),
        help="checkout root (default: repository root)")
    parser.add_argument("--commit", help="candidate commit or ref (resolved to exact SHA) "
                        "(default: git HEAD of the checkout)")
    parser.add_argument("--frozen", action="store_true",
                        help="inventory one immutable commit and label the record frozen")
    parser.add_argument("--output", help="write markdown here "
                        "(default: stdout)")
    parser.add_argument("--json", action="store_true",
                        help="emit the machine-readable record instead")
    args = parser.parse_args(argv)
    root = Path(args.root)
    try:
        if args.frozen or args.commit:
            commit, entries, gates_text = inventory_from_commit(
                root, args.commit or "HEAD")
            method = ("immutable Git commit tree; selected blob hashes "
                      "verified; checkout changes excluded")
        else:
            commit = commit_of(root)
            if not commit:
                raise ValueError("candidate commit unknown")
            entries = inventory_from_checkout(root)
            gates_path = root / "docs" / "FINALISE_GATES.md"
            gates_text = gates_path.read_text(encoding="utf-8") if gates_path.is_file() else ""
            method = ("provisional working-tree inventory; bytes may "
                      "differ from the recorded HEAD")
        record = build_record(
            commit, entries, parse_gates(gates_text), args.frozen,
            datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
            method)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        print("candidate record failed: " + str(exc), file=sys.stderr)
        return 2
    text = (json.dumps(record, indent=1) if args.json
            else render_markdown(record))
    if args.output:
        Path(args.output).write_text(text)
    else:
        print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
