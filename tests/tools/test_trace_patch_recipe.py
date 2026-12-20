# SPDX-License-Identifier: Apache-2.0
import importlib.util
from pathlib import Path
import tempfile
import unittest

SOURCE = Path(__file__).resolve().parents[2] / "firmware/trace/zephyr44/apply_pinned_backend.py"
SPEC = importlib.util.spec_from_file_location("zew_trace_patch_recipe", SOURCE)
recipe = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(recipe)


class TracePatchRecipeTests(unittest.TestCase):
    def test_source_identity_and_windows_newlines(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "source.c"
            expected = recipe.blob_id(b"one\ntwo\n")
            for raw in (b"one\ntwo\n", b"one\r\ntwo\r\n"):
                path.write_bytes(raw)
                self.assertEqual(recipe.verified_source(path, expected), "one\ntwo\n")
            path.write_bytes(b"one\nchanged\n")
            with self.assertRaises(ValueError):
                recipe.verified_source(path, expected)

    def test_git_blob_known_identity(self):
        self.assertEqual(recipe.blob_id(b""), "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391")

    def test_edit_uses_original_coordinates(self):
        self.assertEqual(recipe.edit_lines("a\nb\nc\n", [
            (0, 0, "start\n"), (1, 2, "B\n"), (3, 3, "end\n"),
        ]), "start\na\nB\nc\nend\n")
        for edits in ([(1, 3, ""), (0, 2, "")], [(0, 4, "")], [(-1, 0, "")]):
            with self.subTest(edits=edits), self.assertRaises(ValueError):
                recipe.edit_lines("a\nb\nc\n", edits)

    def test_producer_preserves_local_expressions(self):
        source = "before\n\tlocal_a();\n\tlocal_b();\nafter\n"
        wrapped = recipe.wrap_producer(source, 1)
        self.assertIn("\t\tlocal_a();\n\t\tlocal_b();\n", wrapped)
        self.assertIn("is_tracing_enabled()", wrapped)
        self.assertIn("put_success = true;", wrapped)
        with self.assertRaises(ValueError):
            recipe.wrap_producer(source, 2)

    def test_exact_identity_tables_cover_all_inputs(self):
        self.assertEqual(set(recipe.SOURCE_BLOBS), set(recipe.PATCHED_BLOBS))
        self.assertEqual(len(recipe.SOURCE_BLOBS), 5)
        self.assertTrue(all(recipe.SOURCE_BLOBS[k] != recipe.PATCHED_BLOBS[k]
                            for k in recipe.SOURCE_BLOBS))


if __name__ == "__main__":
    unittest.main()
