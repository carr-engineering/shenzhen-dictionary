# 10 — Learning: history, lists, known words, flashcards

What the app keeps about the user's own learning (user decision 2027-01-02, after the technical brief of that day).
Everything here stays on the device. Android and iOS have all of it; the Web has the search history and the HSK level only,
because browsers may delete a site's data (Safari after seven days of use without a visit).

## 1. The data

`USER-001` `[MUST]` The user's data is apart from the dictionaries, so that a dictionary update never touches it: one database file,
`user/user.db`, on Android and iOS. It is read once at the start and kept in memory; screens read the memory, never the file.

`USER-002` `[MUST]` Every tap is written at once, in one transaction, in the order of the taps. Killing the app after a tap loses nothing. A full
copy is made once a day and the newest three are kept; a damaged file is set aside and the newest copy used. A file written by a newer
version of the app is never changed by an older one.

`USER-003` `[MUST]` The HSK level, the points that make a word known, the history switch and the default lists are kept in the same file, so that a
backup has them.

`USER-004` `[MUST]` Words are stored by their natural key (`DATA-014`) with both spellings and the reading as text, never by entry number. After a
dictionary update each key is looked up. A key that is gone is replaced by the first of these that finds exactly one entry: the same
characters with a reading that differs in tones or capitals only; the same characters; the same reading and the characters of one script.
Otherwise the word stays with its text and the note `No longer in the dictionary`. Merged rows keep the newest mark, the larger number of
points and the flashcard answered last.

`USER-005` `[MUST]` On the Web the search history is in IndexedDB, a record for each search, so that two tabs do not overwrite each other.

`USER-006` `[MUST]` Android backs up `user.db` and nothing else, to the cloud and to a new phone; on iOS it is part of the device backup.

`USER-010` `[MUST]` **Your data** in Settings has `Export`, `Import` and `Delete everything`. The export is one JSON file,
`szdict-<date>.json`, the same for Android and iOS: lists, marks, points, finished chapters, decks, flashcards with every answer, the HSK level,
and for each book its place, progress and fingerprint (not the book). The search history is left out, because others may see the file.

`USER-011` `[MUST]` An import first shows what the file holds and then adds it. It deletes nothing, and importing a file twice changes nothing. The
newest mark, the larger number of points and the flashcard answered last win; lists and decks with the same name are joined. A new deck
keeps its settings and its lists; the main deck takes over the settings of the file only when the flashcards were not set up here. A book's place
applies as soon as the same book is in the library, and the place read last wins.

`USER-012` `[MUST]` `Delete everything` asks first and cannot be undone.

## 2. Search history

`HIST-001` `[MUST]` There is no search button, so the app decides what a search is: the most complete version. A text counts once its results were on
screen for one second, or when a result is opened or Search is pressed. While the text grows it stays one search; the longer text
replaces the shorter. Deleting adds nothing; something different typed afterwards is a new search. A text without results is not kept.

`HIST-002` `[MUST]` Opening a result ends the search. The same text again moves to the top. Texts are cut at 500 characters.

`HIST-003` `[MUST]` `Keep search history` and `Delete all` are on the history page and in Settings. Switching it off with a history there asks whether
to delete it.

`HIST-004` `[MUST]` The newest 1,000 searches and 1,000 opened words of each dictionary are kept.

`HIST-005` `[MUST]` A word whose page was opened is kept in a list of its own.

`HIST-006` `[MUST]` The `History` page, opened from its card (`SRCH-116`), has the tabs `Searches` and `Words`, grouped by day. A tap repeats the search or opens
the word; each row can be deleted alone, with undo. Swiping sideways changes the tab. As the list
scrolls up the top bar folds away and the tabs stay; scrolling down brings it back, as on the HSK page (`HSK-011`).

## 3. Saved words and lists

`LIST-001` `[MUST]` Two lists are always there, `My words` and `My sentences`. Lists the user makes take both.

`LIST-002` `[MUST]` Every word card and word page has a star. A tap saves to the default list at once; a long press opens the lists, where each can be
switched on or off and a new one made. The message names the word and the list, with `Change`. A count
of words counts cards: 裏 and 裡 are one word in Simplified.

`LIST-003` `[MUST]` A sentence has a star wherever it can be heard and copied. It is stored as text with the place it came from.

`LIST-004` `[MUST]` The `Saved` page shows every list as a shelf with what was saved last.

`LIST-005` `[MUST]` The page of a list shows the cards the rest of the app shows. Its menu renames or deletes it, makes it the default and switches
`Use for flashcards`, which is on at first for lists with words.

`LIST-006` `[MUST]` Deleting a list deletes its entries and no marks, and can be undone.

`LIST-008` `[MUST]` A group of words, such as the new ones of a chapter, goes into a list in one step. Words it has are skipped; the step can be undone.

## 4. Known words

`KNOW-001` `[MUST]` Four sources say whether a word is known. Each keeps its own data and none changes another. The first with an answer decides: the
user's own mark; the flashcards; the HSK level or reading, one of which is enough; else not known.

`KNOW-002` `[MUST]` Every word card and word page has a tick that shows the result. A tap sets the user's own mark to the opposite.

`KNOW-003` `[MUST]` A long press on the tick says why and offers `Let the app decide`, which removes the mark. The flashcards say `known` once a word is
expected to last 21 days, and `not known` when the last answer was wrong. A card taken out of the flashcards no longer says `not known`.

`KNOW-004` `[MUST]` Only the HSK level is stored, never a row for each word of it. Lowering it therefore leaves every other source as it was.

`KNOW-005` `[MUST]` A card that stands for several entries is known when every different word behind it is. Entries that the dictionary calls a
mere variant do not count. For the HSK level the card is one word. A tap marks, and a star saves, all entries of the card.

`KNOW-006` `[MUST]` Readings above texts are for words the user does not know (`SET-030`). Words outside HSK count by their hardest character unless the
second switch says otherwise; this changes the readings only, not the tick.

`KNOW-010` `[MUST]` **Reading.** `Mark chapter as complete` at the end of a chapter gives each different word in it one point. Scrolling to the end gives none, nor does
opening a word. Ten points make a word known; Settings offer 5, 10, 20 and never. Names, words missing from the dictionary and words whose
reading is not certain get none.

`KNOW-011` `[MUST]` The same text counts once a day, however it is divided. On that day the button says `Chapter completed` and shows the words again; from
the next day on it says `Mark as reread`, under `Chapter completed`.

`KNOW-012` `[MUST]` After it comes a summary with `New words`, `Seen again` (`Read 4 times, 6 to go`), `Now known` and `Already known`, `Add all to a list` for each
group, undo, and the next chapter.

`KNOW-013` `[MUST]` Deleting a book keeps the points.

## 5. Flashcards

`CARD-001` `[MUST]` `Flashcards` is a destination on Android and iOS (`PROD-050`). Its page shows the deck's cards for today, one button, and the progress. Its title and the
button for the deck's settings are part of it and scroll away under the status bar (`GLB-071`).
There is one main deck from the start. Flashcards never change marks, lists or points.

`CARD-002` `[MUST]` **Sources.** Lists, each of which feeds one deck or none; the HSK levels after the user's; and the most used words they do not
know, in HSK or not. HSK is on for every level, common words from HSK 6 on. Sentences never become cards.

`CARD-003` `[MUST]` **New words**, five a day at first: words from lists before the others, then a word of HSK and a common one in turn, each the most used
first. Known words are not offered, except a word in a feeding list, which only the user's own tick keeps out. With the level HSK 7–9 that
level alone keeps no word out. Names, pairs such as 一个 and words labelled vulgar or derogatory are left out of the common words.

`CARD-004` `[MUST]` A started card stays in review when its word becomes known. A card from a list leaves with the word's last feeding list and
comes back with it.

`CARD-005` `[MUST]` **Removing.** From the card's menu once the answer is given, or from `Words in this deck`, one or several, with undo. The memory is kept, and
the same page brings words back.

`CARD-006` `[MUST]` Decks are never joined: each has its own words and its own place. With more than one, the name of the deck is a menu.

`CARD-007` `[MUST]` The first time, one page asks for the sources, the new words a day and the way to answer, and says how many cards that makes.

`CARD-010` `[MUST]` **A round** ends when every card was right. A missed card returns two cards later. The round is stored after every answer and goes on
after a restart, on the same day.

`CARD-011` `[MUST]` The card shows all meanings, and the part of speech where the dictionary has it (words of HSK). Where a meaning
quotes the word itself, the question shows `～` in its place. An empty or unfinished answer is not
judged; a line says what is missing. Every spelling of the entry is right. A word with the same meaning gets `… is close. This card wants
another word`.

`CARD-012` `[MUST]` The user writes, types or says the word; the switch is on the answer field. After writing or typing comes the reading: a wrong tone
is a note, unless tones must be right. The tone keys
under the field show the shape of each tone; in Mandarin a key puts the mark on the syllable before the caret, in Cantonese the digit.

`CARD-013` `[MUST]` **After a mistake** the user writes the word stroke by stroke and then says it from memory. Each step can be switched off; picking from
four can be added. Every step can be skipped.

`CARD-014` `[MUST]` `I was right` turns a mistake into a right answer.

`CARD-015` `[MUST]` Saying a word wrong is never a mistake: the app says what was off without naming the tone, and the next try counts. After three
tries that were not right it shows the shape of each tone, after five also the pinyin and the recording; a word said only then comes back the next
day. A single character is not judged alone; after a mistake it is said in a common word. What only
could be better (`VOICE-104`) counts as right, and the answer names it.

`CARD-016` `[MUST]` Every way to answer says how many characters the word has, or none does: `Show the number of characters`, on by default. Off, the
handwriting page starts with one box and adds the next. Words with letters in them, as T恤, always show their boxes.

`CARD-020` `[MUST]` **Dates** come from FSRS-6 with its published parameters, in whole days: right 2, 11 and 46 days, for a word remembered at 90 %. Settings
offer 80 and 95 % as `Less often` and `More often`.

`CARD-021` `[MUST]` Right is Good, also after several tries at saying it. `I already knew this` on a new word is Easy, 8 days, and sets no tick. Right
characters with the reading shown are Hard, the next day. Wrong or `I don't know` is Again. An answer counts for all entries of the card.

`CARD-022` `[MUST]` Only the first answer of a day moves the date. `Practice again` stores nothing.

`CARD-023` `[MUST]` A new day begins at four in the morning.

`CARD-024` `[MUST]` A word missed eight times after it had been learned is put aside.

`CARD-030` `[MUST]` **Settings** are one page for each deck; what few change is under `More options`. Another deck can follow the main deck's.

`CARD-040` `[MUST]` **Progress** is a square for each day, week or month, darker with more cards; a tap names the number. It is counted from the stored answers and not
shown before the first.

## 6. Later

The other exercises (listening, conversations and the like) are designed but not decided. Conversations will give points as chapters do
(`KNOW-010`). Lists, marks and flashcards may come to the Web once a file can be exported and imported there.
