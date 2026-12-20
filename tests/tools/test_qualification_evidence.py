# SPDX-License-Identifier: Apache-2.0
"""Structural ELF fixtures, independent of SDK and hardware availability."""
import io
from pathlib import Path
import struct
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
from qualification_evidence import elf_machine


def image(wide=False, *, entry=0x1000, flags=5, filesz=4, memsz=4, offset=None):
    ident = b"\x7fELF" + bytes([2 if wide else 1, 1, 1]) + bytes(9)
    hsize, phsize = (64, 56) if wide else (52, 32)
    if offset is None:
        offset = hsize + phsize
    header = struct.pack("<16sHHIQQQIHHHHHH" if wide else "<16sHHIIIIIHHHHHH",
                         ident, 2, 62 if wide else 3, 1, entry, hsize, 0, 0,
                         hsize, phsize, 1, 0, 0, 0)
    if wide:
        segment = struct.pack("<IIQQQQQQ", 1, flags, offset, 0x1000, 0x1000, filesz, memsz, 1)
    else:
        segment = struct.pack("<IIIIIIII", 1, offset, 0x1000, 0x1000, filesz, memsz, flags, 1)
    return header + segment + b"\x90\x90\x90\xc3"


class EvidenceTests(unittest.TestCase):
    def check(self, data):
        return elf_machine(io.BytesIO(data), len(data))

    def test_valid_elf32_and_elf64(self):
        self.assertEqual(self.check(image()), 3)
        self.assertEqual(self.check(image(True)), 62)

    def test_header_only_and_truncated_program_table_rejected(self):
        for data in (image()[:52], image(True)[:64], image()[:60]):
            with self.assertRaises(ValueError):
                self.check(data)

    def test_entry_requires_file_backed_executable_bytes(self):
        for data in (image(flags=4), image(entry=0x1004), image(filesz=0), image(entry=0x2000)):
            with self.assertRaisesRegex(ValueError, "file-backed"):
                self.check(data)

    def test_invalid_segment_bounds_rejected(self):
        for data in (image(filesz=5), image(filesz=8, memsz=8), image(offset=9999)):
            with self.assertRaisesRegex(ValueError, "segment bounds"):
                self.check(data)


if __name__ == "__main__":
    unittest.main()
