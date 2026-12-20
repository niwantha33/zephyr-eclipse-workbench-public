# SPDX-License-Identifier: Apache-2.0
"""Installed local preview of the canonical upstream security evidence reader."""
import argparse
import json
from pathlib import Path
import sys

from zew_evidence.collector import InputError
from zew_evidence.native_security import inspect_security


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--build", type=Path, required=True)
    parser.add_argument("--hardening-report", type=Path, required=True)
    parser.add_argument("--expected-config-sha256", required=True)
    args = parser.parse_args(argv)
    try:
        result = inspect_security(args.build, args.hardening_report,
                                  args.expected_config_sha256)
    except (InputError, OSError, UnicodeError, RecursionError):
        print("Invalid, mismatched or changed local security evidence", file=sys.stderr)
        return 2
    # Keep all aggregate counts, prioritize discrepancies and native failures,
    # and label the omitted rows. The headless CLI retains the full report.
    rows = result["options"]
    result["options"] = sorted(rows, key=lambda row: (
        row["current_value_comparison"] != "different",
        row["upstream_result"] != "FAIL", row["symbol"]))[:500]
    result["preview_total_options"] = len(rows)
    result["preview_omitted_options"] = len(rows) - len(result["options"])
    print(json.dumps(result, ensure_ascii=True, sort_keys=True, indent=2, allow_nan=False))
    return 1 if result["status"] == "configuration-values-differ" else 0


if __name__ == "__main__":
    raise SystemExit(main())
