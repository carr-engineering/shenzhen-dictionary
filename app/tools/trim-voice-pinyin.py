#!/usr/bin/env python3
"""Takes the phrase pinyin and the word cutting out of NeuTTS's Chinese data (ARCH-211): the app says how every
character is read. What stays: the syllables, and one reading per character for the numbers the voice writes out itself
and for characters without a dictionary entry. The library reads the smaller file unchanged.

    trim-voice-pinyin.py <neutts-data/zh_g2p.bin> <output>
"""
import struct
import sys

MASK = (1 << 64) - 1
NONE = 0xFFFFFFFF
ONE = {"百": ("yi4", "bai3"), "千": ("yi4", "qian1"), "万": ("yi2", "wan4"), "亿": ("yi2", "yi4")}


def checksum(b: bytes) -> int:
    prime, words = 0x100000001B3, struct.unpack(f"<{len(b) // 8}Q", b)
    lanes = [0xCBF29CE484222325 ^ i for i in range(4)]
    for i, w in enumerate(words):
        lanes[i & 3] = ((lanes[i & 3] ^ w) * prime) & MASK
    rotl = lambda x, r: ((x << r) | (x >> (64 - r))) & MASK
    return lanes[0] ^ rotl(lanes[1], 16) ^ rotl(lanes[2], 32) ^ rotl(lanes[3], 48)


def main(src: str, dst: str) -> None:
    b = open(src, "rb").read()
    magic, version, n, size, digest = b[:8], *struct.unpack_from("<IIQQ", b, 8)
    assert magic == b"ZHG2PDAT" and version == 1 and n == 19 and size == len(b)
    head = 40
    assert checksum(b[head:]) == digest, "the checksum of the original does not match"
    sections = {}
    for i in range(n):
        ident, width, offset, count = struct.unpack_from("<IIQQ", b, head + 24 * i)
        sections[ident] = [width, b[offset:offset + width * count]]
    if len(sections[12][1]) <= 4:
        sys.exit("this file is trimmed already")
    lo, hi = struct.unpack("<II", sections[3][1])
    # No character asks for the word model any more, so its table shrinks to one row.
    flags = bytearray(sections[4][1])
    outside = [c for c in range(65536) if not lo <= c <= hi]
    inside_only = [bit for bit in (1, 2, 4, 8, 16, 32, 64, 128)
                   if any(flags[c] & bit for c in range(65536)) and not any(flags[c] & bit for c in outside)]
    assert len(inside_only) == 1, inside_only
    for c in range(65536):
        flags[c] &= ~inside_only[0] & 255
    sections[4][1] = bytes(flags)
    sections[3][1] = struct.pack("<II", lo, lo)
    sections[19][1] = bytes(4 * 8)
    # No words to cut: a tree with nothing but its root.
    sections[11][1], sections[12][1] = struct.pack("<II", 1, 1), struct.pack("<I", 0)
    sections[13][1], sections[14][1] = struct.pack("<H", 0), struct.pack("<d", 0.0)
    # Of the phrases only the tone of 一 in the numbers the voice writes out: 100 is yì bǎi.
    offsets = struct.unpack(f"<{len(sections[6][1]) // 4}I", sections[6][1])
    ids = {sections[7][1][x:y].decode(): i for i, (x, y) in enumerate(zip(offsets, offsets[1:]))}
    ends = sorted(ONE)
    labels = [0, ord("一"), *map(ord, ends)]
    sections[15][1] = struct.pack(f"<{len(labels) + 1}I", 1, 2, *[len(labels)] * (len(labels) - 1))
    sections[16][1] = struct.pack(f"<{len(labels)}I", *labels)
    sections[17][1] = struct.pack(f"<{len(labels)}I", NONE, NONE, *range(0, 2 * len(ends), 2))
    sections[18][1] = struct.pack(f"<{2 * len(ends)}H", *(ids[s] for e in ends for s in ONE[e]))
    table, body, at = b"", b"", head + 24 * n
    for ident in sorted(sections):
        width, data = sections[ident]
        table += struct.pack("<IIQQ", ident, width, at + len(body), len(data) // width)
        body += data + bytes(-len(data) % 8)
    rest = table + body
    out = magic + struct.pack("<IIQQ", version, n, head + len(rest), checksum(rest)) + b[32:40] + rest
    open(dst, "wb").write(out)
    print(f"{len(b)} -> {len(out)} bytes")


main(*sys.argv[1:])
