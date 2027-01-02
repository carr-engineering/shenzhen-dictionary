# Example sentences: editorial guide

Every meaning of a dictionary word gets one or more sentences that teach **that word in that meaning**.
Tried on fifteen HSK 1 words (`hsk1.yaml`). The user's own feedback is in `FEEDBACK.md` and comes first.

## Before writing, answer three questions

1. Where will a learner go wrong? (两 or 二, 想 as "want" or "miss", 是 before an adjective)
2. When does a Chinese speaker really say this, and to whom?
3. Is there something worth knowing about the word: culture, history, a trap?

## Meanings

- The meanings are those of CC-CEDICT: its own text, its own order. Every one gets at least one sentence of its own.
  None is merged, renamed, added or left out, also when two are close ("thing", "stuff").
- Where two meanings are close, choose a sentence whose English naturally uses that CC-CEDICT word.
- When a meaning is used in several areas, give each area a sentence.

## Levels

- A level is only ever copied from the HSK syllabus, never estimated. The syllabus gives levels to words, and for some
  words to a part of speech (叫 is HSK 1 as a verb, HSK 4 as a preposition). It gives none to single meanings.

## Sentences

- **One lesson per sentence.** If it teaches two things, write two sentences.
- **Something people say.** No sentence that exists only to hold the word.
- **Words at or below the headword's level.** At most two harder words, listed with their meaning and syllabus level.
  A rare exception is set on the sentence with `max_hard: 3`.
- **One line.** At most 16 characters, punctuation included: what fits one line of the app on a phone. Never a line
  break. If an idea needs more, find another idea; don't squeeze it.
- **The sentence shows the meaning.** Swapping in another verb or noun should break it: 我买了三个苹果，吃了两个.
- **The sentences of a meaning differ**: another situation, pattern or speaker, never the same one with a new noun.
- **The first sentence is the plainest.** Jokes come second.
- **Everyday China**: food, family, work, weather, phones, bargaining. Not textbook tourists.
- **Funny when it comes by itself.** The humour is in a situation people recognise, never in wordplay that needs
  explaining. One smile per word is plenty. Nobody is the butt of the joke for who they are.
- Standard Mandarin that is fine everywhere. Regional, old-fashioned, rude or very informal use must show in the
  sentence or its English.
- **Read it once without the spaces.** If the first half can be taken another way (我的包子叫弟弟…, "my baozi is called
  Little Brother"), rewrite it.
- The Chinese must carry everything the English says. "He turns up late" needs 才, not just a time.
- Avoid politics, brands, real people, and anything that will be dated in five years.

## Dialogue

- Two turns, one for each speaker, never more: “你去不去？”“我想一下。”
- Each turn is in quotation marks, and the second follows the first directly. No dashes, names, A and B, or line breaks.
- English has the same form: "Are you going?" "Let me think about it."
- The headword is in at least one turn, and the two turns make sense without knowing who speaks.
- Use a dialogue only when the word needs an answer to be understood. Otherwise write a plain sentence.

## English

- Read the English alone. If someone who knows no Chinese would ask "what does that mean?", the sentence is wrong,
  not only the translation.
- What an English speaker would say there, not word for word. Add nothing that the Chinese does not say.
- Two Chinese words that a sentence contrasts must not become one English word: 会 is "know how to" beside 能 "can".

## Notes

- **The app does not show notes.** They are context for the reviewer. Anything a learner needs to avoid a mistake must
  be a sentence of its own.
- Optional, at most three short sentences. A note must help the learner say or understand something.
- Say what to do, and what goes wrong otherwise.
- "Never" and "always" only when there is no exception. Look for one first, also in our own other sentences.
- Don't explain a word by its characters unless a source supports it.
- Customs are "often" or "many people", not "the Chinese always".
- A word history is stated as fact only with a source. Popular stories are called stories.

## Correctness

A sentence goes into the app only when all of these have passed.

1. `check.py`: word levels, every reading against the dictionary, headword present, links to CC-CEDICT meanings.
2. An independent review that sees the sentences without the writer's reasons: natural, right meaning, right English,
   right facts.
3. The user reviews the word (`check.py --reviewed`, kept in `reviewed.json`).
4. A native speaker reads it. Machine checks do not replace this.

## Format (`hsk1.yaml`)

- `zh` is cut into words with spaces; the spaces are not shown. `py` has one reading per word, numbered, in
  dictionary tones (不 is always bu4, 一 always yi1: the app makes the tone changes).
- Traditional is made by OpenCC; `trad` overrides it where that is wrong.
- `cedict` is the exact CC-CEDICT text, so a new release cannot move a link unnoticed.
- `syllabus` appears only where the HSK syllabus gives that part of speech a level of its own.
- `id` is random, given once and never reused. Flashcards can refer to it.
