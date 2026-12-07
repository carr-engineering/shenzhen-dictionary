"""Schema-less dump of a protobuf file (ML Kit's .binarypb / .bincfg pipeline configs).

  python3 pbdump.py <file> [...]

Length-delimited fields are shown as a nested message when they parse as one, else as text or hex.
32-bit fixed fields are shown as float, 64-bit as double.
"""
import struct, sys


def varint(b, i):
    v = s = 0
    while True:
        c = b[i]; i += 1
        v |= (c & 0x7F) << s; s += 7
        if c < 0x80:
            return v, i


def parse(b):
    i, out = 0, []
    while i < len(b):
        key, i = varint(b, i)
        f, w = key >> 3, key & 7
        if f == 0:
            raise ValueError
        if w == 0:
            v, i = varint(b, i)
        elif w == 1:
            v = struct.unpack_from("<d", b, i)[0]; i += 8
        elif w == 5:
            v = struct.unpack_from("<f", b, i)[0]; i += 4
        elif w == 2:
            n, i = varint(b, i)
            if i + n > len(b):
                raise ValueError
            v = b[i:i + n]; i += n
        else:
            raise ValueError
        out.append((f, w, v))
    return out


def show(b, depth=0):
    for f, w, v in parse(b):
        pad = "  " * depth
        if w != 2:
            print(f"{pad}{f}: {v:.6g}" if isinstance(v, float) else f"{pad}{f}: {v}")
            continue
        text = None
        try:
            text = v.decode("utf-8")
            if not all(c.isprintable() or c in "\n\t" for c in text):
                text = None
        except UnicodeDecodeError:
            pass
        nested = None
        if len(v) > 1 and not (text and (text.replace("_", "").replace("/", "").replace(".", "").replace("-", "").isalnum())):
            try:
                nested = parse(v)
            except (ValueError, IndexError, struct.error):
                pass
        if nested:
            print(f"{pad}{f} {{")
            show(v, depth + 1)
            print(f"{pad}}}")
        elif text is not None:
            print(f"{pad}{f}: {text!r}")
        else:
            print(f"{pad}{f}: 0x{v.hex()}")


for path in sys.argv[1:]:
    print(f"==== {path.split('mlkit-google-ocr-models/')[-1]}")
    show(open(path, "rb").read())
