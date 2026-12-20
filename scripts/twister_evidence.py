# SPDX-License-Identifier: Apache-2.0
"""Repository CLI for the canonical bundled Twister evidence importer."""
import importlib.util
from pathlib import Path

_path = (Path(__file__).resolve().parents[1] /
         "plugins/io.github.niwantha33.zew.ui/tools/rtos_analysis/twister_evidence.py")
_spec = importlib.util.spec_from_file_location("_zew_twister_evidence", _path)
if _spec is None or _spec.loader is None:
    raise ImportError("Bundled Twister evidence importer is missing")
_module = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_module)

inspect = _module.inspect
load = _module.load
main = _module.main

if __name__ == "__main__":
    raise SystemExit(main())
