#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile the Java importer and generated C99 backend against the P07 reference."""
import argparse
import ctypes
import os
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DEMO = ROOT / "firmware/ai/cpu_demo"
CORE = ROOT / "plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"
sys.path.insert(0, str(DEMO))
import train


def command(*args):
    subprocess.run(list(map(str, args)), check=True, cwd=ROOT)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cc", default="gcc")
    args = parser.parse_args()
    java_home = os.environ.get("JAVA_HOME")
    javac = Path(java_home) / "bin/javac" if java_home else "javac"
    java = Path(java_home) / "bin/java" if java_home else "java"
    w, b = train.train()
    with tempfile.TemporaryDirectory() as temp:
        directory = Path(temp)
        command(javac, "--release", "21", "-d", directory, CORE / "AiIntegerModel.java",
                ROOT / "tests/core/AiIntegerModelTests.java")
        header = directory / "model.h"
        command(java, "-cp", directory, "AiIntegerModelTests", header)
        tiny = directory / "tiny.h"
        command(java, "-cp", directory, "AiIntegerModelTests", "--tiny", tiny)

        def load(name):
            wrapper = directory / (name + ".c")
            wrapper.write_text('#include "' + name + '.h"\n'
                               'int evaluate(const uint8_t *x, int32_t *s) { return zew_ai_infer(x, s); }\n',
                               encoding="utf-8")
            library = directory / (name + ".so")
            command(args.cc, "-std=c99", "-Wall", "-Wextra", "-Wconversion", "-Wsign-conversion",
                    "-Werror", "-pedantic", "-O2", "-shared", "-fPIC", "-fsanitize=undefined",
                    "-fno-sanitize-recover=all", wrapper, "-o", library)
            module = ctypes.CDLL(str(library))
            infer = module.evaluate
            infer.argtypes = [ctypes.POINTER(ctypes.c_uint8), ctypes.POINTER(ctypes.c_int32)]
            infer.restype = ctypes.c_int
            return infer

        infer = load("model")
        checks = 0
        def check(x):
            nonlocal checks
            result = (ctypes.c_int32 * 3)()
            label = infer((ctypes.c_uint8 * 4)(*x), result)
            if list(result) != train.scores(x, w, b) or label != train.predict(x, w, b):
                raise AssertionError("Generated C differs from reference")
            checks += 1

        for x, _ in train.examples(98765, 300):
            check(x)
        from itertools import product
        for x in product((0, 15, 24, 25, 26, 50, 100, 127), repeat=4):
            check(x)
        result = (ctypes.c_int32 * 3)(7, 8, 9)
        if infer((ctypes.c_uint8 * 4)(128, 0, 0, 0), result) != -1 or list(result) != [7, 8, 9]:
            raise AssertionError("Invalid input must leave output unchanged")
        if infer(None, result) != -1 or infer((ctypes.c_uint8 * 4)(), None) != -1:
            raise AssertionError("Null buffer not rejected")
        small = load("tiny")
        output = (ctypes.c_int32 * 2)()
        if small((ctypes.c_uint8 * 1)(127), output) != 0 or list(output) != [0, 0]:
            raise AssertionError("Variable shape or tie regression")
        print(f"Generated C/reference: {checks}/{checks}; variable shape and rejection passed.")


if __name__ == "__main__":
    main()
