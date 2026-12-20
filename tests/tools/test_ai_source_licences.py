# SPDX-License-Identifier: Apache-2.0
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_source_licences as evidence


def fixture():
    return {"schema": 1, "kind": "zephyr-source-only", "status": "SOURCE_VERIFIED_ONLY",
            "release": "v4.5.0", "zephyr_commit": "a" * 40,
            "west_manifest_sha256": "b" * 64, "firmware_built": False,
            "modules": [{"name": "cmsis-nn", "path": "modules/nn", "commit": "c" * 40,
                         "installed_at_snapshot": True, "url": "https://github.com/example/nn"},
                        {"name": "cmsis", "path": "modules/core", "commit": "d" * 40,
                         "installed_at_snapshot": True, "url": "https://github.com/example/core"},
                        {"name": "unrelated", "path": "modules/other", "commit": "e" * 40,
                         "installed_at_snapshot": True, "url": "https://github.com/example/other"}]}


class EvidenceTests(unittest.TestCase):
    def test_graph_distinguishes_membership_from_dependency(self):
        visited = []
        def inspect(path, commit):
            visited.append(path)
            return {"declared_name": "core-alias" if path == "modules/core" else None,
                    "declared_dependencies": ["core-alias", "absent"] if path == "modules/nn" else []}
        report = evidence.build_report(fixture(), "v4.5.0", inspect)
        self.assertEqual(visited, ["zephyr", "modules/core", "modules/nn"])
        self.assertEqual(len(report["nodes"]), 4)
        edges = [e for e in report["edges"] if e["kind"] == "declared-module-dependency"]
        self.assertEqual(edges[0]["candidate_targets"], ["west:cmsis"])
        self.assertEqual(edges[1]["candidate_targets"], [])
        self.assertTrue(all(e["state"] == "review-required" for e in edges))
        for flag in ("complete_dependency_graph", "linked_firmware_graph", "host_wheel_graph",
                     "notice_review_complete", "licence_approved", "firmware_built"):
            self.assertIs(report[flag], False)

    def test_tree_rejects_invalid_records(self):
        valid = b"100644 blob " + b"a" * 40 + b"\tLICENSE\0"
        self.assertEqual(len(evidence.parse_tree(valid)), 1)
        for raw in (valid[:-1], valid * 2, valid.replace(b"LICENSE", b"../LICENSE"),
                    valid.replace(b"100644", b"040000")):
            with self.assertRaises(ValueError):
                evidence.parse_tree(raw)

    def test_missing_notice_and_unresolved_submodule(self):
        tree = b"160000 commit " + b"a" * 40 + b"\tvendor/module\0"
        def read(args, limit):
            self.assertEqual(args[0], "ls-tree")
            return tree
        result = evidence.inspect_source(read, "b" * 40)
        self.assertEqual(result["gitlinks"][0]["review"], "unresolved")
        self.assertIn("no-readable-notice-candidate", result["review_flags"])
        self.assertIn("submodule-source-not-inspected", result["review_flags"])

    def test_blob_identity_and_size_rejected(self):
        def read(args, limit):
            return b"3" if args[1] == "-s" else b"abc"
        for limit in (2, 3):
            with self.assertRaises(ValueError):
                evidence.read_blob(read, "a" * 40, limit)

    def test_symlink_notice_not_followed(self):
        tree = b"120000 blob " + b"a" * 40 + b"\tLICENSE\0"
        result = evidence.inspect_source(lambda args, limit: tree, "b" * 40)
        self.assertEqual(result["notices"][0]["state"], "symlink-unreviewed")
        self.assertIn("no-readable-notice-candidate", result["review_flags"])

    @unittest.skipUnless(shutil.which("git"), "Git required for committed source fixture")
    def test_exact_commit_notice_and_declared_dependency(self):
        git = shutil.which("git")
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            env = dict(os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_SYSTEM=os.devnull,
                       GIT_CONFIG_NOSYSTEM="1", GIT_ALLOW_PROTOCOL="", GIT_NO_LAZY_FETCH="1")
            def command(*args):
                return subprocess.check_output([git, "-C", str(root), *args], env=env,
                                               stderr=subprocess.DEVNULL).decode().strip()
            command("init")
            (root / "LICENSES").mkdir()
            notice = root / "LICENSES" / "example.txt"
            original = b"Synthetic notice\n"
            notice.write_bytes(original)
            (root / "zephyr").mkdir()
            (root / "zephyr/module.yml").write_text("name: fixture\nbuild:\n  depends: [core]\n",
                                                    encoding="utf-8")
            command("add", ".")
            command("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                    "-c", "commit.gpgsign=false", "commit", "-m", "fixture")
            commit = command("rev-parse", "HEAD")
            notice.write_bytes(b"Uncommitted bytes")
            result = evidence.inspect_source(
                lambda args, limit: evidence.git_bytes(git, root, env, args, limit), commit)
            self.assertEqual(result["notices"][0]["sha256"], hashlib.sha256(original).hexdigest())
            self.assertEqual(result["declared_name"], "fixture")
            self.assertEqual(result["declared_dependencies"], ["core"])
            self.assertEqual(result["review"], "pending")
            self.assertIsNone(result["licence_expression"])
            self.assertEqual(notice.read_bytes(), b"Uncommitted bytes")


if __name__ == "__main__":
    unittest.main()
