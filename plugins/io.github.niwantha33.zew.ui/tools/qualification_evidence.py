# SPDX-License-Identifier: Apache-2.0
"""Bounded structural checks for compile-only x86 ELF evidence."""
import struct


def elf_machine(stream, size):
    """Check real file-backed executable load content, not just ELF magic.

    This is structural evidence, not proof of execution on target hardware.
    Only ordinary ELF32/ELF64 little-endian x86 executables are supported.
    """
    header = stream.read(64)
    if (len(header) < 52 or header[:4] != b"\x7fELF" or header[4] not in (1, 2)
            or header[5:7] != b"\x01\x01"):
        raise ValueError("Expected executable x86 ELF firmware")
    wide = header[4] == 2
    fmt = "<16sHHIQQQIHHHHHH" if wide else "<16sHHIIIIIHHHHHH"
    ehsize = struct.calcsize(fmt)
    if len(header) < ehsize or size < ehsize:
        raise ValueError("Truncated ELF header")
    (_, kind, machine, version, entry, phoff, shoff, _, hsize, phsize, phnum,
     shsize, shnum, shstrndx) = struct.unpack_from(fmt, header)
    phfmt = "<IIQQQQQQ" if wide else "<IIIIIIII"
    if (kind != 2 or machine != (62 if wide else 3) or version != 1 or hsize != ehsize
            or phsize != struct.calcsize(phfmt) or not 1 <= phnum <= 1024
            or phoff < ehsize or phoff + phsize * phnum > size):
        raise ValueError("Invalid executable x86 ELF program header table")
    if shoff or shnum or shstrndx:
        if (shoff < ehsize or not 1 <= shnum <= 65534 or shsize != (64 if wide else 40)
                or shoff + shsize * shnum > size or shstrndx >= shnum):
            raise ValueError("Invalid ELF section header table")
    stream.seek(phoff)
    executable_entry = False
    for _ in range(phnum):
        data = stream.read(phsize)
        if len(data) != phsize:
            raise ValueError("Truncated ELF program header")
        fields = struct.unpack(phfmt, data)
        if wide:
            ptype, flags, offset, address, _, filesz, memsz, _ = fields
        else:
            ptype, offset, address, _, filesz, memsz, flags, _ = fields
        if ptype != 1:  # PT_LOAD
            continue
        if filesz > memsz or offset + filesz > size or address + memsz > (1 << (64 if wide else 32)):
            raise ValueError("Invalid ELF load segment bounds")
        if flags & 1 and filesz and address <= entry < address + filesz:
            executable_entry = True
    if not executable_entry:
        raise ValueError("ELF entry point has no file-backed executable load segment")
    return machine
