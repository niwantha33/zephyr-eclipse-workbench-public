#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify fresh p2 provisioning and optional recovery on a disposable Windows Eclipse/CDT install.

Only use a newly extracted, disposable Eclipse with no shared bundle pool.
The caller provisions pinned CDT prerequisites before this test. No desktop
wizard, UI restart, workspace migration or physical target is exercised.
"""
import argparse
import json
from pathlib import Path
import os
import re
import subprocess

if __package__:
    from .headless_p2_smoke import FEATURE, provisioning_steps, verify_installed_root
else:
    from headless_p2_smoke import FEATURE, provisioning_steps, verify_installed_root


def root_set(listed):
    """Only complete p2 IU/version lines, not incidental director log messages."""
    return {line.strip() for line in listed.splitlines()
            if re.fullmatch(r'[A-Za-z0-9_.-]+/[0-9]+\.[0-9]+\.[0-9]+(?:\.[A-Za-z0-9_-]+)?',
                            line.strip())}


def history_checkpoint(eclipse, profile):
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", profile) or profile in (".", ".."):
        raise ValueError("Unsupported local p2 profile identity")
    directory = eclipse / "p2/org.eclipse.equinox.p2.engine/profileRegistry" / (profile + ".profile")
    for path in (directory, *directory.parents):
        if path == eclipse:
            break
        if path.is_symlink() or getattr(path, "is_junction", lambda: False)():
            raise ValueError("Shared or linked p2 history is not qualified")
    if not directory.is_dir() or not directory.resolve().is_relative_to(eclipse.resolve()):
        raise ValueError("Local p2 profile history unavailable")
    timestamps = []
    for path in directory.iterdir():
        match = re.fullmatch(r"([0-9]{1,19})\.profile(?:\.gz)?", path.name)
        if match:
            if path.is_symlink() or not path.is_file():
                raise ValueError("Invalid p2 profile snapshot")
            timestamps.append(int(match.group(1)))
    if not timestamps:
        raise ValueError("No local p2 profile checkpoint found")
    return str(max(timestamps))


def smoke(eclipse, java, site, *, recovery=False, previous_site=None, evidence=None,
          history_rollback=False, sandbox=None):
    if history_rollback and not recovery:
        raise ValueError("History rollback requires recovery mode")
    if previous_site is not None and not recovery:
        raise ValueError('Previous-site qualification requires recovery mode')
    if evidence is not None and not recovery:
        raise ValueError('Recovery evidence requires recovery mode')
    if evidence is not None and (evidence.exists() or evidence.is_symlink()
                                 or not evidence.parent.is_dir()
                                 or evidence.resolve().is_relative_to(eclipse.resolve())
                                 or evidence.resolve().is_relative_to(site.resolve())
                                 or (previous_site is not None
                                     and evidence.resolve().is_relative_to(previous_site.resolve()))):
        raise ValueError('Evidence must be a new file outside installations and sites')
    sites = [site.resolve()] if previous_site is None else [previous_site.resolve(), site.resolve()]
    steps = provisioning_steps(sites)
    (_, version) = steps[-1]
    if previous_site is not None:
        def version_key(value):
            parts = value.split('.', 3)
            return (*map(int, parts[:3]), parts[3] if len(parts) == 4 else '')
        if version_key(steps[0][1]) >= version_key(version):
            raise ValueError('Previous site must have an older Workbench version')
    report = {'schema': 1, 'status': 'incomplete', 'candidate_version': version,
              'previous_version': steps[0][1] if previous_site is not None else None,
              'stages': [], 'physical_hardware': 'not-tested',
              'desktop_restart': 'not-tested', 'p2_history_rollback': 'not-tested',
              'cross_version': 'not-tested'} 
    launchers = list((eclipse / 'plugins').glob('org.eclipse.equinox.launcher_*.jar'))
    if len(launchers) != 1:
        raise ValueError('Expected one Eclipse launcher in the disposable installation')
    config = (eclipse / 'configuration/config.ini').read_text(encoding='utf-8')
    profiles = re.findall(r'^eclipse.p2.profile=([^\r\n]+)$', config, re.M)
    if len(profiles) != 1 or not profiles[0].strip():
        raise ValueError('Expected exactly one Eclipse p2 profile')
    common = [str(java.resolve())]
    environment = None
    if sandbox is not None:
        common += ['-Duser.home=' + str(sandbox / 'home')]
        environment = dict(os.environ, HOME=str(sandbox / 'home'),
                           USERPROFILE=str(sandbox / 'home'))
    common += ['-jar', str(launchers[0].resolve()), '-nosplash',
              '-consolelog', '-application', 'org.eclipse.equinox.p2.director',
              '-destination', str(eclipse.resolve()), '-profile', profiles[0].strip(),
              '-roaming']

    def roots():
        return subprocess.run([*common, '-listInstalledRoots'], check=True,
                              text=True, encoding='utf-8', errors='replace',
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              timeout=60, env=environment, cwd=sandbox).stdout

    def director(arguments):
        result = subprocess.run([*common, *arguments], text=True, encoding='utf-8',
                                errors='replace', stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, timeout=240, env=environment, cwd=sandbox)
        print(result.stdout, flush=True)
        result.check_returncode()

    def verify_stage(label, expected_version, baseline):
        # Separate JVM queries verify persisted p2 state, not install logs.
        for _ in range(2):
            listed = roots()
            if expected_version is None:
                if any(line.strip().startswith(FEATURE + '/') for line in listed.splitlines()):
                    raise RuntimeError('Workbench root remains after uninstall')
            else:
                verify_installed_root(listed, expected_version)
            if recovery and root_set(listed) - {root for root in root_set(listed)
                                                if root.startswith(FEATURE + '/')} != baseline:
                raise RuntimeError('Unrelated Eclipse/CDT roots changed during ' + label)
        report['stages'].append({'stage': label, 'version': expected_version,
                                 'root_checks': 2})

    try:
        listed = roots()
        if any(line.strip().startswith(FEATURE + '/') for line in listed.splitlines()):
            raise RuntimeError('Fresh install qualification requires no existing Workbench root')
        baseline = root_set(listed)
        if recovery and not baseline:
            raise RuntimeError('Cannot establish unrelated Eclipse/CDT root baseline')
        checkpoint = history_checkpoint(eclipse, profiles[0].strip()) if history_rollback else None
        for current_site, current_version in steps:
            candidate = FEATURE + '/' + current_version
            arguments = ['-repository', current_site.as_uri(), '-installIU', candidate]
            if current_site != steps[0][0]:
                arguments += ['-uninstallIU', FEATURE + '/' + steps[0][1]]
            director(arguments)
            label = 'fresh-install' if current_site == steps[0][0] else 'upgrade'
            verify_stage(label, current_version, baseline)
            print(f'PASS {label}: {candidate}', flush=True)
            if history_rollback and previous_site is not None and label == 'fresh-install':
                checkpoint = history_checkpoint(eclipse, profiles[0].strip())

        if recovery:
            candidate = FEATURE + '/' + version
            if history_rollback:
                # Revert to the exact saved profile state, not a reinstall
                # from an older repository. Verify the saved root set twice.
                if int(history_checkpoint(eclipse, profiles[0].strip())) <= int(checkpoint):
                    raise RuntimeError("No newer p2 profile state after installation")
                prior = steps[0][1] if previous_site is not None else None
                repositories = ','.join(p.as_uri() for p in sites)
                director(['-repository', repositories, '-revert', checkpoint])
                verify_stage('history-rollback', prior, baseline)
                report['p2_history_rollback'] = 'passed'
                report['rollback_checkpoint'] = checkpoint
                arguments = ['-repository', site.resolve().as_uri(), '-installIU', candidate]
                if prior is not None:
                    arguments += ['-uninstallIU', FEATURE + '/' + prior]
                director(arguments)
                verify_stage('candidate-after-history-rollback', version, baseline)
            director(['-uninstallIU', candidate])
            verify_stage('uninstall', None, baseline)
            director(['-repository', site.resolve().as_uri(), '-installIU', candidate])
            verify_stage('reinstall', version, baseline)
            if previous_site is not None:
                prior_version = steps[0][1]
                director(['-repository', previous_site.resolve().as_uri(), '-installIU',
                          FEATURE + '/' + prior_version, '-uninstallIU', candidate])
                verify_stage('prior-site-restore', prior_version, baseline)
                director(['-repository', site.resolve().as_uri(), '-installIU', candidate,
                          '-uninstallIU', FEATURE + '/' + prior_version])
                verify_stage('candidate-restored', version, baseline)
                report['cross_version'] = 'upgrade-and-explicit-prior-site-reprovisioning'
            print('PASS Windows p2 recovery; desktop restart remains untested', flush=True)
        report['status'] = 'passed'
    finally:
        if evidence is not None:
            with evidence.open('x', encoding='utf-8') as stream:
                json.dump(report, stream, indent=2, sort_keys=True)
    return report


if __name__ == '__main__':
    import platform
    if platform.system() != 'Windows' or platform.machine().lower() not in ('amd64', 'x86_64'):
        raise SystemExit('This qualification entrypoint requires native Windows x64')
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--eclipse', required=True, type=Path)
    parser.add_argument('--java', required=True, type=Path)
    parser.add_argument('--site', required=True, type=Path)
    parser.add_argument('--recovery', action='store_true',
                        help='Uninstall and reinstall the exact candidate in the disposable Eclipse')
    parser.add_argument('--history-rollback', action='store_true',
                        help='Exercise real p2 director revert to saved local profile state')
    parser.add_argument('--previous-site', type=Path,
                        help='Optional trusted older community p2 site for explicit upgrade/restore testing')
    parser.add_argument('--evidence', type=Path,
                        help='New JSON report outside the disposable installation')
    args = parser.parse_args()
    smoke(args.eclipse.resolve(), args.java.resolve(), args.site.resolve(),
          recovery=args.recovery, previous_site=args.previous_site, evidence=args.evidence,
          history_rollback=args.history_rollback)
