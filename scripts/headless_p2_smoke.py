#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Install successive workbench sites into a temporary COPY of Eclipse using p2.

Use only a trusted, disposable, self-contained Eclipse installation and local
sites; shared bundle pools and linked installations are not qualified. This
validates provisioning, not restart, p2 history rollback, desktop wizard,
credentials UI, notifications or hardware workflows.
"""
from pathlib import Path
import argparse
import os
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

FEATURE = 'io.github.niwantha33.zew.feature.feature.group'

def provisioning_steps(sites, restore_first=False):
    """Preflight explicit local repositories before launching the director."""
    steps = []
    for site in sites:
        jars = list((site / 'features').glob('io.github.niwantha33.zew.feature_*.jar'))
        if len(jars) != 1:
            raise ValueError(f'Expected exactly one Workbench feature jar: {site}')
        with zipfile.ZipFile(jars[0]) as archive:
            version = ET.fromstring(archive.read('feature.xml')).attrib['version']
        if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+(?:\.[A-Za-z0-9_-]+)?', version):
            raise ValueError(f'Invalid Workbench feature version: {version!r}')
        if steps and version == steps[-1][1]:
            raise ValueError('Successive sites must contain different versions')
        steps.append((site, version))
    if not steps:
        raise ValueError('At least one site is required')
    if restore_first:
        if len(steps) < 2 or steps[-1][1] == steps[0][1]:
            raise ValueError('Restore requires an earlier site and a different final version')
        steps.append(steps[0])
    return steps


def verify_installed_root(listed, version):
    # Match complete root identities, never a version prefix or log substring.
    roots = {line.strip() for line in listed.splitlines()
             if line.strip().startswith(FEATURE + '/')}
    if roots != {FEATURE + '/' + version}:
        raise RuntimeError(f'Expected only Workbench root {version}; found {sorted(roots)}')


def candidate_install_arguments(site, version, listed):
    """Select the exact candidate and remove only different Workbench roots."""
    candidate = FEATURE + '/' + version
    previous = sorted({line.strip() for line in listed.splitlines()
                       if line.strip().startswith(FEATURE + '/')
                       and line.strip() != candidate})
    arguments = ['-repository', site.resolve().as_uri(), '-installIU', candidate]
    if previous:
        arguments += ['-uninstallIU', ','.join(previous)]
    return arguments


def smoke(eclipse, java, sites, restore_first=False):
    steps = provisioning_steps(sites, restore_first)
    with tempfile.TemporaryDirectory(prefix='zew-p2-smoke-') as temporary:
        installation = Path(temporary) / 'eclipse'
        shutil.copytree(eclipse, installation, symlinks=True)
        launcher = next((installation / 'plugins').glob('org.eclipse.equinox.launcher_*.jar'))
        config = (installation / 'configuration/config.ini').read_text()
        profile = re.search(r'^eclipse.p2.profile=(.+)$', config, re.M).group(1).strip()
        common = [str(java), '-XX:-UsePerfData', '-jar', str(launcher), '-nosplash', '-consolelog',
                  '-application', 'org.eclipse.equinox.p2.director', '-destination', str(installation),
                  '-profile', profile, '-roaming']
        previous = None
        for site, version in steps:
            command = [*common, '-repository', site.resolve().as_uri(), '-installIU', FEATURE + '/' + version]
            if previous:
                command += ['-uninstallIU', FEATURE + '/' + previous]
            result = subprocess.run(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=240)
            print(result.stdout, flush=True)
            if result.returncode:
                raise RuntimeError(f'p2 provisioning failed for {version}')
            listed = subprocess.run([*common, '-listInstalledRoots'], text=True, stdout=subprocess.PIPE,
                                    stderr=subprocess.STDOUT, timeout=60, check=True).stdout
            verify_installed_root(listed, version)
            print(f'PASS headless p2: {previous or "baseline"} -> {version}', flush=True)
            previous = version
        if restore_first:
            print('PASS explicit prior-site reprovisioning (not p2 history rollback)', flush=True)
        print('Headless provisioning checks passed. Restart, desktop and private-account tests remain separate.', flush=True)

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--eclipse', required=True, type=Path)
    parser.add_argument('--java', type=Path, default=Path(os.environ.get('JAVA_HOME', '')) / 'bin/java')
    parser.add_argument('--site', action='append', type=Path, required=True)
    parser.add_argument('--restore-first', action='store_true',
                        help='Reprovision the first supplied site after the final distinct site; not p2 history rollback')
    args = parser.parse_args()
    smoke(args.eclipse.resolve(), args.java.resolve(), args.site, args.restore_first)
