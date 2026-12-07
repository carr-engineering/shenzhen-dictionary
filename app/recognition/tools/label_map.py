"""Converts a recogniser LabelMap.pb from the ML Kit artifact into the one-label-per-line table.

    python3 label_map.py <LabelMap.pb> <labels.txt>

The file is a protobuf of repeated entries {1: label (string), 2: class index (varint, absent = 0)},
followed by a top-level field 2 holding the index of the CTC blank (equal to the number of labels).
"""
import sys


def varint(data, pos):
    value = shift = 0
    while True:
        byte = data[pos]
        pos += 1
        value |= (byte & 0x7F) << shift
        shift += 7
        if byte < 0x80:
            return value, pos


def entries(data):
    pos = 0
    while pos < len(data):
        tag, pos = varint(data, pos)
        if tag == 0x10:  # blank index
            blank, pos = varint(data, pos)
            yield None, blank
            continue
        assert tag == 0x0A, f"unexpected top-level tag {tag:#x}"
        size, pos = varint(data, pos)
        end = pos + size
        label, index = "", 0
        while pos < end:
            tag, pos = varint(data, pos)
            if tag == 0x0A:
                n, pos = varint(data, pos)
                label = data[pos:pos + n].decode("utf-8")
                pos += n
            elif tag == 0x10:
                index, pos = varint(data, pos)
            else:
                raise ValueError(f"unexpected field tag {tag:#x}")
        yield index, label


def main(source, target):
    table = dict(entries(open(source, "rb").read()))
    blank = table.pop(None, None)
    assert blank in (None, len(table)), f"blank index {blank} is not the label count {len(table)}"
    assert sorted(table) == list(range(len(table))), "class indices are not contiguous"
    labels = [table[i] for i in range(len(table))]
    assert not any("\n" in label for label in labels)
    open(target, "w", encoding="utf-8", newline="").write("\n".join(labels) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:3])
