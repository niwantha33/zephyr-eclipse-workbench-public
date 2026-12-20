#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile the real C inference kernel and compare it with integer Python."""
import argparse
import ctypes
from pathlib import Path
import subprocess
import sys
import tempfile

import train

ROOT = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cc", default="cc")
    args = parser.parse_args()
    subprocess.run([sys.executable, str(ROOT / "train.py"), "--check"], check=True)
    w, b = train.train()
    with tempfile.TemporaryDirectory() as directory:
        library = Path(directory) / "inference.so"
        subprocess.run([args.cc, "-std=c11", "-Wall", "-Wextra", "-Wconversion",
                        "-Wsign-conversion", "-Werror", "-pedantic", "-O2", "-shared", "-fPIC",
                        "-fsanitize=undefined", "-fno-sanitize-recover=all",
                        str(ROOT / "inference.c"), "-o", str(library)], check=True)
        module = ctypes.CDLL(str(library))
        infer = module.ai_infer
        infer.argtypes = [ctypes.POINTER(ctypes.c_uint8), ctypes.POINTER(ctypes.c_int32)]
        infer.restype = ctypes.c_int
        checks = 0

        def check(x, label=None):
            nonlocal checks
            inputs = (ctypes.c_uint8 * 4)(*x)
            output = (ctypes.c_int32 * 3)()
            actual = infer(inputs, output)
            expected_scores = train.scores(x, w, b)
            expected_label = train.predict(x, w, b)
            if list(output) != expected_scores or actual != expected_label:
                raise AssertionError((x, actual, list(output), expected_label, expected_scores))
            if label is not None and actual != label:
                raise AssertionError((x, actual, label))
            checks += 1

        for x, label in train.examples(98765, 300):
            check(x, label)
        for a in (0, 15, 24, 25, 26, 35, 50, 127):
            for b1 in (0, 15, 24, 25, 26, 35, 50, 127):
                for c in (0, 49, 50, 51, 58, 78, 120, 127):
                    for d in (0, 34, 35, 36, 43, 65, 120, 127):
                        check([a, b1, c, d])
        output = (ctypes.c_int32 * 3)(11, 22, 33)
        for bad_index in range(4):
            x = [0] * 4
            x[bad_index] = 128
            if infer((ctypes.c_uint8 * 4)(*x), output) != -1 or list(output) != [11, 22, 33]:
                raise AssertionError("Invalid input must leave scores unchanged")
        if infer(None, output) != -1 or list(output) != [11, 22, 33]:
            raise AssertionError("Null input must leave scores unchanged")
        if infer((ctypes.c_uint8 * 4)(0, 0, 0, 0), None) != -1:
            raise AssertionError("Null output must fail")
        print(f"C/Python bit-exact: {checks}/{checks}; invalid-input cases: 6/6")


if __name__ == "__main__":
    main()
