"""Bound the GHC 9.6.3 Darwin RTS virtual heap reservation for iOS before signing."""
import pathlib
import struct
import sys

def patch(binary):
    # initMBlocks: osMemInit(); mov x8, #1<<38; store size; osReserveHeapMemory(...)
    # Require the matching instruction sequence, including both calls and the size slot.
    import re
    pattern = re.compile(
        rb'\xff\x83\x00\xd1\xfd\x7b\x01\xa9...\x94'
        rb'\x08\x08\xc0\xd2\xe8\x07\x00\xf9........'
        rb'\x00\x49\x40\xf9\xe1\x23\x00\x91...\x94', re.S)
    matches = list(pattern.finditer(binary))
    if len(matches) != 1 or struct.unpack_from('<III', binary) != (0xfeedfacf, 0x100000c, 0):
        raise ValueError('Expected one matching arm64 GHC 9.6.3 initMBlocks')
    offset = matches[0].start() + 12
    if offset % 4:
        raise ValueError('Unaligned instruction')
    # movz x8, #0x4000, lsl #16 = 1 GiB of virtual address space.
    return binary[:offset] + struct.pack('<I', 0xd2a80008) + binary[offset+4:]

if __name__ == '__main__':
    path = pathlib.Path(sys.argv[1])
    path.write_bytes(patch(path.read_bytes()))
