# SPDX-License-Identifier: Apache-2.0
"""Native Linux archive and isolation fixtures, without upstream downloads."""
import io
import os
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import linux_sdk
import linux_version_manager as manager
import qualify_linux_versions as matrix


class LinuxTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()

    def archive(self, extra=None):
        path = self.root / "sdk.tar.xz"
        with tarfile.open(path, "w:xz") as archive:
            item = tarfile.TarInfo("sdk/bin/compiler")
            item.mode = 0o755
            item.size = 4
            archive.addfile(item, io.BytesIO(b"code"))
            if extra:
                archive.addfile(extra)
        return path

    @unittest.skipUnless(sys.platform.startswith("linux"), "Requires native Linux symlink and executable semantics")
    def test_native_tar_keeps_executable_and_internal_link(self):
        link = tarfile.TarInfo("sdk/bin/gcc")
        link.type = tarfile.SYMTYPE
        link.linkname = "compiler"
        root = linux_sdk.extract(self.archive(link), self.root / "out", "sdk")
        self.assertEqual((root / "bin/gcc").read_bytes(), b"code")
        self.assertTrue((root / "bin/gcc").is_symlink())
        self.assertTrue(os.access(root / "bin/compiler", os.X_OK))

    def test_hardlink_becomes_independent_file(self):
        link = tarfile.TarInfo("sdk/bin/gcc")
        link.type = tarfile.LNKTYPE
        link.linkname = "sdk/bin/compiler"
        root = linux_sdk.extract(self.archive(link), self.root / "out", "sdk")
        self.assertEqual((root / "bin/gcc").read_bytes(), b"code")
        self.assertEqual((root / "bin/gcc").stat().st_nlink, 1)
        self.assertNotEqual((root / "bin/gcc").stat().st_ino, (root / "bin/compiler").stat().st_ino)

    def test_escape_and_device_are_refused(self):
        for i, (name, kind, target) in enumerate((
                ("sdk/../escape", tarfile.REGTYPE, ""),
                ("sdk/bin/link", tarfile.SYMTYPE, "../../escape"),
                ("sdk/device", tarfile.FIFOTYPE, ""),
                ("sdk/bin/link", tarfile.LNKTYPE, "outside"))):
            item = tarfile.TarInfo(name)
            item.type = kind
            item.linkname = target
            with self.assertRaises(ValueError):
                linux_sdk.extract(self.archive(item), self.root / str(i), "sdk")
            self.assertFalse((self.root / "escape").exists())

    def test_sdk_names_are_host_and_version_specific(self):
        self.assertEqual(linux_sdk.names("0.16.8")[1], "toolchain_linux-x86_64_x86_64-zephyr-elf.tar.xz")
        self.assertEqual(linux_sdk.names("1.0.1")[1], "toolchain_gnu_linux-x86_64_x86_64-zephyr-elf.tar.xz")
        with self.assertRaises(ValueError):
            linux_sdk.names("0.17.3")

    def test_plan_requires_external_reviewed_catalogue_and_new_root(self):
        catalogue = self.root / "reviewed.json"
        catalogue.write_text('{"schema":1,"host":"linux-x86_64","packages":[{}]}')
        root = self.root / "zephyr"
        result = manager.plan(root, "v3.7.0", catalogue)
        self.assertEqual(result["sdk"], "0.16.8")
        self.assertFalse(root.exists())
        root.mkdir()
        with self.assertRaises(ValueError):
            manager.plan(root, "v3.7.0", catalogue)

    def test_inventory_detects_mutation(self):
        root = self.root / "installation"
        root.mkdir()
        file = root / "file"
        file.write_bytes(b"before")
        before = matrix.snapshot(root)
        file.write_bytes(b"after")
        self.assertNotEqual(before, matrix.snapshot(root))

    @unittest.skipUnless(sys.platform.startswith("linux"), "Requires native Linux symlink semantics")
    def test_inventory_internal_and_external_link(self):
        root = self.root / "installation"
        root.mkdir()
        (root / "file").write_bytes(b"before")
        (root / "alias").symlink_to("file")
        before = matrix.snapshot(root)
        (root / "file").write_bytes(b"after")
        self.assertNotEqual(before, matrix.snapshot(root))
        (root / "outside").symlink_to(self.root, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "External"):
            matrix.snapshot(root)


if __name__ == "__main__":
    unittest.main()
