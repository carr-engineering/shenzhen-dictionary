#!/usr/bin/env python3
"""widget_words.py <…-widget.json>: leaves the word widgets of a test copy of the app only words that fit.

Each size of widget reads the day's shuffled deck at its own place (DailyPick, SET-063). The file is
rewritten as a deck of 32 of the app's own rows, dealt so that today every widget gets the word chosen
for it here. The levels must be among the widgets' default ones, HSK 1 to 3.
"""
import datetime
import json
import sys

from word_day import deck

WORDS = {  # the widget's place in SZDictWidget.swift: its word
    0: "朋友",   # small
    1: "快乐",   # medium
    2: "地铁",   # large
    3: "月亮",   # Lock Screen, stacked
    4: "好吃",   # Lock Screen, the line above the clock
    5: "音乐",   # Lock Screen, big characters
}
N, MASK = 32, 0b111


def main(path: str) -> None:
    data = json.load(open(path))
    rows = {r["simp"]: r for r in data["rows"]}
    slot = (datetime.date.today() - datetime.date(1970, 1, 1)).days
    order = deck(slot // N, N, MASK)
    if order[0] == deck(slot // N - 1, N, MASK)[-1]:
        order[0], order[1] = order[1], order[0]
    dealt = [rows["朋友"]] * N
    for place, word in WORDS.items():
        variant, numerator, denominator = 4 * place, 0, 1
        while variant:
            numerator, denominator, variant = numerator * 2 + (variant & 1), denominator * 2, variant >> 1
        dealt[order[(slot % N + numerator * N // denominator) % N]] = rows[word]
    data["rows"] = [{**row, "id": i + 1, "levels": [min(row["levels"])]} for i, row in enumerate(dealt)]
    json.dump(data, open(path, "w"), ensure_ascii=False)


if __name__ == "__main__":
    main(sys.argv[1])
