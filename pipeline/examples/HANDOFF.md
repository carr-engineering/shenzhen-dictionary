# Handoff: example sentences for the HSK words

State on 2027-01-02. Read `FEEDBACK.md` and `EDITORIAL.md` in this folder first.

## Goal

Every CC-CEDICT meaning of every HSK word gets one or more example sentences for the Shenzhen Dictionary app, later
also for its flashcards. Order: the rest of HSK 1, then the higher levels.

## Done

- 15 of the 300 HSK 1 words, all reviewed by the user: 吃 茶 不客气 叫 哪里 想 两 很 了 东西 请 会 家 先生 便宜.
- 103 sentences for all 66 of their CC-CEDICT meanings. 86 are exactly as the user reviewed them. 17 were changed or
  added afterwards from the feedback; an AI reviewer has read them, the user has not. The words still count as reviewed.
- No native speaker has read them. Nothing is in the app, and nothing in this folder is committed.

## Files

- `hsk1.yaml`: the sentences. Add new words at the end.
- `reviewed.json`: what the user has reviewed, word by word and sentence by sentence. Written by `check.py` only.
- `check.py`: levels, pinyin, exact CC-CEDICT meanings, length, dialogue form, review state.
- `page.py`: the review page. It opens on "To review", with a switch to all words.

It needs the built dataset `pipeline/out/mandarin.db`, which is not in git.

## For each batch

1. `uv run pipeline/examples/check.py --next 10` lists the next words with their exact meanings.
2. Write the sentences, with `id: NEW`. Notes are for the user only, so go through them with rule 5 of `FEEDBACK.md`.
3. `uv run pipeline/examples/check.py --ids`, until there are 0 errors.
4. Have a separate agent review the new sentences, without your reasons: natural Chinese, readings, the right meaning,
   the English alone, facts in notes. It has found real mistakes every time, so never skip it. Correct and check again.
5. Build the page and show it to the user:
   `uv run pipeline/examples/check.py --out work/examples/ex.json && python3 pipeline/examples/page.py work/examples/ex.json work/examples/index.html`
6. Put the user's comments into the sentences and, as rules, into `FEEDBACK.md`.
7. Only when the user says a word is reviewed: `uv run pipeline/examples/check.py --reviewed WORD WORD`.

A reviewed sentence that is changed later counts as not reviewed again, without anybody marking it.

The page so far is the private artifact https://claude.ai/artifact/AMBeu5xNUxUpPHjiMDiC3E. Update it if your account
owns it; otherwise make a new private one.

## Open

- The CC-CEDICT gloss "to order" of 叫 can mean a taxi or a command; there is a sentence for each.
- 哪里 as "how could I…?" (我哪里有时间！) is important, but no CC-CEDICT meaning covers it, so it has no sentence.
- 对不起 is answered with 没关系, not 不客气: give 没关系 a dialogue that shows it.
- Other readings are separate dictionary entries and not done: 会 kuài, 便宜 biànyí.
- The app should show CC-CEDICT's labels ("dialect", "polite"), since notes are hidden.
- For a native speaker: is 我不想他来 or 我不想让他来 better? is 叫 for "by" fine everywhere? Is 先生 for a doctor still said by older people? Is 家父 still said aloud?
- How sentences get into the dataset and the app is not designed yet.
