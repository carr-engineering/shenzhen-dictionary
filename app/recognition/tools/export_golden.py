"""Exports golden vectors for the host unit tests from the reference implementations.

Run with the reverse-engineering workspace's Python (LiteRT, numpy, Pillow):

  PYTHONPATH=$SRC/web-ocr/research/python python3.12 tools/export_golden.py $SRC

Writes:
  src/androidInstrumentedTest/assets/testdata/   reference test images and ink drawings (+ reference results)
  src/androidUnitTest/resources/golden/          raw handwriting network output with the reference decoder's answers
"""
import gzip, json, sys
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from ai_edge_litert.interpreter import Interpreter, OpResolverType

src = Path(sys.argv[1])
here = Path(__file__).resolve().parent
data = here.parent / "src/androidInstrumentedTest/assets/testdata"
golden = here.parent / "src/androidUnitTest/resources/golden"
data.mkdir(parents=True, exist_ok=True)
golden.mkdir(parents=True, exist_ok=True)


def load(path):
    return Interpreter(model_path=str(path), experimental_op_resolver_type=OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES)


# ---- test images -------------------------------------------------------------------------------
for name in ["你好世界", "pipeline-columns", "pipeline-mixed", "pipeline-shaded", "pipeline-upside-down", "pipeline-tilted",
             "pipeline-vertical", "pipeline-inverted", "pipeline-blank", "pipeline-page"]:
    Image.open(src / "web-ocr/tests" / f"{name}.png").save(data / ("hello-world-zh.png" if name == "你好世界" else f"{name}.png"), optimize=True)

# A line of look-alike characters: the case the per-character alternatives exist for.
font = ImageFont.truetype("/System/Library/Fonts/STHeiti Medium.ttc", 42)
similar = Image.new("RGB", (640, 180), "white")
draw = ImageDraw.Draw(similar)
draw.text((30, 25), "我已经吃过了", font=font, fill="#202523")
draw.text((30, 100), "未来的土地很大", font=font, fill="#202523")
similar.save(data / "similar.png", optimize=True)

# The reference's sideways test image (it needed a manual rotation there).
Image.open(src / "web-ocr/tests/pipeline-rotated-90.png").save(data / "pipeline-rotated-90.png", optimize=True)

# Tightly set vertical columns, as in a traditionally typeset book: read right to left.
light = ImageFont.truetype("/System/Library/Fonts/STHeiti Light.ttc", 36)
columns = ["春眠不覺曉處處聞啼鳥", "夜來風雨聲花落知多少", "白日依山盡黃河入海流", "欲窮千里目更上一層樓"]
tight = Image.new("RGB", (64 * len(columns) + 60, 10 * 38 + 60), "white")
draw = ImageDraw.Draw(tight)
for ci, column in enumerate(columns):
    x = tight.width - 30 - (ci + 1) * 64 + 14
    for ri, ch in enumerate(column):
        draw.text((x, 30 + ri * 38), ch, font=light, fill="black")
tight.save(data / "vertical-tight.png", optimize=True)

# Horizontal lines with vertical columns beside them (a sign with a notice next to it).
def mixed(name, side="right", ncol=1, pitch=1.05, size=40, gap=70):
    column_font = ImageFont.truetype("/System/Library/Fonts/STHeiti Medium.ttc", size)
    row_font = ImageFont.truetype("/System/Library/Fonts/STHeiti Medium.ttc", 36)
    rows = ["请勿靠近施工现场", "前方道路正在维修", "行人请走左侧通道", "谢谢您的理解配合"]
    cols = ["小心地滑注意安全", "高空作业禁止通行", "佩戴安全帽进入"]
    row_width = int(max(row_font.getlength(r) for r in rows))
    col_width = int(size * 1.6)
    image = Image.new("RGB", (row_width + ncol * col_width + gap + 80, max(int(4 * 36 * 1.7), int(8 * size * pitch)) + 80), "white")
    d = ImageDraw.Draw(image)
    row_x = 40 if side == "right" else 40 + ncol * col_width + gap
    col_x = 40 + row_width + gap if side == "right" else 40
    for i, r in enumerate(rows):
        d.text((row_x, 40 + i * 36 * 1.7), r, font=row_font, fill="#111")
    for c in range(ncol):
        for r, ch in enumerate(cols[c]):
            d.text((col_x + (ncol - 1 - c) * col_width, 40 + r * size * pitch), ch, font=column_font, fill="#111")
    image.save(data / f"{name}.png", optimize=True)


mixed("mixed-right-tight")
mixed("mixed-left-tight", side="left")
mixed("mixed-right-loose", pitch=1.5)
mixed("mixed-near", gap=30, pitch=1.2)
mixed("mixed-2col", ncol=2)
mixed("mixed-3col-loose", ncol=3, pitch=1.4)

# ---- ink: reference drawings, reference features and reference candidates --------------------
sys.path.insert(0, str(src / "native-ink"))
from features import encode  # noqa: E402
from recognizer import single_character_scores, is_han  # noqa: E402

labels = json.loads((src / "native-ink/models/labels.json").read_text())
han = np.array([i for i, c in enumerate(labels) if is_han(c)])
ink = load(src / "native-ink/models/chinese_lstm_4x192.tflite")


def infer(features):
    x = np.asarray(features, np.float32).reshape(-1, 1, 10)
    ink.resize_tensor_input(0, x.shape)
    ink.allocate_tensors()
    ink.reset_all_variables()
    ink.set_tensor(0, x)
    ink.invoke()
    return ink.get_tensor(ink.get_output_details()[0]["index"]).reshape(len(x), -1)


fixtures = json.loads((src / "native-ink/tests/fixtures.json").read_text())
with open(data / "ink-fixtures.txt", "w", encoding="utf-8") as out:
    for f in fixtures:
        features = encode(f["strokes"])
        logits = infer(features)
        scores = single_character_scores(logits)
        ranked = han[np.argsort(scores[han])[-10:][::-1]]
        out.write(f"case {f['expected']} {len(f['strokes'])} {len(features)}\n")
        for stroke in f["strokes"]:
            out.write("stroke " + " ".join(f"{v:g}" for p in stroke for v in p) + "\n")
        out.write("features " + " ".join(repr(float(v)) for v in features.reshape(-1)) + "\n")
        out.write("top " + " ".join(labels[i] for i in ranked) + "\n")
        out.write("scores " + " ".join(repr(float(scores[i])) for i in ranked) + "\n")
        if f["expected"] == "十":
            (golden / "ink-logits.bin.gz").write_bytes(gzip.compress(logits.astype("<f4").tobytes(), mtime=0))
            order = np.argsort(scores)[-40:][::-1]
            (golden / "ink-logits.txt").write_text(
                f"{logits.shape[0]} {logits.shape[1]}\n" + "\n".join(f"{i} {float(scores[i])!r}" for i in order) + "\n", encoding="utf-8")
print("golden vectors written")
