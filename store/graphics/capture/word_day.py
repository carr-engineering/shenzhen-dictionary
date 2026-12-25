#!/usr/bin/env python3
"""word_day.py mandarin.db 火锅: the day (since 1970-01-01) whose Word of the Day is that word.

The app's own pick (DailyPick.kt, all levels, once a day), so the captures show the same word
whatever the HSK list holds. The nearest day from 2026-01-01 on is printed.
"""
import sqlite3
import sys

M = (1 << 64) - 1
GOLDEN = 0x9E3779B97F4A7C15


def splitmix64(x: int) -> int:
    z = (x + GOLDEN) & M
    z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & M
    z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & M
    return z ^ (z >> 31)


def deck(cycle: int, n: int, mask: int = 0x7F) -> list[int]:
    order, seed = list(range(n)), (cycle & M) ^ (mask << 32) ^ (24 << 40)
    for k, i in enumerate(range(n - 1, 0, -1)):
        j = splitmix64((seed + k * GOLDEN) & M) % (i + 1)
        order[i], order[j] = order[j], order[i]
    return order


def day(db: str, word: str, start: int = 20454) -> int:
    con = sqlite3.connect(f"file:{db}?immutable=1", uri=True)
    ids = [r[0] for r in con.execute("SELECT DISTINCT entry_id FROM hsk_row ORDER BY entry_id")]
    want = {r[0] for r in con.execute("SELECT id FROM entry WHERE simp = ?", (word,))}
    places = {i for i, e in enumerate(ids) if e in want}
    if not places:
        raise SystemExit(f"{word} is not an HSK word")
    n, cycle = len(ids), start // len(ids)
    while True:
        order = deck(cycle, n)
        # The first two places of a cycle may be swapped in the app, so they are left out.
        for position in range(2, n):
            if order[position] in places and cycle * n + position >= start:
                return cycle * n + position
        cycle += 1


if __name__ == "__main__":
    print(day(sys.argv[1], sys.argv[2]))
