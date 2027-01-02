# The user's feedback, as rules

Everything the user has said about the sentences, 2027-01-01 and 2027-01-02. Check every new sentence against this
list before the review. Add to it after each round; `EDITORIAL.md` has the full guide.

## Meanings and levels

1. **Every CC-CEDICT meaning gets its own sentence**, with the dictionary's exact text and order. Nothing merged,
   reworded, left out or added. ("That's the entire point.")
2. **Never make up a level.** Levels are copied from the HSK syllabus, for a word or a part of speech. Single meanings
   have none.
3. **One sentence is not enough when the meaning is used in several areas.** Show another area: 吃 "to absorb" has oil
   and ink, 吃 "to destroy" has chess and companies. Do this above all when the first sentence is from a narrow field.

## What the sentence has to carry

4. **Notes are not shown in the app.** They are only for the user while reviewing. A learner sees the sentence, pinyin
   and English, nothing else.
5. **So important information gets its own sentence**: a disambiguation, a trap, an insult, a contrast with a near word.
   小东西 is fond, but 他真不是东西！ is an insult, so both are there. Before finishing a word, read each note and ask:
   would a learner make a mistake without this? If yes, write the sentence.
6. **Put the useful detail into the sentence itself** where it fits: 红茶 and not just 茶.

## Chinese

7. **One line, never a line break.** Write for that limit (16 characters with punctuation); don't squeeze a longer idea.
8. **One form for dialogue**: two turns, each in quotation marks: “你去不去？”“我想一下。”
9. **Clear at first reading.** 茶里有牛奶，爸爸说这不是茶 was confusing: the reader has to guess the point. A joke that
   needs explaining goes.
10. Near the learner's level, not complex, focused on the one word, in a situation where people really use it.
    Funny without trying too hard.

## English

11. **It must mean something on its own.** "She said 'sorry' and I said 'you're welcome'. I'm learning Chinese." did not.
12. **Add nothing that the Chinese doesn't say.** 妈妈 is "Mum", not "your mum", when no 你 is there.

## Process

13. Correctness comes first, and it is hard: script, then an independent AI review, for every batch.
14. **Words the user has reviewed are marked** in `reviewed.json`. Show the user only the words that are not.
