# SPDX-License-Identifier: Apache-2.0
"""Regression tests for the Java assurance stdout record contract."""
import sys
import unittest

from scripts import source_provenance
sys.modules.setdefault("source_provenance", source_provenance)
from scripts import code_assurance as audit


class AssuranceProtocolBoundaryTests(unittest.TestCase):
    @staticmethod
    def output(findings=1, state="lexical-observation"):
        lines = [f"P\t{rule}\t{'REQUIRED' if rule in audit.REQUIRED else 'ADVISORY'}\ton"
                 for rule in sorted(audit.RULES)]
        lines.append("L\t40\t10\t3")
        lines.extend(f"F\t0\tR-03\tREQUIRED\t{n + 1}" for n in range(findings))
        lines.extend([f"S\t0\t{state}", "END"])
        return ("\n".join(lines) + "\n").encode("ascii")

    def test_linux_and_windows_line_endings(self):
        good = self.output()
        for raw in (good, good.replace(b"\n", b"\r\n")):
            with self.subTest(raw=raw[-40:]):
                self.assertEqual(audit.parse_engine_output(raw, 1, "strict")[3],
                                 {0: "lexical-observation"})

    def test_incomplete_or_noncanonical_record_framing(self):
        good = self.output()
        for bad in (good[:-1], good.replace(b"\n", b"\r"),
                    good.replace(b"\n", b"\v"), good.replace(b"\n", b"\f"),
                    good.replace(b"\n", b"\x1c"), good + b"\n",
                    good.replace(b"END", b"END\x7f")):
            with self.subTest(tail=bad[-30:]), self.assertRaises(ValueError):
                audit.parse_engine_output(bad, 1, "strict")

    def test_numeric_fields_must_match_java_decimal_output(self):
        good = self.output()
        for old, new in ((b"L\t40", b"L\t+40"), (b"L\t40", b"L\t4_0"),
                         (b"L\t40", b"L\t040"), (b"L\t40", b"L\t 40"),
                         (b"F\t0\t", b"F\t-0\t"), (b"S\t0\t", b"S\t00\t"),
                         (b"REQUIRED\t1\n", b"REQUIRED\t+1\n"),
                         (b"REQUIRED\t1\n", b"REQUIRED\t1 \n")):
            with self.subTest(old=old, new=new), self.assertRaises(ValueError):
                audit.parse_engine_output(good.replace(old, new), 1, "strict")

    def test_finding_limit_must_match_reported_state(self):
        for state in ("lexical-observation", "partial-observation"):
            with self.subTest(state=state), self.assertRaises(ValueError):
                audit.parse_engine_output(self.output(audit.MAX_FINDINGS, state), 1, "strict")
        with self.assertRaises(ValueError):
            audit.parse_engine_output(self.output(1, "truncated"), 1, "strict")
        with self.assertRaises(ValueError):
            audit.parse_engine_output(self.output(audit.MAX_FINDINGS + 1, "truncated"), 1, "strict")
        valid = audit.parse_engine_output(self.output(audit.MAX_FINDINGS, "truncated"), 1, "strict")
        self.assertEqual(len(valid[4]), audit.MAX_FINDINGS)
        self.assertEqual(valid[3], {0: "truncated"})
        valid = audit.parse_engine_output(self.output(audit.MAX_FINDINGS - 1, "partial-observation"), 1, "strict")
        self.assertEqual(valid[3], {0: "partial-observation"})

    def test_invalid_expected_file_count_or_profile(self):
        for count, profile in ((True, "strict"), (-1, "strict"),
                               (audit.MAX_FILES + 1, "strict"), (1, "unknown")):
            with self.subTest(count=count, profile=profile), self.assertRaises(ValueError):
                audit.parse_engine_output(self.output(), count, profile)


if __name__ == "__main__":
    unittest.main()
