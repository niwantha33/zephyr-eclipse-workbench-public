# SPDX-License-Identifier: Apache-2.0
"""Local native Windows qualification using a NEW checksum-pinned Eclipse.

No existing Eclipse installation is accepted. Only the explicit CDT
bootstrap uses remote repositories; no project, SDK or hardware is touched.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import subprocess
import tempfile
import zipfile

if __package__:
    from .site_tree_digest import digest_site
    from .windows_p2_install_smoke import smoke, history_checkpoint, root_set, FEATURE
    from .headless_p2_smoke import provisioning_steps
else:
    from site_tree_digest import digest_site
    from windows_p2_install_smoke import smoke, history_checkpoint, root_set, FEATURE
    from headless_p2_smoke import provisioning_steps

PIN = "6d1599cde7e84608276c15ea7f45c72ba7b1bdadbd92c4873770f7282eb1b2e38408ee57836471d6f6a8e88113a59aae054e40c4beea618bfdc967882bfe1852"
CDT_REPOSITORIES = (
    "https://download.eclipse.org/eclipse/updates/4.41/R-4.41-202608281142/,"
    "https://download.eclipse.org/tools/cdt/releases/12.6/cdt-12.6.0/,"
    "https://download.eclipse.org/releases/2026-09/202609091000/"
)
CDT = ("org.eclipse.cdt.core,org.eclipse.cdt.ui,org.eclipse.cdt.debug.core,"
       "org.eclipse.cdt.dsf.gdb,org.eclipse.cdt.dsf.gdb.ui,org.eclipse.cdt.cmake.ui,"
       "org.eclipse.cdt.build.gcc.core")


def extract_pinned(archive, destination):
    with archive.open("rb") as stream:
        if hashlib.file_digest(stream, "sha512").hexdigest() != PIN:
            raise ValueError("Eclipse archive does not match pinned Windows x64 SHA-512")
        stream.seek(0)
        with zipfile.ZipFile(stream) as source:
            source.extractall(destination)


def qualify(archive, java, site, expected_digest, parent, previous_site=None,
            previous_digest=None, allow_network=False):
    if not allow_network:
        raise ValueError("Explicit --allow-network is required for CDT bootstrap")
    if any(parent.resolve().is_relative_to(p.resolve()) for p in
           ([site] if previous_site is None else [site, previous_site])):
        raise ValueError("Scratch parent must be outside both p2 sites")
    if not java.is_file() or not parent.is_dir():
        raise ValueError("Select an existing JDK java executable and scratch parent")
    # Refuse ambient JVM option injection into the isolated director.
    for key in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"):
        if os.environ.get(key):
            raise ValueError("Clear ambient JVM options before qualification: " + key)
    version = subprocess.run([str(java), "-version"], capture_output=True,
                             text=True, timeout=15, check=True)
    if not re.search(r'version "(?:2[1-9]|[3-9][0-9])(?:[."]|$)', version.stderr):
        raise ValueError("Select JDK 21 or newer")
    sites = [site] if previous_site is None else [previous_site, site]
    steps = provisioning_steps(sites)
    if previous_site is not None:
        def version_key(value):
            parts = value.split(".", 3)
            return (*map(int, parts[:3]), parts[3] if len(parts) == 4 else "")
        if version_key(steps[0][1]) >= version_key(steps[-1][1]):
            raise ValueError("Previous site must be older than candidate")
    if digest_site(site) != expected_digest:
        raise ValueError("Candidate site digest mismatch")
    if (previous_site is None) != (previous_digest is None):
        raise ValueError("Supply both previous site and previous digest, or neither")
    if previous_site is not None and digest_site(previous_site) != previous_digest:
        raise ValueError("Previous site digest mismatch")
    # The qualification owns this new directory; never copy an installed
    # Eclipse whose profile might point to an existing/shared bundle pool.
    scratch = Path(tempfile.mkdtemp(prefix="zew-p2-qualify-", dir=parent))
    print("Disposable qualification directory:", scratch, flush=True)
    receipt = {"schema": 1, "status": "incomplete",
               "candidate_site_sha256": expected_digest,
               "previous_site_sha256": previous_digest,
               "eclipse_archive_sha512": PIN,
               "desktop_restart": "not-tested", "release_approval": False}
    try:
        extract_pinned(archive, scratch)
        eclipse = scratch / "eclipse"
        home = scratch / "home"
        home.mkdir()
        launchers = list((eclipse / "plugins").glob("org.eclipse.equinox.launcher_*.jar"))
        if len(launchers) != 1:
            raise ValueError("Expected one fresh Eclipse launcher")
        history_checkpoint(eclipse, "SDKProfile")
        config = (eclipse / "configuration/config.ini").read_text(encoding="utf-8")
        if re.findall(r"(?m)^eclipse.p2.profile=([^\r\n]+)$", config) != ["SDKProfile"]:
            raise ValueError("Expected pinned SDKProfile")
        if re.findall(r"(?m)^eclipse.p2.data.area=([^\r\n]+)$", config) != ["@config.dir/../p2"]:
            raise ValueError("Expected self-contained local p2 data area")
        environment = dict(os.environ, HOME=str(home), USERPROFILE=str(home))
        common = [str(java), "-Duser.home=" + str(home), "-jar", str(launchers[0]),
                  "-nosplash", "-application", "org.eclipse.equinox.p2.director",
                  "-destination", str(eclipse), "-profile", "SDKProfile", "-roaming"]
        subprocess.run([*common, "-repository", CDT_REPOSITORIES, "-installIU", CDT],
                       cwd=scratch, env=environment, check=True, timeout=900)
        roots = subprocess.run([*common, "-listInstalledRoots"], cwd=scratch,
                               env=environment, check=True, timeout=60,
                               capture_output=True, text=True, encoding="utf-8").stdout
        observed = root_set(roots)
        if not set(CDT.split(",")).issubset({x.split("/")[0] for x in observed}):
            raise RuntimeError("CDT root baseline incomplete")
        if any(x.startswith(FEATURE + "/") for x in observed):
            raise RuntimeError("Fresh CDT baseline unexpectedly includes Workbench")
        receipt["p2"] = smoke(eclipse, java, site, recovery=True,
                              previous_site=previous_site, history_rollback=True,
                              evidence=scratch / "p2-stages.json", sandbox=scratch)
        if digest_site(site) != expected_digest or (previous_site is not None and
                digest_site(previous_site) != previous_digest):
            raise RuntimeError("Input p2 site changed during qualification")
        receipt["status"] = "headless-passed"
    finally:
        with (scratch / "qualification.json").open("x", encoding="utf-8") as stream:
            json.dump(receipt, stream, indent=2, sort_keys=True)
    return scratch


def main():
    if platform.system() != "Windows" or platform.machine().lower() not in ("amd64", "x86_64"):
        raise SystemExit("Native Windows x64 required")
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("archive", "java", "site", "parent"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--site-sha256", required=True)
    parser.add_argument("--previous-site", type=Path)
    parser.add_argument("--previous-sha256")
    parser.add_argument("--allow-network", action="store_true")
    args = parser.parse_args()
    scratch = qualify(args.archive.resolve(), args.java.resolve(), args.site.resolve(),
                      args.site_sha256, args.parent.resolve(),
                      args.previous_site.resolve() if args.previous_site else None,
                      args.previous_sha256, args.allow_network)
    print("PASS headless installation/recovery; desktop restart remains untested")
    print("Receipt:", scratch / "qualification.json")


if __name__ == "__main__":
    main()
