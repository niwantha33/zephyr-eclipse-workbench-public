# SPDX-License-Identifier: Apache-2.0
"""Associate upstream hardenconfig JSON with existing SPDX image evidence."""
from __future__ import annotations

import json
from pathlib import Path
import re

from .collector import InputError, MAX_CONFIG_BYTES, _regular
from .spdx import _pairs, _read, inspect_build

MAX_REPORT = 8 * 1024 * 1024
MAX_OPTIONS = 20000
NAME = re.compile(r"[A-Za-z0-9_]{1,160}")
PROFILE = re.compile(r"[A-Za-z0-9_.-]{1,80}")
SHA = re.compile(r"[0-9a-f]{64}")
ASSIGNMENT = re.compile(r"CONFIG_([A-Za-z0-9_]+)=(.*)")
UNSET = re.compile(r"# CONFIG_([A-Za-z0-9_]+) is not set")


def _constant(_):
    raise InputError("Invalid hardening JSON constant")


def _report(raw):
    try:
        doc = json.loads(raw.decode("utf-8"), object_pairs_hook=_pairs,
                         parse_constant=_constant)
    except (ValueError, UnicodeError, RecursionError) as error:
        raise InputError("Invalid native hardening JSON") from error
    if not isinstance(doc, dict):
        raise InputError("Expected native hardening report object")
    profile, count, rows = doc.get("profile"), doc.get("fail_count"), doc.get("options")
    if (not isinstance(profile, str) or not PROFILE.fullmatch(profile)
            or type(count) is not int or count < 0
            or not isinstance(rows, list) or len(rows) > MAX_OPTIONS):
        raise InputError("Invalid native hardening report fields")
    return profile, count, rows


def _config(raw):
    try:
        lines = raw.decode("utf-8").splitlines()
    except UnicodeError as error:
        raise InputError("Invalid generated configuration encoding") from error
    result = {}
    for line in lines:
        match = ASSIGNMENT.fullmatch(line)
        unset = UNSET.fullmatch(line)
        if not (match or unset):
            continue
        name = (match or unset).group(1)
        if name in result:
            raise InputError("Duplicate generated configuration assignment")
        result[name] = match.group(2) if match else "n"
    return result


def _compare(current, observed):
    # Do not infer absent symbols or decode Kconfig strings/numeric spelling.
    # Compare only unambiguous boolean/tristate and exact integer spellings.
    if current is None or observed is None:
        return "unknown"
    safe = re.compile(r"(?:[ymn]|-?[0-9]{1,30}|0[xX][0-9a-fA-F]{1,30})")
    if not safe.fullmatch(current) or not safe.fullmatch(observed):
        return "unknown"
    return "matching" if current == observed else "different"


def inspect_security(build: Path, report: Path, expected_config_sha256: str) -> dict:
    """Read one explicit image. Declared capture identity is not attestation."""
    if not isinstance(expected_config_sha256, str) or not SHA.fullmatch(expected_config_sha256):
        raise InputError("Expected lowercase capture configuration SHA-256")
    if build.is_symlink() or not build.is_dir():
        raise InputError("Expected existing non-symlink image directory")
    build = build.resolve(strict=True)
    config = _regular(build, "zephyr/.config")
    if config is None:
        raise InputError("Generated image configuration is missing")
    raw, cfg_id = _read(config, MAX_CONFIG_BYTES)
    if cfg_id["sha256"] != expected_config_sha256:
        raise InputError("Selected configuration differs from declared hardening capture")
    if report.is_symlink() or not report.is_file():
        raise InputError("Expected regular local hardening JSON")
    if report.resolve() == config.resolve():
        raise InputError("Configuration and report must be distinct")
    report_raw, report_id = _read(report, MAX_REPORT)
    profile, declared_count, options = _report(report_raw)
    values = _config(raw)
    observations = []
    seen = set()
    for item in options:
        if not isinstance(item, dict):
            raise InputError("Invalid native hardening option")
        name, state, current = item.get("name"), item.get("result"), item.get("current")
        visible, origin = item.get("visible"), item.get("origin")
        if (not isinstance(name, str) or not NAME.fullmatch(name) or name in seen
                or not isinstance(state, str) or state not in ("PASS", "FAIL", "NA")
                or type(visible) is not bool or origin not in ("database", "marker")
                or (current is not None and (not isinstance(current, str) or len(current) > 4096))):
            raise InputError("Invalid or duplicate hardening option")
        seen.add(name)
        comparison = _compare(current, values.get(name))
        observations.append({"symbol": "CONFIG_" + name, "upstream_result": state,
                             "visible": visible, "origin": origin,
                             "current_value_comparison": comparison})
    counts = {key: sum(r["upstream_result"] == key for r in observations)
              for key in ("PASS", "FAIL", "NA")}
    if counts["FAIL"] != declared_count:
        raise InputError("Native hardening failure count is inconsistent")
    sbom = inspect_build(build)
    image = sbom["images"][0]
    provenance = image["metadata_config"]["provenance"]
    if (provenance is None or provenance["sha256"] != cfg_id["sha256"]
            or _read(config, MAX_CONFIG_BYTES)[1] != cfg_id
            or _read(report, MAX_REPORT)[1] != report_id):
        raise InputError("Evidence changed during collection")
    different = any(r["current_value_comparison"] == "different" for r in observations)
    return {
        "schema_version": 1,
        "kind": "native-security-observations",
        "status": "configuration-values-differ" if different else
                  "native-observations-recorded",
        "configuration": cfg_id, "hardening_report": report_id,
        "configuration_identity": "matches-user-declared-hash-not-capture-attestation",
        "hardening_profile": profile, "reported_counts": counts,
        "options": sorted(observations, key=lambda r: r["symbol"]),
        "sbom": sbom,
        "security_verdict": "unknown",
        "review_required": True,
        "limitations": [
            "Upstream results are reported, not re-evaluated; no PASS is independently verified.",
            "Only selected generated values are compared; absent or unsupported values remain unknown.",
            "Report and SBOM provenance do not bind them to the current ELF or a flashed target.",
            "No source paths, current values, rationale, references or recommendations are copied.",
            "No compliance, vulnerability applicability, VEX or security certification conclusion.",
        ],
    }
