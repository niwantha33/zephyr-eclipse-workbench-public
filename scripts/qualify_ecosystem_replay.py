# SPDX-License-Identifier: Apache-2.0
"""ECO-08C: replay explicitly captured native ecosystem evidence locally."""
import argparse
import json
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
UI = ROOT / "plugins/io.github.niwantha33.zew.ui"
TRACE = UI / "tools/rtos_analysis"
BOOTSTRAP = ("import os,sys,runpy;source=sys.argv.pop(1);"
             "sys.path.insert(0,os.path.dirname(source));"
             "runpy.run_path(source,run_name='__main__')")
MAX_OUTPUT = 32 * 1024 * 1024


def invoke(script, args, expected, cwd):
    # Mirror isolated TracePythonLaunch; do not import from the user capture
    # folder. No native tool, arbitrary user script or client is launched.
    command = [sys.executable, "-I", "-B", "-X", "utf8", "-c", BOOTSTRAP,
               str(script), *map(str, args)]
    with tempfile.TemporaryFile() as output:
        result = subprocess.run(command, cwd=cwd, stdin=subprocess.DEVNULL,
                                stdout=output, stderr=subprocess.DEVNULL,
                                timeout=90, shell=False)
        output.seek(0)
        raw = output.read(MAX_OUTPUT + 1)
    if result.returncode not in expected or len(raw) > MAX_OUTPUT:
        raise ValueError("Adapter exit or output limit did not match expectation")
    if result.returncode == 2:
        if raw:
            raise ValueError("Rejected input produced evidence output")
        return result.returncode, None
    doc = json.loads(raw.decode("utf-8"))
    if not isinstance(doc, dict):
        raise ValueError("Expected adapter JSON object")
    return result.returncode, doc


def require(condition, message):
    if not condition:
        raise ValueError(message)


def compare_perfetto(full, preview):
    require(full.get("kind") == "perfetto-handoff"
            and preview == {k: v for k, v in full.items() if k != "cycles"}
            and full.get("timing_source") == "original-ctf-not-perfetto"
            and full.get("schedulability") == "unknown",
            "Perfetto summary or evidence boundaries differ")
    known = full["evaluated_deadlines"]
    return {"status": "observed" if full["timing_status"] == "ok" and known > 0
            else "incomplete", "timing_status": full["timing_status"],
            "evaluated_deadlines": known,
            "observed_deadline_misses": full["observed_deadline_misses"],
            "artifact_sha256": full["artifact_sha256"]}


def compare_twister(full, preview, platform):
    require(full == preview and full.get("kind") == "twister-requirement-observations"
            and full.get("execution_attestation") == "none"
            and full.get("physical_hardware_qualification") == "unknown",
            "Twister preview or evidence boundaries differ")
    linked = full["links"]
    matches = sum(row["platform_hint"] == platform
                  and row["state"] == "reported-runnable-pass" for row in linked)
    unresolved = any(row["state"] != "reported-runnable-pass"
                     or row["platform_hint"] != platform for row in linked)
    return {"status": "observed" if matches and not unresolved else "incomplete",
            "matching_runnable_passes": matches, "counts": full["counts"],
            "artifact_sha256": full["artifact_sha256"]}


def compare_security(full, preview):
    require(full.get("kind") == "native-security-observations"
            and full.get("security_verdict") == "unknown"
            and full.get("review_required") is True,
            "Security evidence boundaries differ")
    rows = full["options"]
    selected = sorted(rows, key=lambda row: (
        row["current_value_comparison"] != "different",
        row["upstream_result"] != "FAIL", row["symbol"]))[:500]
    expected = dict(full, options=selected, preview_total_options=len(rows),
                    preview_omitted_options=len(rows) - len(selected))
    require(preview == expected, "Bundled security preview differs from headless evidence")
    image = full["sbom"]["images"][0]
    observed = (bool(rows) and full["status"] == "native-observations-recorded"
                and any(row["current_value_comparison"] == "matching" for row in rows)
                and image["status"] == "spdx3-build-evidence-observed")
    return {"status": "observed" if observed else "incomplete",
            "hardening_counts": full["reported_counts"], "spdx_status": image["status"],
            "configuration_sha256": full["configuration"]["sha256"],
            "hardening_sha256": full["hardening_report"]["sha256"],
            "security_verdict": "unknown"}


def wrong_hash(value):
    return ("1" if value.startswith("0") else "0") + value[1:]


def replay(args):
    # All inputs are explicit absolute paths. No native capture generation
    # or automatic discovery of other images.
    with tempfile.TemporaryDirectory(prefix="zew-eco-replay-") as folder:
        cwd = Path(folder)
        timing = ["--ctf", args.ctf, "--elf", args.elf, "--export", args.export,
                  "--design", args.design, "--thread-uuid", args.thread_uuid,
                  "--tag", args.tag, "--period-us", args.period_us,
                  "--deadline-us", args.deadline_us]
        script = TRACE / "perfetto_handoff.py"
        pin = ["--expected-elf-sha256", args.elf_sha256]
        rc, full = invoke(script, timing + pin, (0, 3), cwd)
        preview_rc, preview = invoke(script, timing + pin + ["--summary-only"], (0, 3), cwd)
        require(rc == preview_rc, "Perfetto exit state differs")
        perfetto = compare_perfetto(full, preview)
        invoke(script, timing + ["--expected-elf-sha256", wrong_hash(args.elf_sha256)],
               (2,), cwd)
        perfetto["wrong_elf_refused"] = True

        twister = {}
        for platform, pair in (("qemu", args.qemu), ("native_sim", args.native_sim)):
            command = ["--report", pair[0], "--mapping", pair[1]]
            _, headless = invoke(ROOT / "scripts/twister_evidence.py", command, (0,), cwd)
            _, bundled = invoke(TRACE / "twister_evidence.py", command + ["--pretty"], (0,), cwd)
            twister[platform] = compare_twister(headless, bundled, platform)
            invoke(TRACE / "twister_evidence.py",
                   ["--report", pair[0], "--mapping", cwd / "absent-mapping.json"], (2,), cwd)
            twister[platform]["missing_mapping_refused"] = True

        security_args = ["--build", args.build, "--hardening-report", args.hardening]
        pin = ["--expected-config-sha256", args.config_sha256]
        rc, full = invoke(ROOT / "zew.py", ["security-evidence", *security_args, *pin],
                          (0, 1), cwd)
        preview_rc, preview = invoke(UI / "scripts/security_preview.py",
                                     security_args + pin, (0, 1), cwd)
        require(rc == preview_rc, "Security exit state differs")
        security = compare_security(full, preview)
        invoke(UI / "scripts/security_preview.py", security_args +
               ["--expected-config-sha256", wrong_hash(args.config_sha256)], (2,), cwd)
        security["wrong_config_refused"] = True
    rows = [perfetto, *twister.values(), security]
    return {"schema_version": 1, "kind": "ecosystem-integrated-replay",
            "status": "replay-observations-complete" if all(r["status"] == "observed" for r in rows)
                      else "replay-incomplete",
            "perfetto": perfetto, "twister": twister, "security": security,
            "capture_authenticity": "unverified", "native_execution": "not-performed",
            "installed_desktop": "not-tested", "hardware": "not-tested",
            "ecosystem_qualification": "open"}


def main(argv=None):
    cli = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    for name in ("ctf", "elf", "export", "design", "build", "hardening"):
        cli.add_argument("--" + name, required=True, type=Path)
    for name in ("elf-sha256", "config-sha256", "thread-uuid"):
        cli.add_argument("--" + name, required=True)
    for name in ("tag", "period-us", "deadline-us"):
        cli.add_argument("--" + name, required=True, type=int)
    for name in ("qemu", "native-sim"):
        cli.add_argument("--" + name, required=True, nargs=2, type=Path,
                         metavar=("REPORT", "MAPPING"))
    args = cli.parse_args(argv)
    try:
        paths = [args.ctf, args.elf, args.export, args.design, args.build, args.hardening,
                 *args.qemu, *args.native_sim]
        require(all(path.is_absolute() for path in paths), "Absolute capture paths required")
        require(len({path.resolve(strict=True) for path in
                     (args.qemu[0], args.native_sim[0])}) == 2,
                "Separate QEMU and native_sim reports required")
        report = replay(args)
    except (OSError, ValueError, KeyError, TypeError, IndexError, RecursionError, subprocess.SubprocessError):
        print('{"status":"error","message":"Integrated replay rejected or adapter failed"}', file=sys.stderr)
        return 2
    print(json.dumps(report, sort_keys=True, indent=2))
    return 0 if report["status"] == "replay-observations-complete" else 1


if __name__ == "__main__":
    raise SystemExit(main())
