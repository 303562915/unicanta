# UniCanta offline language data

This directory contains the bundled vocabulary and script tables for the opt-in language-learning mode.

- **License:** the project's LGPL-3.0 license. The lists and original example sentences were curated for UniCanta rather than copied from a third-party textbook or commercial word book.
- **Writing systems:** Unicode character charts and common romanization standards (Hepburn for Japanese, Revised Romanization for Korean, Hanyu Pinyin for Mandarin, and standard Cyrillic transliteration). The character facts themselves are used as reference data.
- **Pronunciation:** broad IPA / romanization supplied for each entry. Local playback uses Android's installed TextToSpeech engine; no cloud speech API is called.
- **Vocabulary:** 300 entries per language across numbers, colors, food, animals, family, transport, and daily life. The repository keeps each language in a separate file so a future edition can expand or replace one language without touching the others.
- **No network:** all learning content is packaged with the app. The only dynamic state is the user's local progress JSON.
