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
    binary = binary[:offset] + struct.pack('<I', 0xd2a80008) + binary[offset+4:]
    # osReserveHeapMemory defaults to 0x4200000000 on macOS. An unavailable
    # hint can cause a retry loop on iOS. Use 12 GiB, above the RTS 8 GiB floor.
    hint = bytes.fromhex('080140f9e83700f91f0000f14808c0d21401809a88fe61d3c80000b54800c0d2')
    if binary.count(hint) != 1 or binary.index(hint) % 4:
        raise ValueError('Expected one matching GHC 9.6.3 heap hint')
    return binary.replace(hint, hint[:12] + struct.pack('<I', 0xd2c00068) + hint[16:])

if __name__ == '__main__':
    path = pathlib.Path(sys.argv[1])
    path.write_bytes(patch(path.read_bytes()))
