# অনুরণন (Onuronon)

An Android keyboard for Bangla: Avro Phonetic with Banglish suggestions, Probhat, National and a Bijoy-style layout, English, next-word prediction and a clipboard manager. It has no internet permission.

## Download

**[Download Onuronon.apk](https://github.com/ShishirAcharjee/onuronon-keyboard/raw/main/download/Onuronon.apk)** (version 0.10, Android 7 or newer)

1. Open the file on your phone and allow installing from your browser if asked.
2. Open অনুরণন and follow its two steps: turn the keyboard on, then select it.

Updates install over the old version and keep your learned words and clips. Made by Shishir (শিশির).

## Code

- `app/src/main/java/com/banglakeyboard/engine`: typing logic, plain Kotlin, no Android code
- `app/src/main/java/com/banglakeyboard/ime`: the keyboard itself
- `tools`: builds the dictionary files in `app/src/main/assets`

Build with the Android SDK (platform 35) and Gradle 8.14: `gradle :app:assembleRelease`. Test: `gradle :app:testReleaseUnitTest`.

To rebuild the dictionaries, put `dakshina_dataset_v1.0`, and `bn_full.txt` and `en/en_full.txt` from FrequencyWords, in `tools/data`, then run in `tools`: `counts.py` on the Wikipedia text (to `work/wiki.pkl`), `train_channel.py`, `clean_talk.py` and `counts.py` on the OPUS subtitle and Tatoeba text (to `work/subs.pkl`), and `export.py`. For English, add `en/subs.en.gz` (OPUS OpenSubtitles) and `en/wl` (the npm package `word-list`), then run `english_counts.py` and `export_english.py`. Set `BK_DATA` if the data is elsewhere. Most lines of the 2024 OPUS subtitles have lost their vowel signs; `clean_talk.py` drops them.

Sources and licences are in `app/src/main/assets/credits.txt`. The signing key is not in this repository. Updates only install over each other when signed with the same key, so keep `personal.keystore` and `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) safe and put them in the project folder before building a release; without them the release APK is unsigned.
