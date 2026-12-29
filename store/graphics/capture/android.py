#!/usr/bin/env python3
"""Takes the Google Play captures on an Android emulator and renders the images from them.

  ./android.py phone                 every shot, then store/images/play/en-US/phone
  ./android.py tablet10 ocr,grammar  only these shots
  ./android.py all                   every form, one after the other
  LOCALE=zh-Hans ./android.py phone  the Chinese images (zh-Hans or zh-Hant), which have shots of their own

One emulator plays every form: its display is given the form's size and density. It needs an image without
Google Play (`google_apis`), whose date can be set, and a debug build:

  cd app && ./gradlew :androidApp:assembleDirectDebug
  APK=…/androidApp-direct-debug.apk ./android.py phone     installs it first

SERIAL picks the emulator (default emulator-5554). Never a real phone: date, size and theme are changed.
"""
import hashlib
import json
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import quote

import word_day

HERE = Path(__file__).resolve().parent
LOCALE = os.environ.get("LOCALE", "en-US")
CHINESE, TRADITIONAL = LOCALE != "en-US", LOCALE == "zh-Hant"
CAPTURES = HERE.parent / "captures" / LOCALE
SERIAL = os.environ.get("SERIAL", "emulator-5554")
PACKAGE = "engineering.carr.szdict"
ACTIVITY = f"{PACKAGE}/com.szdict.app.MainActivity"
PHOTO = HERE.parent / "assets" / ("ocr-menu-close.jpg" if CHINESE else "ocr-sign-close.jpg")
SYSTEM = {"en-US": "en-US", "zh-Hans": "zh-Hans-CN", "zh-Hant": "zh-Hant-TW"}[LOCALE]
SETTINGS = {
    "dictionary_mode": "mandarin", "ui_language": LOCALE if CHINESE else "en", "camera_auto_save": "false",
    "script.mandarin": "traditional" if TRADITIONAL else "simplified", "voice_language": "en-US" if CHINESE else "zh-CN",
    # Who learns English needs no pinyin.
    "show_pronunciation": "false" if CHINESE else "true", "tone_colors": "false" if CHINESE else "true",
}
# The app's own labels the script looks for.
NAMES = {
    "Select an entry": ("选择词条", "選擇詞條"), "Clear search": ("清空搜索", "清除搜尋"), "Word of the Day": ("每日一词", "每日一詞"),
    "Captured photo": ("已拍摄的照片", "已拍攝的相片"), "Add widget": ("添加小组件", "新增小工具"),
    "Start listening": ("开始聆听", "開始聆聽"),
}


def t(label: str) -> str:
    return NAMES[label][TRADITIONAL] if CHINESE else label


FORMS = {  # width, height, density
    "phone": (1080, 2400, 420),
    "tablet7": (1200, 1920, 320),
    "tablet10": (2560, 1600, 320),
    "foldable": (2208, 1840, 420),
    "desktop": (1920, 1080, 200),
}
# The images that show the foldable closed ('fold-outer' in slides.js) take its outer screen.
FOLDED, FOLDED_SHOTS = (1080, 2092, 420), {"voice", "sentence", "reading"}
SHOTS = ["say", "say-b", "voice", "pronounce", "ocr", "reading", "phrases", "home", "widgets", "widgets-b"] if CHINESE else [
    "hero", "hero-b", "english", "ocr", "voice", "sentence", "entry", "hsk", "grammar", "widgets", "widgets-b"]


def adb(*args: str, binary: bool = False, check: bool = True):
    done = subprocess.run(["adb", "-s", SERIAL, *args], stdin=subprocess.DEVNULL, capture_output=True, check=check)
    return done.stdout if binary else done.stdout.decode(errors="replace").strip()


def sh(command: str, **kw):
    return adb("shell", command, **kw)


def picture() -> bytes:
    return adb("exec-out", "screencap", "-p", binary=True)


def settle(quiet: float = 0.4, limit: float = 10) -> bytes:
    """Waits until two pictures are the same and returns the last one."""
    end, last = time.time() + limit, picture()
    while time.time() < end:
        time.sleep(quiet)
        now = picture()
        if hashlib.md5(now).digest() == hashlib.md5(last).digest():
            break
        last = now
    return last


def tree() -> list[tuple[ET.Element, tuple[int, int, int, int]]]:
    """Every element on the screen, and where it is."""
    text = adb("exec-out", "uiautomator", "dump", "/dev/tty", binary=True).decode(errors="replace")
    root = ET.fromstring(text[text.index("<?xml"):text.rindex("</hierarchy>") + len("</hierarchy>")])
    return [(n, tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))) for n in root.iter("node")]


def nodes() -> list[tuple[str, tuple[int, int, int, int]]]:
    """Every text and description on the screen, and where it is."""
    return [(label, box) for n, box in tree() for label in {n.get("text"), n.get("content-desc")} - {"", None}]


def find(pattern: str, occurrence: int = 0, timeout: float = 8):
    end = time.time() + timeout
    while True:
        hits = [box for label, box in nodes() if re.fullmatch(pattern, label, re.S)]
        if len(hits) > occurrence:
            return hits[occurrence]
        if time.time() > end:
            raise LookupError(f"MISS: {pattern}")


def tap(box, x: float = 0.5, y: float = 0.5) -> None:
    sh(f"input tap {round(box[0] + (box[2] - box[0]) * x)} {round(box[1] + (box[3] - box[1]) * y)}")


def open_link(path: str, dark: bool = False) -> None:
    sh(f"am force-stop {PACKAGE}; cmd uimode night {'yes' if dark else 'no'}")
    sh(f"am start -W -a android.intent.action.VIEW -d 'https://szdict.com{quote(path, safe='/?=')}' -n {ACTIVITY}")
    settle()


def tap_word(word: str, occurrence: int = 0) -> None:
    """The first character of a word in a passage, where each word is a button named "深圳, Shēn zhèn" or "invoice"."""
    tap(find(re.escape(word) + "(, .*)?", occurrence), 0.5 / len(word), 0.65)
    settle()


def open_beside(word: str) -> bool:
    """On a wide screen the list has the entry beside it: shows [word] there instead of an empty half."""
    seen = nodes()
    if not any(label.startswith(t("Select an entry")) for label, _ in seen):
        return False
    # Not the search box, which has the word as well; the word choices lie over the right half, and go first.
    clear = [box for label, box in seen if label == t("Clear search")]
    rows = [box for label, box in seen if label == word and not any(box[1] <= c[1] and box[3] >= c[3] for c in clear)]
    if not rows:
        raise LookupError(f"MISS: {word} in the list")
    middle = min(box[0] for label, box in seen if label.startswith(t("Select an entry")))
    tap(min(rows, key=lambda box: (box[0] < middle * 0.8, box[1])))
    settle(1)
    return True


def entry_page(search: str, link: str) -> None:
    """The entry with its search beside it where there is room for both, and alone on a narrow screen."""
    open_link(f"/zh/search?q={search}")
    settle(1, 20)
    if not open_beside(search):
        open_link(link)
        settle(1)


def hero():
    open_link("/zh")
    if any(label == t("Clear search") for label, _ in nodes()):   # the app opens with its last search
        tap(find(t("Clear search")))
        settle()
        open_link("/zh")
    find(t("Word of the Day"))
    open_beside("火鍋" if TRADITIONAL else "火锅")


def say():
    word = "靠譜" if TRADITIONAL else "靠谱"
    open_link(f"/zh/search?q={word}")
    settle(1, 20)
    open_beside(word)


def reading():
    sh(f"am force-stop {PACKAGE}; cmd uimode night yes")
    mail = "Hi, please find the invoice attached. Payment is due within 30 days. Let me know if you have any questions."
    sh(f"am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{mail}' -n {ACTIVITY}")
    settle(1, 15)
    tap_word("invoice")
    open_beside("invoice")


def hero_b():
    open_link("/yue-hant/word/多謝/do1-ze6", dark=True)
    find("DICT")


def english():
    entry_page("book", "/en/word/book")
    find("book")


def ocr():
    sh(f"am force-stop {PACKAGE}; cmd uimode night no")
    # From the app's own folder: the shell may not hand out the right to read a picture of the gallery.
    sh(f"am start -W -a android.intent.action.SEND -t image/jpeg "
       f"--eu android.intent.extra.STREAM file:///data/data/{PACKAGE}/files/store-sign.jpg -n {ACTIVITY}")
    box = find(t("Captured photo"), timeout=25)
    settle(1.5, 30)   # recognition
    # 步 in 为什么要修手作步道?, or "beetroot" on the menu, at these shares of the photo, which is shown whole in the middle of its frame.
    at = (0.337, 0.515) if CHINESE else (0.411, 0.358)
    scale = min((box[2] - box[0]) / 2200, (box[3] - box[1]) / 2800)
    x, y = (box[0] + box[2]) / 2 + (at[0] - 0.5) * 2200 * scale, (box[1] + box[3]) / 2 + (at[1] - 0.5) * 2800 * scale
    sh(f"input tap {round(x)} {round(y)}")


def voice():
    sh(f"run-as {PACKAGE} sh -c 'mkdir -p files && echo {"en" if CHINESE else "zh"} > files/demo-transcript'")
    try:
        open_link("/voice", dark=True)
        settle(1.5, 15)
        word = "deadline" if CHINESE else "深圳"
        if not any(word in label for label, _ in nodes()):
            tap(find(t("Start listening")))
            settle(1.5, 15)
        tap_word(word, 0 if CHINESE else 1)   # 一九八零年深圳经济特区
        open_beside(word)
    finally:
        sh(f"run-as {PACKAGE} rm -f files/demo-transcript")


def sentence():
    open_link("/zh/search?q=我想去深圳湾公园看日落", dark=True)
    tap_word("深圳")
    open_beside("深圳")


def entry():
    entry_page("深圳市", "/zh-hans/word/深圳市/shen1-zhen4-shi4")
    find("DICT")


def hsk():
    open_link("/zh/hsk/1")
    open_beside("爱")


def grammar():
    open_link("/zh/grammar/expressing-completion-with-le-wdoamd", dark=True)


LAUNCHER = "com.google.android.apps.nexuslauncher"
WORDS = ["快乐", "朋友", "地铁"]   # for the word widgets, in the order they are placed; short, so nothing is cut off


def root_write(data: bytes, path: str, owner: str) -> None:
    with tempfile.NamedTemporaryFile() as file:
        file.write(data)
        file.flush()
        adb("push", file.name, "/data/local/tmp/store-file")
    sh(f"cp /data/local/tmp/store-file {path}; chown {owner} {path}; chmod 660 {path}; restorecon {path}")


def place(columns: int, rows: int) -> list[tuple[str, int, int, int, int]]:
    """Our widgets on a page of this many cells: receiver, x, y, width and height."""
    word, random = "HskMaterialWidgetReceiver", "RandomWordWidgetReceiver"   # both take their colours from the wallpaper
    if columns >= 6:   # a wide screen
        return [(word, 0, 1, 3, 2), (word, 3, 1, 3, 2), (word, 0, 3, 3, 2), (random, 3, 3, 1, 1)]
    return [(word, 0, 1, 4, 2), (word, 0, 3, 3, 2), (random, 3, 3, 1, 1)]


def widgets():
    """The Home Screen with only our widgets on it.

    The launcher keeps its page in a database, one for each grid. Our widgets go in as if restored from a
    backup: the launcher then binds them itself, and asks for each word widget's settings as it does for a user.
    """
    sh(f"am force-stop {PACKAGE}; cmd uimode night no; am start -W -n {ACTIVITY}")   # a stopped app's widgets are greyed out
    settle()
    sh("input keyevent HOME")
    settle(1)
    folder = f"/data/data/{LAUNCHER}/databases"
    prefs = adb("exec-out", f"cat /data/data/{LAUNCHER}/shared_prefs/com.android.launcher3.prefs.xml", binary=True).decode()
    name = re.search(r'"migration_src_db_file">([^<]+)', prefs).group(1)
    columns, rows = map(int, re.search(r'"migration_src_workspace_size">(\d+),(\d+)', prefs).groups())
    print(f"{name}: {columns} by {rows}")
    owner = sh(f"stat -c %U:%G {folder}/{name}")
    placed = place(columns, rows)
    words = WORDS[:sum(receiver.startswith("Hsk") for receiver, *_ in placed)]
    # The dock's app suggestions come from here.
    sh(f"pm disable-user --user 0 com.google.android.as; rm -f /data/data/{LAUNCHER}/files/*_predictions.xml", check=False)
    with tempfile.TemporaryDirectory() as local:
        file = Path(local) / "launcher.db"
        sh(f"am force-stop {LAUNCHER}")
        file.write_bytes(adb("exec-out", f"cat {folder}/{name}", binary=True))
        db = sqlite3.connect(file)
        db.execute("DELETE FROM favorites")
        for i, (receiver, x, y, width, height) in enumerate(placed):
            db.execute("INSERT INTO favorites (_id, container, screen, cellX, cellY, spanX, spanY, itemType, appWidgetId, "
                       "appWidgetProvider, restored) VALUES (?, -100, 0, ?, ?, ?, ?, 4, -1, ?, 1)",
                       (i + 1, x, y, width, height, f"{PACKAGE}/com.szdict.app.integration.widget.{receiver}"))
        db.commit()
        db.close()
        sh(f"am force-stop {LAUNCHER}; rm -f {folder}/{name}-wal {folder}/{name}-shm {folder}/{name}-journal")
        root_write(file.read_bytes(), f"{folder}/{name}", owner)
    sh("input keyevent HOME")
    settle(1)
    for _ in words:   # each word widget waits for its settings: HSK 1-3, daily
        unset = [box for n, box in tree() if n.get("class", "").endswith("PendingAppWidgetHostView")]
        if not unset:
            break
        tap(unset[0])
        tap(find(t("Add widget")))
        time.sleep(2)
        settle(1)
    short_words(words)
    sh("input keyevent HOME")


def short_words(words: list[str]) -> None:
    """Gives the word widgets these words: the app keeps the word of each until the next day, so this swaps what it kept."""
    path = f"/data/data/{PACKAGE}/shared_prefs/hsk_widget_rows.xml"
    apk = sh(f"pm path {PACKAGE}").splitlines()[0].removeprefix("package:")
    deck = json.loads(adb("exec-out", f"unzip -p {apk} assets/data/mandarin-widget.json", binary=True))
    rows = {row["simp"]: row for row in deck["rows"]}
    root = ET.fromstring(adb("exec-out", f"cat {path}", binary=True))
    kept = sorted(root.iter("string"), key=lambda e: int(e.get("name").removeprefix("row_")))
    if len(kept) < len(words):
        raise LookupError(f"MISS: {len(words) - len(kept)} word widgets are not set up")
    for element, word in zip(kept[-len(words):], words):
        key = element.text.split("\n", 1)[0]
        element.text = key + "\n" + json.dumps(rows[word], ensure_ascii=False)
    owner = sh(f"stat -c %U:%G {path}")
    sh(f"kill -9 $(pidof {PACKAGE})", check=False)   # not force-stop, which greys the widgets out
    root_write(ET.tostring(root, encoding="utf-8", xml_declaration=True), path, owner)
    sh(f"am broadcast -a com.szdict.app.action.WIDGET_REFRESH "
       f"-n {PACKAGE}/com.szdict.app.integration.widget.HskBigCharacterWidgetReceiver")
    time.sleep(4)


def wallpaper(colour: str) -> bool:
    """Whether it changed. Our own sky behind the widgets, which colours them as well (Material You). The system reads its wallpaper
    when it starts, so it is started again."""
    picture = HERE.parent / "assets" / f"android-sky-{colour}.jpg"
    folder, mark = "/data/system/users/0", hashlib.md5(picture.read_bytes()).hexdigest()
    if sh(f"cat {folder}/store-sky", check=False) == mark:
        return False
    adb("push", str(picture), "/data/local/tmp/store-sky")
    sh("wm size reset; wm density reset; stop")   # stopped while its files change
    sh(f"rm -f {folder}/wallpaper_info.xml")   # else it keeps the colours of the picture before
    for name in ("wallpaper_orig", "wallpaper"):
        sh(f"cp /data/local/tmp/store-sky {folder}/{name}; chown system:system {folder}/{name}; chmod 600 {folder}/{name}; restorecon {folder}/{name}")
    sh(f"echo {mark} > {folder}/store-sky")
    restart()
    return True


def english_word(word: str):
    return lambda: entry_page(word, f"/en/word/{word}")


TAKE = {"say": say, "say-b": english_word("reliable"), "pronounce": english_word("comfortable"), "phrases": english_word("attention"),
        "reading": reading, "home": hero, "hero": hero, "hero-b": hero_b, "english": english, "ocr": ocr, "voice": voice, "sentence": sentence, "entry": entry,
        "hsk": hsk, "grammar": grammar, "widgets": widgets, "widgets-b": widgets}


def restart() -> None:
    sh("setprop sys.boot_completed 0; stop; start")
    end = time.time() + 90
    while sh("getprop sys.boot_completed", check=False) != "1" and time.time() < end:
        time.sleep(2)
    time.sleep(5)


def write_settings() -> None:
    """The app's settings file (Preferences DataStore): a protobuf map of names to strings."""
    def field(number: int, body: bytes) -> bytes:
        assert len(body) < 128
        return bytes([number << 3 | 2, len(body)]) + body
    data = b"".join(field(1, field(1, k.encode()) + field(2, field(5, v.encode()))) for k, v in SETTINGS.items())
    folder = f"/data/data/{PACKAGE}/files/datastore"
    owner = sh(f"stat -c %U:%G /data/data/{PACKAGE}")
    sh(f"am force-stop {PACKAGE}; mkdir -p {folder}; chown {owner} {folder}; restorecon {folder}")
    root_write(data, f"{folder}/settings.preferences_pb", owner)


def prepare() -> None:
    if sh("getprop ro.kernel.qemu") != "1" and "emulator" not in sh("getprop ro.build.characteristics"):
        raise SystemExit(f"{SERIAL} is not an emulator")
    adb("root")
    adb("wait-for-device")
    if apk := os.environ.get("APK"):
        adb("install", "-r", "-g", apk)
    if sh("getprop persist.sys.locale") not in (SYSTEM, "" if SYSTEM == "en-US" else SYSTEM):   # the Home Screen's date
        sh(f"setprop persist.sys.locale {SYSTEM}")
        restart()
    write_settings()
    for grant in ("CAMERA", "RECORD_AUDIO"):
        sh(f"pm grant {PACKAGE} android.permission.{grant}", check=False)
    adb("push", str(PHOTO), "/data/local/tmp/store-sign.jpg")
    sh(f"chmod 644 /data/local/tmp/store-sign.jpg; run-as {PACKAGE} sh -c 'mkdir -p files && cp /data/local/tmp/store-sign.jpg files/'")
    with tempfile.TemporaryDirectory() as folder:   # the day whose Word of the Day is 火锅, at noon
        path = sh(f"pm path {PACKAGE}").splitlines()[0].removeprefix("package:")
        db = Path(folder) / "mandarin.db"
        db.write_bytes(adb("exec-out", f"unzip -p {path} assets/data/mandarin.db", binary=True))
        day = word_day.day(str(db), "火锅")
    sh("settings put global auto_time 0; setprop persist.sys.timezone UTC")
    sh(f"date -u @{day * 86400 + 43200}")
    # 12:00, a full battery and no notifications in the status bar.
    sh("settings put global sysui_demo_allowed 1; settings put global window_animation_scale 0; "
       "settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")


def status_bar() -> None:
    for command in ("exit", "enter", "clock -e hhmm 1200", "battery -e level 100 -e plugged false",
                    "network -e wifi show -e level 4 -e fully true", "network -e mobile hide", "notifications -e visible false"):
        sh(f"am broadcast -a com.android.systemui.demo -e command {command}")


def main() -> None:
    wanted = sys.argv[1] if len(sys.argv) > 1 else ""
    forms = list(FORMS) if wanted == "all" else [wanted]
    if not set(forms) <= set(FORMS):
        raise SystemExit(__doc__)
    shots = sys.argv[2].split(",") if len(sys.argv) > 2 else SHOTS
    prepare()
    missed = []
    try:
        for form in forms:
            screen = None
            for shot in shots:
                if shot == "widgets-b" and form != "phone":
                    continue
                # Two colours in each image: the phone has both, a larger device is blue beside the first phone.
                if shot.startswith("widgets") and wallpaper("dawn" if form == "phone" and shot == "widgets" else "blue"):
                    screen = None
                wanted_screen = FOLDED if form == "foldable" and shot in FOLDED_SHOTS else FORMS[form]
                if wanted_screen != screen:
                    screen = width, height, density = wanted_screen
                    sh(f"wm size {width}x{height}; wm density {density}; settings put system accelerometer_rotation 0; settings put system user_rotation 0")
                    time.sleep(2)
                    status_bar()
                try:
                    TAKE[shot]()
                except LookupError as error:
                    missed.append(f"{form} {shot}: {error}")
                    print(missed[-1])
                status_bar()   # just after a start the real Wi-Fi arrives late, beside the one set above
                png = settle()
                got = int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")
                if got != (width, height):
                    raise SystemExit(f"{form} {shot} is {got}, not {(width, height)}")
                (CAPTURES / form).mkdir(parents=True, exist_ok=True)
                (CAPTURES / form / f"{shot}.png").write_bytes(png)
                print(f"SAVED: {form} {shot}", flush=True)
    finally:
        sh("wm size reset; wm density reset; am broadcast -a com.android.systemui.demo -e command exit", check=False)
    subprocess.run([str(HERE.parent / "render.sh"), *forms, "feature"], check=True)
    if missed:
        raise SystemExit("Some shots missed a step: see MISS above.")


if __name__ == "__main__":
    main()
