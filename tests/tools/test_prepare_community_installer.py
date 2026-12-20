# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
try:
    from prepare_community_installer import stage, digest_site, sha
finally:
    sys.path.pop(0)


class CommunityInstallerTests(unittest.TestCase):
    def test_exact_package_and_tampered_activation(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "channel"
            repo.mkdir()
            def git(*args):
                return subprocess.check_output(["git", "-C", str(repo), *args],
                                               stderr=subprocess.DEVNULL).decode().strip()
            git("init", "--template=")
            git("config", "user.name", "Test")
            git("config", "user.email", "test@example.invalid")
            git("config", "commit.gpgSign", "false")
            version = "0.1.21.20261203120000"
            site = repo / "releases" / version
            site.mkdir(parents=True)
            files = {"p2.index": b"index", "content.jar": b"metadata",
                     "artifacts.jar": b"artifacts"}
            for name, data in files.items():
                (site / name).write_bytes(data)
            git("add", ".")
            git("commit", "-m", "immutable")
            revision = git("rev-parse", "HEAD")
            source = "a" * 40
            rows = ["schema=1", "feature=io.github.niwantha33.zew.feature.feature.group",
                    f"version={version}", f"revision={revision}", f"directory=releases/{version}",
                    "notes=synthetic", "files=3"]
            for i, (name, data) in enumerate(files.items()):
                rows += [f"file.{i}.path={name}", f"file.{i}.size={len(data)}",
                         f"file.{i}.sha256={sha(data)}"]
            (repo / "channel.properties").write_text("\n".join(rows) + "\n", encoding="utf-8")
            (repo / "community-source.json").write_text(json.dumps({
                "source_commit": source, "site_sha256": digest_site(site),
                "revision": revision, "version": version}), encoding="utf-8")
            git("add", ".")
            git("commit", "-m", "activation")
            archive = stage(repo, source, root / "package")
            with zipfile.ZipFile(archive) as z:
                self.assertEqual({name: z.read(name) for name in z.namelist()}, files)
            with self.assertRaisesRegex(ValueError, "provenance"):
                stage(repo, "b" * 40, root / "wrong-source")
            (site / "p2.index").write_bytes(b"tampered")
            git("add", ".")
            git("commit", "--amend", "--no-edit")
            with self.assertRaisesRegex(ValueError, "Activation changed"):
                stage(repo, source, root / "tampered")


if __name__ == "__main__":
    unittest.main()
