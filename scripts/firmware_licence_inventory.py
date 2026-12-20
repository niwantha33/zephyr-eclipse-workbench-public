# SPDX-License-Identifier: Apache-2.0
"""P06 CI observations from the pinned real Zephyr firmware matrix.

Never infer linked-source coverage, permission, or licence compatibility.
No network, module update, firmware modification, or raw SPDX publication.
"""
import hashlib
import json
from pathlib import Path
import re
import subprocess

MAX_ARTIFACT = 128 * 1024 * 1024
MAX_SOURCES = 20000
MAX_SOURCE = 16 * 1024 * 1024
HEADER_LIMIT = 16384
SHA = re.compile(r"[a-f0-9]{40}\Z")
MARKER = re.compile(r"SPDX-License-Identifier:\s*([A-Za-z0-9.+() -]{1,200})")


def digest(path, limit=MAX_ARTIFACT):
    if not path.is_file() or path.stat().st_size > limit:
        raise ValueError("Missing or oversized evidence file")
    h = hashlib.sha256()
    total = 0
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            total += len(chunk)
            if total > limit:
                raise ValueError("Evidence exceeds size bound")
            h.update(chunk)
    return h.hexdigest()


def command(args, cwd, env, timeout=60):
    try:
        result = subprocess.run([str(a) for a in args], cwd=cwd, env=env,
                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, encoding="utf-8",
                                errors="replace", timeout=timeout)
    except (OSError, subprocess.TimeoutExpired):
        return None
    return result.stdout if result.returncode == 0 else None


def project_revisions(python, git, workspace, env):
    raw = command([python, "-m", "west", "list", "-f", "{name}\t{path}\t{revision}"],
                  workspace, env)
    if raw is None or not raw.strip() or len(raw) > 2 * 1024 * 1024:
        return {"status": "west-list-not-observed", "projects": []}
    projects = []
    seen = set()
    for line in raw.splitlines():
        parts = line.split("\t")
        if len(parts) != 3:
            raise ValueError("Malformed west project list")
        name, relative, revision = parts
        path = (workspace / relative).resolve()
        if not path.is_relative_to(workspace) or name in seen or len(projects) >= 2000:
            raise ValueError("Unsafe or duplicate west project")
        seen.add(name)
        head = None
        if (path / ".git").exists():
            head = command([git, "-C", path, "rev-parse", "HEAD"], workspace, env)
        head = head.strip() if head else None
        if head and not SHA.fullmatch(head):
            raise ValueError("Invalid module revision evidence")
        # Restrict the inventory to immediate upstream notice files; nested
        # notices and embedded dependencies need separate review.
        notices = []
        if head:
            for item in sorted(path.iterdir()):
                if item.is_file() and not item.is_symlink() and item.name.lower().startswith(
                        ("license", "licence", "copying", "notice", "copyright")):
                    notices.append({"path": item.name, "sha256": digest(item, MAX_SOURCE)})
        projects.append({"name": name, "path": path.relative_to(workspace).as_posix(),
                         "manifest_revision": revision, "observed_head": head,
                         "root_notice_files": notices,
                         "review": "pending" if head else "checkout-not-observed"})
    # Freeze may fail because the managed workspace deliberately fetches
    # selected board dependencies only. Never label a partial list frozen.
    frozen = command([python, "-m", "west", "manifest", "--freeze"], workspace, env)
    return {"status": "observed-project-list", "projects": projects,
            "frozen_manifest_sha256": hashlib.sha256(frozen.encode("utf-8")).hexdigest() if frozen else None,
            "freeze_status": "observed" if frozen else "not-observed"}


def source_inventory(database, roots):
    if database.stat().st_size > MAX_ARTIFACT:
        raise ValueError("Compile database too large")
    rows = json.loads(database.read_text(encoding="utf-8"))
    if not isinstance(rows, list) or not rows or len(rows) > MAX_SOURCES:
        raise ValueError("Invalid compile database")
    observed = {}
    unresolved = 0
    for row in rows:
        if not isinstance(row, dict) or not isinstance(row.get("file"), str) or not isinstance(row.get("directory"), str):
            raise ValueError("Invalid compile source row")
        path = (Path(row["directory"]) / row["file"]).resolve()
        owner = next(((name, root) for name, root in roots if path.is_relative_to(root)), None)
        if not owner or not path.is_file():
            unresolved += 1
            continue
        name, root = owner
        key = name, path.relative_to(root).as_posix()
        if key in observed:
            continue
        if path.stat().st_size > MAX_SOURCE:
            unresolved += 1
            continue
        with path.open("rb") as stream:
            header = stream.read(HEADER_LIMIT).decode("utf-8", errors="replace")
        markers = sorted({m.group(1).strip() for m in MARKER.finditer(header)})
        observed[key] = {"root": name, "path": key[1], "sha256": digest(path, MAX_SOURCE),
                         "observed_spdx_markers": markers,
                         "review": "marker-observed-review-pending" if markers else "no-header-marker-observed"}
    return {"compile_rows": len(rows), "unique_observed_sources": len(observed),
            "unresolved_rows": unresolved, "sources": list(observed.values()),
            "claim": "compile database inputs only; not header closure or final ELF contribution"}


def bounded_tail(value, limit=4096):
    """Retain the diagnostic tail, where west reports the actual failure."""
    if isinstance(value, bytes):
        value = value.decode("utf-8", errors="replace")
    text = "" if value is None else str(value)
    return text[-limit:], len(text) > limit


def command_diagnostic(status, returncode, stdout, stderr):
    out, out_truncated = bounded_tail(stdout)
    err, err_truncated = bounded_tail(stderr)
    return {"status": status, "returncode": returncode,
            "stdout": out, "stderr": err,
            "stdout_truncated": out_truncated,
            "stderr_truncated": err_truncated}


def spdx_preconditions(build):
    """Observe upstream west spdx inputs without retaining absolute paths.

    Pinned Zephyr 4.4 zspdx needs the CMake codemodel reply and opens the
    KERNEL_META_PATH file, which is only created when
    CONFIG_BUILD_OUTPUT_META=y (default off; CMake deletes the meta file
    otherwise). Recording these booleans makes a documents=[] report
    self-explaining instead of an unexplained incomplete status.
    """
    build = Path(build)
    config = build / "zephyr/.config"
    meta_enabled = False
    try:
        if config.is_file() and config.stat().st_size <= MAX_ARTIFACT:
            meta_enabled = "CONFIG_BUILD_OUTPUT_META=y" in config.read_text(
                encoding="utf-8", errors="replace").splitlines()
    except OSError:
        meta_enabled = False
    meta_present = False
    cache = build / "CMakeCache.txt"
    try:
        if cache.is_file() and cache.stat().st_size <= MAX_ARTIFACT:
            for line in cache.read_text(encoding="utf-8", errors="replace").splitlines():
                if line.startswith("KERNEL_META_PATH:"):
                    value = line.partition("=")[2].strip()
                    if value:
                        candidate = Path(value)
                        if not candidate.is_absolute():
                            candidate = build / candidate
                        meta_present = candidate.is_file()
                    break
    except OSError:
        meta_present = False
    reply = build / ".cmake/api/v1/reply"
    try:
        reply_present = reply.is_dir() and any(
            item.is_file() and item.name.startswith("index")
            for item in reply.iterdir())
    except OSError:
        reply_present = False
    return {"config_build_output_meta": meta_enabled,
            "kernel_meta_file_present": meta_present,
            "codemodel_reply_index_present": reply_present}


def spdx_summary(output, status):
    names = ("app.spdx", "zephyr.spdx", "build.spdx", "modules-deps.spdx", "sdk.spdx")
    docs = []
    for name in names:
        path = output / name
        if not path.is_file():
            continue
        if path.stat().st_size > MAX_ARTIFACT:
            raise ValueError("Upstream SPDX document exceeds evidence bound")
        versions = set()
        licence_rows = unknown_rows = 0
        with path.open(encoding="utf-8", errors="replace") as stream:
            for line in stream:
                if line.startswith("SPDXVersion:"):
                    versions.add(line.partition(":")[2].strip())
                if line.startswith(("LicenseConcluded:", "LicenseInfoInFile:", "PackageLicenseConcluded:", "PackageLicenseDeclared:")):
                    licence_rows += 1
                    unknown_rows += line.partition(":")[2].strip() in ("NONE", "NOASSERTION")
        docs.append({"name": name, "sha256": digest(path), "bytes": path.stat().st_size,
                     "versions": sorted(versions), "licence_rows": licence_rows,
                     "unknown_licence_rows": unknown_rows})
    required = set(names[:4])
    complete = required <= {d["name"] for d in docs if d["versions"] == ["SPDX-2.3"]}
    succeeded = status is True or (isinstance(status, dict)
                                   and status.get("status") == "exit-0")
    return {"status": "observed-upstream-spdx-2.3" if succeeded and complete else "incomplete-or-not-observed",
            "documents": docs, "raw_documents_retained_in_artifact": False,
            "schema_validated": False, "command_diagnostic": status}


def collect(python, git, workspace, sdk, app, build, env, evidence):
    # Keep the managed ASCII build alias for upstream tools on Windows.
    tool_build = Path(build)
    workspace, sdk, app, build = (Path(p).resolve() for p in (workspace, sdk, app, build))
    paths = ("zephyr/.config", "compile_commands.json", "zephyr/zephyr.map", "zephyr/zephyr.elf")
    before = {name: digest(build / name) for name in paths}
    if any(evidence["digests"].get(name) != sha for name, sha in before.items()):
        raise ValueError("P06 artifact identity differs from qualified firmware evidence")
    manifest = workspace / "zephyr/west.yml"
    modules = project_revisions(python, git, workspace, env)
    modules["west_yml_sha256"] = digest(manifest, MAX_SOURCE)
    source = source_inventory(build / "compile_commands.json",
                              [("build", build), ("application", app),
                               ("workspace", workspace), ("sdk", sdk)])
    # Generator output is inspected only in the disposable CI build root;
    # avoid uploading upstream raw notices and absolute build paths.
    output = tool_build / "p06-upstream-spdx"
    if output.exists():
        raise ValueError("Refusing to reuse stale SPDX output")
    preconditions = spdx_preconditions(tool_build)
    try:
        result = subprocess.run([str(python), "-m", "west", "spdx", "-d", str(tool_build),
                                 "--spdx-version", "2.3", "--spdx-dir", str(output)],
                                cwd=workspace, env=env, stdin=subprocess.DEVNULL,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                encoding="utf-8", errors="replace", timeout=180)
        status = command_diagnostic(
            "exit-0" if result.returncode == 0 else "nonzero-exit",
            result.returncode, result.stdout, result.stderr)
    except subprocess.TimeoutExpired as error:
        status = command_diagnostic("timeout", None, error.stdout, error.stderr)
    except OSError as error:
        status = command_diagnostic("launch-error", None, "", str(error))
    spdx = spdx_summary(output, status)
    spdx["preconditions"] = preconditions
    if before != {name: digest(build / name) for name in paths}:
        raise ValueError("Audit changed qualified build artifact identity")
    return {"schema": 1, "qualified_artifact_sha256": before,
            "modules": modules, "compile_source_inventory": source,
            "upstream_spdx": spdx, "licence_review": "pending",
            "redistribution_approved": False,
            "limitations": ["Not a complete frozen manifest if freeze fails or projects are absent",
                            "Root notices and SPDX markers are observations, not verified licence grants",
                            "No transitive header, nested archive, link-contribution or blob closure",
                            "No SPDX conformance or hardware verification; no release approval"]}
