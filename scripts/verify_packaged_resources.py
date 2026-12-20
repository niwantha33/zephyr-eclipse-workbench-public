# SPDX-License-Identifier: Apache-2.0
"""Reject generated Python bytecode/cache entries in a distributable."""


def reject_python_bytecode(names, container):
    """Check archive member names, without loading or executing their contents."""
    for name in names:
        parts = name.replace("\\", "/").casefold().split("/")
        if "__pycache__" in parts or any(
                part.endswith((".pyc", ".pyo")) for part in parts):
            raise ValueError(f"Unexpected Python bytecode/cache in {container}: {name}")
