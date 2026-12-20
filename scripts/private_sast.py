#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fail-closed private-development SAST; not a substitute for CodeQL qualification."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = "v1.33.1"
ASSET = "opengrep_manylinux_x86"
SHA256 = "46e8133cc490f9f50518061590ce2f6be5a08afaeda034471c0ceda4b3899808"
URL = f"https://github.com/opengrep/opengrep/releases/download/{VERSION}/{ASSET}"
SUFFIX = {"java": ".java", "python": ".py"}
# Independently authored synthetic fixtures, never executed or distributed.
POSITIVE = {
    "java": """class Positive {
      void run(java.io.ObjectInputStream in) throws Exception {
        java.security.MessageDigest.getInstance("MD5");
        javax.crypto.Cipher.getInstance("DES");
        Runtime.getRuntime().exec("example");
        in.readObject();
        javax.net.ssl.SSLContext.getInstance("SSL");
      }
    }""",
    "python": """import subprocess, pickle, yaml, requests, os
subprocess.run("example", shell=True)
eval("1")
pickle.loads(b"example")
yaml.unsafe_load("example")
requests.get("https://example.invalid", verify=False)
os.system("example")
""",
}
NEGATIVE = {
    "java": """class Negative {
      void run() throws Exception {
        java.security.MessageDigest.getInstance("SHA-256");
        javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        new ProcessBuilder("example").start();
        javax.net.ssl.SSLContext.getInstance("TLSv1.3");
      }
    }""",
    "python": """import subprocess, yaml, requests
subprocess.run(["example"], shell=False)
yaml.safe_load("example")
requests.get("https://example.invalid", verify=True)
""",
}


def tracked_sources(language):
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    paths = sorted({p for p in os.fsdecode(raw).split("\0") if p.endswith(SUFFIX[language])})
    if not paths:
        raise ValueError("No tracked source files")
    for name in paths:
        path = ROOT / name
        if path.is_symlink() or not path.is_file() or not path.resolve().is_relative_to(ROOT):
            raise ValueError("Unsafe or absent tracked source: " + name)
    return paths


def validate_report(report, targets, allowed_rules, status, cwd):
    if status not in (0, 1) or report.get("errors") != []:
        raise ValueError("Scanner failed or reported analysis errors")
    expected = {(cwd / p).resolve() for p in targets}
    scanned = report.get("paths", {}).get("scanned")
    if not isinstance(scanned, list) or {(cwd / p).resolve() for p in scanned} != expected:
        raise ValueError("Scanner coverage differs from explicit target inventory")
    findings = report.get("results")
    if not isinstance(findings, list) or bool(findings) != (status == 1):
        raise ValueError("Missing or inconsistent findings")
    for item in findings:
        if item["check_id"] not in allowed_rules or (cwd / item["path"]).resolve() not in expected:
            raise ValueError("Unexpected finding rule or path")
    return findings


def scan(binary, config, targets, allowed_rules, cwd):
    command = [str(binary), "scan", "--config", str(config), "--json", "--strict",
               "--error", "--disable-nosem", "--no-rewrite-rule-ids",
               "--no-git-ignore", "--max-target-bytes", "0", "--", *targets]
    result = subprocess.run(command, cwd=cwd, capture_output=True, text=True,
                            encoding="utf-8", timeout=1200)
    try:
        report = json.loads(result.stdout)
        return validate_report(report, targets, allowed_rules, result.returncode, cwd)
    except (ValueError, KeyError, TypeError) as exc:
        # Never dump source snippets or raw scanner output into the CI log.
        raise RuntimeError(f"Opengrep evidence rejected (exit {result.returncode}): {exc}") from None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("language", choices=SUFFIX)
    args = parser.parse_args()
    lang = args.language
    config = ROOT / "scripts" / "security" / (lang + "-rules.json")
    allowed = {r["id"] for r in json.loads(config.read_text(encoding="utf-8"))["rules"]}
    if not allowed:
        raise ValueError("No security rules")
    targets = tracked_sources(lang)
    with tempfile.TemporaryDirectory(prefix="zew-sast-") as tmp:
        work = Path(tmp)
        binary = work / "opengrep"
        subprocess.run(["curl", "--fail", "--silent", "--show-error", "--location",
                        "--retry", "3", "--max-time", "180", "-o", str(binary), URL], check=True)
        if hashlib.sha256(binary.read_bytes()).hexdigest() != SHA256:
            raise ValueError("Pinned scanner digest mismatch")
        binary.chmod(0o700)
        positive = "Positive" + SUFFIX[lang]
        negative = "Negative" + SUFFIX[lang]
        (work / positive).write_text(POSITIVE[lang], encoding="utf-8")
        (work / negative).write_text(NEGATIVE[lang], encoding="utf-8")
        positive_results = scan(binary, config, [positive], allowed, work)
        if {r["check_id"] for r in positive_results} != allowed:
            raise ValueError("Positive fixture did not exercise every security rule")
        if scan(binary, config, [negative], allowed, work):
            raise ValueError("Negative fixture produced unexpected findings")
        findings = scan(binary, config, targets, allowed, ROOT)
    # No source excerpts, matched secrets, or network/SARIF upload.
    for item in findings:
        print(json.dumps({"rule": item["check_id"], "path": item["path"],
                          "line": item["start"]["line"]}, ensure_ascii=True))
    message = (f"Private Opengrep {VERSION}: {lang}; {len(targets)} tracked files, "
               f"{len(allowed)} tested rules, {len(findings)} findings. "
               "Not CodeQL; no CodeQL extraction telemetry or equivalent coverage claimed.")
    print(message)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
            summary.write(message + "\n")
    return int(bool(findings))


if __name__ == "__main__":
    raise SystemExit(main())
