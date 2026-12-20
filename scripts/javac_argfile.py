# SPDX-License-Identifier: Apache-2.0
"""Invoke javac with a bounded OS command line, without changing source coverage."""
from pathlib import Path
import subprocess
import tempfile


def quote(argument):
    value = str(argument)
    if any(ord(char) < 32 or ord(char) == 127 for char in value):
        raise ValueError("Control characters are not supported in javac arguments")
    # javac's argument-file grammar, not shell/Windows CreateProcess quoting.
    return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'


def compile_sources(javac, root, output, sources):
    arguments = ["--release", "21", "--add-modules", "jdk.httpserver",
                 "-encoding", "UTF-8", "-d", str(output), *map(str, sources)]
    # The file is private, unique per invocation and closed before javac
    # opens it (required on Windows). Preserve the existing working directory.
    with tempfile.TemporaryDirectory(prefix="zew-javac-") as tmp:
        path = Path(tmp) / "sources.args"
        path.write_text("\n".join(map(quote, arguments)) + "\n",
                        encoding="utf-8", newline="\n")
        subprocess.run([str(javac), "-J-Dfile.encoding=UTF-8", "@" + str(path)],
                       check=True, cwd=root, timeout=300)
