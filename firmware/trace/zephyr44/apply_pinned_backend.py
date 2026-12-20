#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Workbench edit recipe; upstream code is read from the local checkout.
# Historical upstream attribution: see THIRD_PARTY_NOTICES.md.
"""Opt-in experimental integration for the exact pinned Zephyr 4.4.0.

Verify all five source blob identities, derive edits from local source and
verify the resulting blob identities. Default mode does not write.
No upstream source excerpts are embedded as replacement anchors.
"""
from __future__ import annotations

import argparse
import hashlib
import pathlib
import subprocess
import sys

PINNED_ZEPHYR = "684c9e8f32e4373a21098559f748f06915f950c9"
HERE = pathlib.Path(__file__).resolve().parent

# Exact upstream Git blobs and the expected outputs of the existing integration.
# Offsets refer to those exact LF-normalized sources only.
SOURCE_BLOBS = {
    "Kconfig": "429e257e681fb3195c50cfc6f3bcacb8b9ac26b1",
    "CMakeLists.txt": "cbb7513ecf56fd48d88f8bb14da4a1ff0f4c12dd",
    "tracing_core.c": "90051505512d50b65e28ab748c5d1dc953f7a8ba",
    "include/tracing_core.h": "84eab0eb8e6d37f1e69a62f3a5682729c6194395",
    "tracing_format_async.c": "1b13026878757389945455ba197a84ca46a53f92",
}
PATCHED_BLOBS = {
    "Kconfig": "1eaf51f7803158538dffca3e13aee97512a8b4af",
    "CMakeLists.txt": "2d0cde1587ec568e07f1183f0b2dafcd237a950c",
    "tracing_core.c": "a63af6d457e3e6473521c72649afdcfafa3e08e4",
    "include/tracing_core.h": "c3cf1d221cf9639df4a7fbb6f88a5c0dadb290ee",
    "tracing_format_async.c": "cbc423e536ed3d3dcf5c13b5e7ba68d77b021656",
}

KCONFIG_CHOICE = """
config TRACING_BACKEND_ZEW_RTT
	bool "ZEW prototype: CTF over dedicated nonblocking SEGGER RTT"
	depends on TRACING_CTF && TRACING_ASYNC && USE_SEGGER_RTT && !SMP
	depends on !TRACING_HANDLE_HOST_CMD
	depends on ENTROPY_HAS_DRIVER || TEST_RANDOM_GENERATOR
	help
	  Explicit experimental pinned-Zephyr CTF binary backend. This
	  requires separately verified probe and boot/image evidence.
	  Not an approved live stream and not a generic SoC feature.

config TRACING_BACKEND_ZEW_RAM
	bool "ZEW prototype: bounded framed CTF RAM capture (vendor-neutral)"
	depends on TRACING_CTF && TRACING_ASYNC && !SMP
	depends on !TRACING_HANDLE_HOST_CMD
	depends on ENTROPY_HAS_DRIVER || TEST_RANDOM_GENERATOR
	help
	  A finite RAM recording of integrity-framed CTF events. No RTT,
	  UART, OpenOCD running read or vendor-specific device is assumed.
"""

KCONFIG_SETTINGS = """
if TRACING_BACKEND_ZEW_RTT || TRACING_BACKEND_ZEW_RAM

config ZEW_TRACE_IMAGE_CONTRACT_SHA256
	string "Prebuild image-contract SHA256 hex (NOT ELF attestation)"
	default ""
	help
	  Exactly 64 lowercase hex characters, not the finished ELF digest.
	  Separate flashed-image verification remains REQUIRED.

config ZEW_TRACE_METADATA_SHA256
	string "Exact packed CTF metadata SHA256 hex"
	default ""
	help
	  Exactly 64 lowercase hex characters. Matching metadata is
	  necessary but NOT hardware evidence or authentication.

endif # selected ZEW backend

if TRACING_BACKEND_ZEW_RTT

config ZEW_TRACE_RTT_UP_BYTES
	int "Dedicated RTT up-buffer bytes (prototype)"
	range 1024 16384
	default 8192

endif # TRACING_BACKEND_ZEW_RTT

if TRACING_BACKEND_ZEW_RAM

config ZEW_TRACE_RAM_BYTES
	int "Max framed CTF bytes retained in target RAM"
	range 1024 16384
	default 4096
	help
	  Non-wrapping bounded capture. On full, the interval fails closed.

endif # TRACING_BACKEND_ZEW_RAM
"""

BACKEND_NAMES = "\tdefault \"tracing_backend_zew_rtt\" if TRACING_BACKEND_ZEW_RTT\n\tdefault \"tracing_backend_zew_ram\" if TRACING_BACKEND_ZEW_RAM\n"
CMAKE_ADDITIONS = "\nzephyr_sources_ifdef(\n  CONFIG_TRACING_BACKEND_ZEW_RTT\n  tracing_backend_zew_rtt.c\n  zew_trace_frame.c\n  )\n\nzephyr_sources_ifdef(\n  CONFIG_TRACING_BACKEND_ZEW_RAM\n  tracing_backend_zew_ram.c\n  zew_trace_frame.c\n  )\n"
HEADER_ADDITIONS = "/* ZEW: exact upstream asynchronous drop count (not loss-free proof). */\nuint32_t tracing_packet_drop_count_get(void);\n#if defined(CONFIG_TRACING_BACKEND_ZEW_RTT) || defined(CONFIG_TRACING_BACKEND_ZEW_RAM)\nint zew_trace_stop_request(void);\n#endif\n"
STOP_STATE = "#if defined(CONFIG_TRACING_BACKEND_ZEW_RTT) || defined(CONFIG_TRACING_BACKEND_ZEW_RAM)\nstatic atomic_t zew_trace_stop_requested;\nvoid zew_trace_backend_close(void);\n#endif\n"
DRAIN_HOOK = "#if defined(CONFIG_TRACING_BACKEND_ZEW_RTT) || defined(CONFIG_TRACING_BACKEND_ZEW_RAM)\n\t\t\tif (atomic_cas(&zew_trace_stop_requested, 1, 2)) {\n\t\t\t\tzew_trace_backend_close();\n\t\t\t}\n#endif\n"
RESET_HOOK = "#if defined(CONFIG_TRACING_BACKEND_ZEW_RTT) || defined(CONFIG_TRACING_BACKEND_ZEW_RAM)\n\tatomic_set(&zew_trace_stop_requested, 0);\n#endif\n"
DROP_ACCESSOR = "\nuint32_t tracing_packet_drop_count_get(void)\n{\n\treturn (uint32_t)atomic_get(&tracing_packet_drop_num);\n}\n"
STOP_API = "\n#if defined(CONFIG_TRACING_BACKEND_ZEW_RTT) || defined(CONFIG_TRACING_BACKEND_ZEW_RAM)\n/* Nonblocking request; MUST NOT be invoked from ISR or trace worker. */\nint zew_trace_stop_request(void)\n{\n\tif (k_is_in_isr() || is_tracing_thread()) {\n\t\treturn -EWOULDBLOCK;\n\t}\n\tunsigned int key = irq_lock();\n\tif (atomic_get(&zew_trace_stop_requested) != 0 ||\n\t    atomic_get(&tracing_state) != TRACING_ENABLE) {\n\t\tirq_unlock(key);\n\t\treturn -EALREADY;\n\t}\n\ttracing_set_state(TRACING_DISABLE);\n\tatomic_set(&zew_trace_stop_requested, 1);\n\tirq_unlock(key);\n\tk_sem_give(&tracing_thread_sem);\n\treturn 0;\n}\n#endif\n"
PRODUCER_PREFIX = "\tif (is_tracing_enabled()) {\n"
PRODUCER_SUFFIX = "\t} else {\n\t\t/* Stop won the IRQ lock: no late ring append. */\n\t\tbefore_put_is_empty = false;\n\t\tput_success = true;\n\t}\n"


def git(zephyr: pathlib.Path, *args: str) -> str:
    return subprocess.check_output(
        ["git", "-C", str(zephyr), *args],
        stderr=subprocess.STDOUT, text=True, timeout=15,
    ).strip()


def blob_id(data: bytes) -> str:
    # Git SHA-1 object identity, not a cryptographic authenticity claim.
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()


def verified_source(path: pathlib.Path, expected: str) -> str:
    if not path.is_file() or path.is_symlink():
        raise ValueError(f"Missing/symlink pinned Zephyr source: {path.name}")
    # Windows checkout CRLF is permitted; pinned upstream and output are LF.
    data = path.read_bytes().replace(b"\r\n", b"\n")
    if blob_id(data) != expected:
        raise ValueError(f"Unexpected pinned source blob: {path.name}")
    return data.decode("utf-8")


def edit_lines(source: str, edits: list[tuple[int, int, str]]) -> str:
    """Apply disjoint half-open zero-based line edits against verified bytes."""
    lines = source.splitlines(keepends=True)
    limit = len(lines)
    for start, end, replacement in sorted(edits, key=lambda e: e[0], reverse=True):
        if not 0 <= start <= end <= limit:
            raise ValueError("Invalid or overlapping pinned source edits")
        lines[start:end] = [replacement]
        limit = start
    return "".join(lines)


def wrap_producer(source: str, start: int) -> str:
    # Retain the producer expressions from the local, verified source only.
    body = source.splitlines(keepends=True)[start:start + 2]
    if len(body) != 2 or any(not line.startswith("\t") for line in body):
        raise ValueError("Invalid producer line span")
    return PRODUCER_PREFIX + "".join("\t" + line for line in body) + PRODUCER_SUFFIX


def propose(root: pathlib.Path) -> dict[pathlib.Path, bytes]:
    tracing = root / "subsys" / "tracing"
    original = {}
    for name, expected in SOURCE_BLOBS.items():
        path = tracing / name
        if any(parent.is_symlink() for parent in (path, *path.parents)
               if parent != root and root in parent.parents):
            raise ValueError(f"Symlink in pinned source path: {name}")
        original[name] = verified_source(path, expected)

    # Insert Workbench additions; never embed or replace an upstream excerpt.
    patched = {
        "Kconfig": edit_lines(original["Kconfig"], [
            (163, 163, KCONFIG_CHOICE + "\n"),
            (192, 192, BACKEND_NAMES),
            (195, 195, KCONFIG_SETTINGS + "\n"),
        ]),
        "CMakeLists.txt": edit_lines(original["CMakeLists.txt"], [
            (43, 43, CMAKE_ADDITIONS),
        ]),
        "include/tracing_core.h": edit_lines(original["include/tracing_core.h"], [
            (39, 39, HEADER_ADDITIONS),
        ]),
        "tracing_core.c": edit_lines(original["tracing_core.c"], [
            (13, 13, "#include <errno.h>\n"),
            (30, 30, STOP_STATE),
            (53, 53, DRAIN_HOOK),
            (81, 81, RESET_HOOK),
            (148, 148, DROP_ACCESSOR + STOP_API),
        ]),
    }
    source = original["tracing_format_async.c"]
    patched["tracing_format_async.c"] = edit_lines(source, [
        (start, start + 2, wrap_producer(source, start)) for start in (24, 46, 66)
    ])

    changes = {}
    for name, result in patched.items():
        data = result.encode("utf-8")
        if blob_id(data) != PATCHED_BLOBS[name]:
            raise ValueError(f"Unexpected generated patch blob: {name}")
        changes[tracing / name] = data

    for name in ("zew_trace_frame.h", "zew_trace_frame.c",
                 "tracing_backend_zew_rtt.c", "tracing_backend_zew_ram.c"):
        destination = tracing / name
        if destination.exists() or destination.is_symlink():
            raise ValueError(f"Refusing to replace existing backend source: {destination}")
        changes[destination] = (HERE / name).read_bytes()
    return changes


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--zephyr-base", required=True, type=pathlib.Path)
    parser.add_argument("--apply", action="store_true",
                        help="Explicitly change the clean pinned Zephyr checkout")
    args = parser.parse_args()
    root = args.zephyr_base.resolve(strict=True)
    if git(root, "rev-parse", "HEAD") != PINNED_ZEPHYR:
        raise ValueError("Not the exact pinned Zephyr 4.4.0 commit; refused")
    if git(root, "status", "--porcelain", "--untracked-files=all"):
        raise ValueError("Zephyr working tree is not clean; refused")
    changes = propose(root)
    if not args.apply:
        print("PASS: exact pinned Zephyr source and output identities, clean tree, "
              "source files verified; no writes")
        return 0
    backups: dict[pathlib.Path, bytes | None] = {}
    try:
        for target, data in changes.items():
            backups[target] = target.read_bytes() if target.exists() else None
            target.write_bytes(data)
        git(root, "diff", "--check")
    except Exception:
        for target, saved in backups.items():
            if saved is None:
                target.unlink(missing_ok=True)
            else:
                target.write_bytes(saved)
        raise
    print("APPLIED: experimental CTF RAM/RTT backends to pinned local Zephyr.")
    print("Review 'git -C <zephyr-base> diff' before building.")
    print("NO running-target, ELF hash, RTT channel or hardware attestation performed.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, subprocess.CalledProcessError) as problem:
        print(f"FAIL CLOSED: {problem}", file=sys.stderr)
        sys.exit(2)
