# SpeechKit 404: offline speech to text and text to speech for Android

**[Download the latest APK from Releases](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest)** | [Website](https://uni404x64.github.io/speechkit-404/)

**Talk into any app, 100% offline.** Tap the Edge Tab on the side of your screen, talk, tap again: NVIDIA Parakeet types your words into the text box you're in, or puts them on the clipboard. It works over every app, needs no cloud and no account, and doesn't replace your keyboard.

<!-- HERO GIF SLOT: docs/media/edge-dictation.gif — tap the Edge Tab in a chat app, the tab glows with the voice, tap again, the text lands in the message box. About 6 s, portrait, under 3 MB. -->

What else it does, all on the phone:

1. **Edge Dictation, system-wide:** the headline feature. Dictate into messages, notes, browsers and forms from the screen edge. Swipe the tab out for the **Edge Drawer**, your saved transcripts, to copy or insert again.
2. **Offline text to speech with Kokoro:** 54 natural voices. Paste text and listen, save it as MP3, M4A or WAV, or select text in any app and pick **Read aloud**. Kokoro can also be **Android's own text-to-speech engine**, so e-book readers, Select to Speak, TalkBack and any other app read with it.
3. **Clip and share-to-transcribe:** trim parts out of a YouTube video or your own files (MP4, MP3, M4A or WAV, no watermark), or share a link or file and get the transcript in the background. Clip doubles as a player: **Watch mode** plays any video or audio file full screen, sideways, with big controls and speed.

<!-- SCREENSHOT SLOTS: docs/media/speak.png (Speak with a voice picked), docs/media/clip.png (Clip timeline with a selection), docs/media/drawer.png (Edge Drawer open over an app). -->

SpeechKit 404 is a free, open-source voice typing, text-to-speech and transcription app (GPL-3.0), with no account, no sign-in and no API keys. Dictation, the voices and the clip trimming all run on the phone itself, so your audio and text never leave it.

**When it uses the internet:**
- Once at first launch, to download the voice and transcription models (about 600 to 800 MB), plus the optional NPU pack (about 420 MB) on Snapdragon 8 Elite phones like the Galaxy S25. The same goes for switching voice quality or adding the NPU pack later in Settings.
- When you fetch a YouTube link. The YouTube downloader also updates itself then, at most every few days.
- When you tap **Check for updates** in Settings → About: it asks GitHub which build is newest. It never checks by itself and never installs anything.

Everything else, Edge Dictation included, works in airplane mode.

## What people use it for

- **Dictating anywhere:** replies, notes, search boxes and long messages, by voice, with nothing sent to a cloud service.
- **YouTube transcripts:** share or paste a link, get the full text, and copy it into an AI chat, your notes or a document.
- **Clips and voiceovers for video editing:** grab and trim parts of a video one after another, type a script and save it as a voiceover, then drop both into CapCut or any other editor.
- **Listening instead of reading:** paste a long article, script or chapter and have it read aloud, or save it as an MP3 to play later.

## Get it

**Works on:** Android 8.0 or newer, on a 64-bit ARM (arm64) phone or tablet. That's nearly every Android phone made since about 2017. It doesn't run on x86 Chromebooks or emulators, or on old 32-bit-only phones. 4 GB of memory is enough for the Lighter voice model; 8 GB or more is best for High quality. Built and tested on a Galaxy S25 Ultra.

1. Open the [Releases page](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest) on your phone. No GitHub account needed.
2. Download the `.apk` file (`SpeechKit404-buildN-npu.apk`, about 55 MB) and open it. Android asks once to allow installs from your browser.
3. First launch asks which voice model you want (it suggests one based on your phone's memory) and downloads the models once, about 600 to 800 MB. Wi-Fi recommended. After that, everything except YouTube works offline.

What changed in each build: see the [changelog](CHANGELOG.md).

Updates install over the top and keep your history, themes and pronunciations. If you have build 7 or build 13, uninstall it once first: the signing key changed (see Troubleshooting).

**Automatic updates with [Obtainium](https://github.com/ImranR98/Obtainium):** add `https://github.com/Uni404x64/parakeet-kokoro-android` as an app. Every release has one APK with the same name pattern (`SpeechKit404-buildN-npu.apk`), so Obtainium finds each new build by itself.

**Checking a download:** each release also has a `SHA256SUMS.txt` (run `sha256sum -c SHA256SUMS.txt` next to the APK) and a GitHub build-provenance attestation, which proves the APK was built by this repo's GitHub Actions from the listed commit: `gh attestation verify SpeechKit404-buildN-npu.apk --repo Uni404x64/parakeet-kokoro-android`. Releases are still signed with the same key (certificate SHA-256 starting E2:D6:FA:F5), so they install over each other.

**Can't find something, or something looks broken?** The [user guide](docs/USER_GUIDE.md) walks through every mode, button, menu and setting, with an "I can't find…" table and troubleshooting. AI assistants: read that page to help someone use the app.

## How to use it

### The screen

Everything happens on one screen.

- **Top bar:** **History** (clock, left), the three modes **Speak | Clip | Text** (middle) and **Settings** (gear, right). Tap a mode, or swipe the card left or right to move between them.
- **Status strip** (thin line under the top bar): shows the build number when nothing is running. While something runs it says what, with a small live meter (your mic level, the voice being read, or how loud the clip is at that spot) and a CPU or NPU badge. Tap it for details and a **Copy diagnostics** button for bug reports; the same button is in Settings → About, next to **Copy crash report**.
- **The card** fills the rest of the screen, with the main buttons at the bottom where your thumb is.

### Edge Dictation: talk into any app

Turn it on once: Settings → Share & Edge Dictation → **Turn on Edge Dictation**, then switch on **SpeechKit 404 Edge Dictation** in Android's Accessibility list.

**Android 13 to 16 block this the first time** for apps installed from a file ("Restricted setting" or "App was denied access"). The app's **Blocked or "App was denied access"?** helper walks you through it:

1. In Accessibility, tap the greyed-out SpeechKit row once and hit **Close** or **OK**. Android only offers the next option after this.
2. Back in SpeechKit, tap **Open App info**.
3. Tap **⋮** (top right) → **Allow restricted settings**, and confirm.
4. Come back and turn it on.

Then:

- **Edge Tab:** the small dark tab on the screen edge, with the app's cyan mic peeking out. Tap it and talk; it turns red and glows with your voice (amber while the mic is starting). Tap again to stop.
- **Where the words go:** into the text box that was focused when you started, at the cursor. Started with no text box (say, watching a video)? Switch apps and tap into a text box before you stop, and the words go there. Otherwise they're copied to the clipboard. A tick and a short "Typed: …" or "Copied: …" line confirm it.
- **Edge Drawer:** swipe the tab toward the middle for your transcripts (every dictation is saved there too): search, pin, copy, or insert into the text box. Swipe it back toward the edge to close it.
- **Web Fetch (Edge Drawer → globe):** an AI chat asks for pages or GitHub files in a short JSON format (**Copy AI prompt** teaches it), you check every link and tap **Fetch**, and **Paste All** drops the text back into the chat box. Hidden in-app browser with your sign-ins kept, **Show** for sign-ins and human checks, HTTPS only.
- If Android kills the app mid-dictation, what you said is saved to History when Edge Dictation comes back, with a notification to **Copy** it or **Continue**.
- Hold and drag the tab to move it. Talk modes: **Tap** (default), **Hold**, **Continuous** (text goes in at each pause). Bluetooth earbuds work too (Settings → Dictation → Mic).
- It reads only the focused text box, only to put your words in it, and never touches password boxes. Offline like everything else.
- **Sideload only:** Android calls this an accessibility service. Using one this way is fine for an app you install from GitHub, but it wouldn't pass Google Play's accessibility policy, so a Play version would need a different design.

### Speak: read text aloud

1. Paste or type text in the box. Words the voice may not know are underlined in red; tap one to fix how it sounds.
2. Pick a voice with the voice chip (54 voices, each with a sample) and a speed with the speed chip.
3. Tap **Read it** to listen, or **Save file** to save it as MP3, M4A or WAV. Saving works for very long text too, and a player strip lets you replay the finished audio.

### Clip: cut parts out of a video or audio file

1. Paste a YouTube link (pick 1080p, 720p, Best or Audio only) and tap **Load**, or tap **Pick a file** for something on your phone.
2. Drag the two handles on the timeline to choose a part. Drag the strip to scrub and pinch to zoom; Play, Loop and **Fine adjust** help you land it exactly. The status strip says "Silence here · clean cut" when the playhead is on a quiet spot.
3. Tap **Save clip** to save that part as MP4, MP3, M4A or WAV, in Movies/SpeechKit404 or Music/SpeechKit404. The source stays loaded, so you can keep cutting more parts.
4. Use **+ Mark** to collect several parts, then **Export all** to save them as separate files or one joined file.
5. **Transcribe** turns the selected part into text (hold it to transcribe the whole thing). You can also tap **Transcribe** right after pasting a link, without loading the video.

### Text: transcripts and dictation

- Transcripts from Clip land here. Switch between plain text, paragraphs and timestamps, then **Copy**, **Share** or **Save to History**.
- **Start talking** turns on live dictation. Your words appear in grey while you talk and turn into normal text when you pause. Long non-stop talking is still cut every 10 to 15 seconds, so text keeps coming.
- **Read in Speak** sends the text to Speak to be read aloud.

### History and Settings

- **History** has two chips. **Transcripts** keeps every transcript and dictation on your phone: search it, copy, share, read aloud, delete, or tap one to open it. Long dictations are saved as you go, so nothing is lost if the phone dies. **Media** lists your saved videos, MP3s and clips (straight from Movies/SpeechKit404 and Music/SpeechKit404) plus YouTube videos kept in the Clip cache: tap to open one in Clip, or transcribe, share or delete it. **Open folder** opens your file manager there.
- **Settings** is a full page with six groups:
  - **Appearance:** themes and colors, text size, corner roundness and the optional animated background (Neural net, Matrix rain or Scope), which can react to your voice.
  - **Voices:** Kokoro voice quality and CPU threads.
  - **Dictation:** the NPU on Snapdragon 8 Elite phones, the **Mic noise filter** (Quiet room, Normal, Noisy room), which mic to use (including Bluetooth), music while dictating, and **Battery use**.
  - **Storage:** the YouTube downloader, the **Clip cache** (keeps YouTube videos loaded in Clip for 24 hours by default, up to 2 GB; Off, 7 days or Until full, any size; never touches saved files) and how many transcripts History keeps.
  - **Share & Edge Dictation:** the optional share actions and Edge Dictation below.
  - **About:** the build, **Check for updates**, the user guide, **Copy diagnostics**, **Copy crash report** and credits.
- If the app ever crashes, the next time you open it the error shows in Settings → About with a **Copy crash report** button, next to **Copy diagnostics**. Reports from older builds are cleared when you update.

### With the screen off

Dictation, read-aloud and model downloads keep going when you lock the screen or switch apps. A quiet notification shows what's running and for how long. Tap it to come back, or tap **Stop** to end dictation or read-aloud from the lock screen. Swiping the app out of Recents saves your dictation and stops everything.

If long sessions stop with the screen off, open **Settings → Dictation → Battery use**, tap **Open**, then Battery, and choose **Unrestricted**.

### Kokoro as Android's text-to-speech engine

SpeechKit 404 is a system text-to-speech engine too, like Google's or Samsung's, with no root. Pick it once and every app that reads aloud uses Kokoro: e-book readers, Select to Speak, TalkBack, maps and the rest.

1. Open **Settings → Voices → System TTS engine → Open Android TTS settings** (or Android's Settings → General management → Text-to-speech on Samsung).
2. Set **Preferred engine** to **SpeechKit 404**, and tap **Play** to hear the sample.

- **Voices:** the 28 American and British English voices, plus your own Voice lab voices. An app that picks a voice gets that one; otherwise it's the one under **Voice for other apps** (or the app's own voice), and Android's language setting picks US or UK. Other languages stay with your other engine.
- **Speech rate:** Android's speech rate slider changes Kokoro's speed (half to double).
- **Same reader as the app:** Natural pronunciation (Misaki), text cleanup, your pronunciations and Studio polish all apply. Text is read sentence by sentence, so the first words come quickly and Stop is instant.
- **Memory:** Kokoro stays loaded between requests, then **Free memory after** (1, 5 or 15 minutes, or Never; 5 by default) unloads it once other apps go quiet.
- It needs Kokoro downloaded. Until then Android shows the engine as needing data, and its install button opens the app's setup.

### Sharing from other apps

- Share text to SpeechKit 404 to have it read in Speak.
- Share a YouTube link to choose **Load video for clipping** or **Transcribe audio now**.
- Share a video or audio file to open it in Clip, ready to cut or transcribe.

**Share actions** (Settings → Share & Edge Dictation, all off until you switch them on) add shortcuts to the share menu:

- **Transcribe**, **Save as MP3** and **Save video** run in the background, so you stay in YouTube or wherever you were. A notification shows the title, progress and Cancel. Transcripts land in History, and the finished notification has **Copy**, **Open** and **Share**. MP3s go to Music/SpeechKit404 and videos to Movies/SpeechKit404 (at the quality picked in Clip); tapping their finished notification opens the file in Clip, and its buttons are **Open folder** and **Share**. They run one at a time, with up to 5 waiting. A download that stalls, runs too long or doesn't fit in free space ends with a notification saying so.
- **Open in Clip** skips the question and loads the link or file straight into Clip.
- **Read aloud** opens Speak and starts reading the shared text. **Read aloud (selected text)** adds "Read aloud" to the menu that appears when you select text in other apps.

Background actions need notifications on; without them the app opens instead. A switch can take a moment to show up in the share menu: close and reopen the menu.


## Text cleanup and pronunciations

### Natural pronunciation

English voices are read the way Kokoro was trained to hear text: through [Misaki](https://github.com/hexgrad/misaki), hexgrad's own pronunciation engine, ported to Kotlin, with Kokoro running straight on ONNX Runtime. No Python, nothing online. It's on by default in **Settings → Voices → Natural pronunciation**; turn it off for the older sherpa-onnx reader.

- **Words that change with grammar:** a part-of-speech tagger (a Kotlin port of NLTK's averaged perceptron) picks the right reading: "I *read* it yesterday" vs "I like to *read*", "*record* the *record*", "they *live*" vs "a *live* show", *lead*, *close*, *used to*, *present*.
- **Small words that depend on the next one:** "the apple" says *thee*, "the hat" says *thuh*; *a*, *an*, *to* and *in* get their weak forms in a sentence.
- **US or UK by voice:** American voices use Misaki's US dictionary, British voices (bf_, bm_) its UK one, so British voices stop reading American vowels.
- **Capitals:** NASA, NPU, U.S. and e.g. are spelled or read with one main stress, like a person says them.
- **Unknown words** are built from known parts first (downloader = download + er), then from two known words, and only then guessed from the spelling. A guessed word stays underlined so you can fix it.
- **Inline fixes in the text box** (Misaki's syntax): `[Kokoro](/kˈOkəɹO/)` says the word with exactly those phonemes; `[read](+2)` adds stress, `[the](-2)` takes it away (-2, -1, -0.5, +0.5, +1, +2).

Chinese and the other languages still use sherpa-onnx's reader.

### Voice lab

Settings → Voices → **Voice lab** makes your own voices from the American and British ones (Natural pronunciation on). Kokoro's style vector has 256 numbers: the model reads the first 128 for timbre and the last 128 for delivery. So you can **mix** up to three voices (a spherical blend, half by half, so the mix doesn't go dull), take the **delivery from** another voice, turn **Calm ↔ Animated** (a direction measured from the eight liveliest voices minus the eight calmest), and **shift the delivery** without changing speed. Saved voices appear under **My voices** in the voice picker.

**Natural short lines** (on by default) gives very short lines a longer line's style, since Kokoro's lowest style rows sound flat.

### Word timings, subtitles and dialogue

Kokoro's raw model reports how long it spent on every phoneme, so the app knows when each word is said. Speak shows the line being read with the current word lit; after the reading, tap a word to play from there. Speak → ⋮ → **Save subtitles (.srt)** saves CapCut-ready subtitles timed to the audio (words as spoken, so numbers are written out).

One text can use several voices, switched with no reload: `[emma]…[/emma]` tags (any voice name, code or Voice lab voice; `[/]` ends one), script lines like `Emma: Where were you?`, and **Quotes in another voice** (Settings → Voices) for Narrator plus Dialogue.

The voice picker shows hexgrad's grades for each voice (from Kokoro's VOICES.md: how much good training audio it had) and lists the best first.

### Pacing and Studio polish

With Natural pronunciation on, text is read in pieces of about 160 to 260 characters (short sentences packed together, long ones broken at ; : or a dash before a comma; headings, list items and paragraphs always end a piece). Kokoro's silent padding is cut from each piece and replaced by a pause that fits the text: about 0.12 s after a clause, 0.3 s after a sentence, 0.38 s after a list item, 0.6 s after a paragraph, 0.65 s after a heading. Type `[pause 1.5s]` for your own. Pasted Markdown (headings, bullets, bold, links) reads cleanly.

**Studio polish** (Settings → Voices, on by default) masters the voice in plain Kotlin: per-piece loudness leveling, a 75 Hz high-pass, +1.5 dB at 200 Hz and at 3.5 kHz, a de-esser, a soft-knee compressor and a -1 dBFS peak limiter, with a faint room tone in pauses instead of dead silence. **Read symbols as written** says slash, dot and underscore in code and links.

### Cleanup

Kokoro can't read digits or symbols, so the app cleans text first:

- Numbers, money, percents, ordinals, years, decades, times, versions, units (64GB, 120fps, 1.15x, 24/7), `&`, `#5`, `°F`, web addresses → words ("$1,234.56" → "one thousand two hundred thirty four dollars and fifty six cents").
- ALL-CAPS acronyms are spelled out (NPU → "N P U"; the natural reader spells them itself with natural stress). Normal words are never spelled letter by letter.
- Plurals and past tenses the dictionary lacks are worked out from the base word and remembered.
- Anything still unknown is underlined in the Speak text box, like a spell checker. Tap it to say how it sounds, with a **Hear it** button to check first.

Your fixes live in Speak → **⋮** → **Pronunciations** (`lexicon-custom.txt`), one per line:

```
Uni = you knee        # say it like these words
Uni || j ˈ u n i      # exact phonemes, Kokoro dictionary style (spaces optional)
```

## Voice quality: High quality or Lighter

Kokoro comes in two sizes. First launch asks which one you want and suggests one from your phone's memory: High quality on phones with about 8 GB or more, Lighter below that. You can switch any time in **Settings → Voices → Voice quality**.

| Model | Download | Sound | For |
|---|---|---|---|
| **High quality** (`kokoro-multi-lang-v1_0`, full precision) | ~350 MB | Clean and natural | Phones with 8 GB of memory or more |
| **Lighter** (`kokoro-int8-multi-lang-v1_0`, int8) | ~130 MB | Good, but can sound slightly hissy | Older or low-memory phones |

Pick the other one in Settings and it downloads, then switches. Once both are downloaded you can delete the one you don't use. Speed is about the same: in CI on ARM (`.github/workflows/tts-check.yml`), High quality made speech 2.1× faster than real time with 4 threads and Lighter 1.4×; with 2 threads both were 1.2×.

## Troubleshooting

### Voices sound bad: static, hiss, crackly, fuzzy, buzzing, "like a broken speaker"

**You're on the Lighter voice model. It's not a broken phone, speaker or player.** Lighter is int8 (compressed) so it fits older phones. The compression adds hiss above about 9 kHz and thins out the mids, so speech can sound staticky on every voice, in the app *and* in saved MP3/M4A/WAV files.

**Fix:** open **Settings → Voices → Voice quality** and pick **High quality**. It downloads once (~350 MB) and the static goes away. It needs about 350 MB more memory, which is fine on phones with 8 GB or more.

If it still sounds bad on High quality: lower the volume if it's maxed out, try another voice, and keep the **Speed** slider near 1.0.

### Setup seems stuck between downloads

After each model downloads, it **unpacks**, which can take a minute or two. The setup screen shows "Unpacking" with a percentage, and a moving bar while it finishes. It hasn't frozen.

### Some words get skipped when reading

With **Natural pronunciation** off, Kokoro skips words missing from its dictionary; with it on, they're built from known parts or guessed. Either way the app underlines words it isn't sure of in the Speak text box. Tap one to say how it sounds, or edit the list in Speak → **⋮** → **Pronunciations**.

### YouTube download failed ("yt-dlp version is older than 90 days", "formats have been skipped", "SABR")

YouTube changed something and the downloader needs an update. The app updates it by itself every few days and retries once when a download fails, so usually trying again is enough. You can also update it by hand in **Settings → Storage → YouTube downloader → Update**. If it still fails, the video is probably private, age-restricted or blocked in your region.

### The app closed with "this app has a bug"

Builds 56 and 60 closed as soon as they opened; build 63 and later fix that, so update first. If it ever happens again, open the app: the error is in Settings → About. Tap **Copy crash report** and paste it into a bug report.

### Dictation or read-aloud stops with the screen off

Some phones, Samsung especially, slow apps down in the background. Open **Settings → Dictation → Battery use**, tap **Open**, then Battery, and choose **Unrestricted**.

### Dictation picks up noise or never stops listening

Set **Settings → Dictation → Mic noise filter** to **Noisy room**, then tap **Start talking** again. If a slow phone ever has to skip audio, the Text screen says how many seconds.

### A model download keeps failing

Tap **Try again**: downloads continue from where they stopped. Each model is checked before it's unpacked. If one arrives damaged, the app says so, deletes it and downloads it fresh on the next try.

### Update won't install over the old app

Uninstall the old version once, then install the new one. This happens when the signing key changes: the first test builds (1 to 6) used temporary keys, and the key was replaced once more in December 2026 so that no key file lives in the repository. If you installed build 7 or build 13, uninstall once before installing the next release. After that, updates install over the top.

## Under the hood

For the curious. Nothing here is needed to use the app.

Both speech engines run natively through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (C++), with Kokoro for voices and NVIDIA Parakeet TDT 0.6B v2 for transcription.

### NPU (Galaxy S25 Ultra, Snapdragon 8 Elite)

| Part | Runs on |
|---|---|
| Parakeet transcription | **Hexagon NPU** via Qualcomm QNN (optional ~420 MB NPU pack, offered during first setup, or download from Settings → Dictation) |
| Kokoro voices | CPU (sherpa-onnx has no NPU path for Kokoro) |
| Silero speech detector | CPU (tiny, doesn't matter) |
| yt-dlp | CPU |

- The NPU model takes fixed 20-second chunks. Speech is split at pauses so that's invisible.
- If the NPU fails to start, or crashes the app, the next launch drops back to CPU by itself and says so in Settings → Dictation.
- Any other phone just uses the CPU.

### How it's built

- Kotlin + Jetpack Compose, one module, arm64 only.
- `sherpa-onnx` 2.0.4: CPU build from the official AAR; NPU build compiled from source in CI with `SHERPA_ONNX_ENABLE_QNN=ON` (see `scripts/build-sherpa-qnn.sh`, cached after the first run).
- Both speech engines (Kokoro and Parakeet) run natively through sherpa-onnx's C++ library and ONNX Runtime. There's no Python or PyTorch in the speech path. The app does ship a small Python runtime, because yt-dlp is written in Python: python.org's official CPython for Android, started by a tiny launcher and used only to download from YouTube, with QuickJS-NG for YouTube's JavaScript challenges. All of it is built in CI from upstream sources (`scripts/build-ytdlp-runtime.sh`). Python's standard library is unpacked the first time you use YouTube, not at startup. An LGPL FFmpeg build makes MP3/M4A files and joins downloaded video and audio without re-encoding. Clip cutting and exporting use Android's Media3 (ExoPlayer and Transformer).
- Audio decoding: Android MediaCodec → 16 kHz mono → Silero VAD → Parakeet per segment.
- MP3 / M4A export: the app's own LGPL FFmpeg with LAME (the same binary yt-dlp uses, so only one FFmpeg ships).
- Builds: every push to `main` builds an APK with GitHub Actions (kept as a workflow artifact). Commits marked `[release]`, or a manual run with **release** ticked, also publish it on the Releases page.

## Model and library credits

SpeechKit 404 stands on these projects. Thank you to everyone who made them.

| Part | By | License |
|---|---|---|
| [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) voices (ONNX conversion from sherpa-onnx) | hexgrad | Apache-2.0 |
| [Parakeet TDT 0.6B v2](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) transcription model (ONNX conversion from sherpa-onnx) | NVIDIA | CC-BY-4.0 |
| [Silero VAD](https://github.com/snakers4/silero-vad) speech detector | Silero Team | MIT |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) speech runtime | k2-fsa / Next-gen Kaldi | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) (Android build from [csukuangfj/onnxruntime-libs](https://github.com/csukuangfj/onnxruntime-libs), the one sherpa-onnx uses) | Microsoft | MIT |
| [Misaki](https://github.com/hexgrad/misaki) English G2P and its US/UK dictionaries, ported to Kotlin | hexgrad | Apache-2.0 |
| Averaged-perceptron POS tagger weights ([NLTK data](https://github.com/nltk/nltk_data), from [textblob-aptagger](https://github.com/sloria/textblob-aptagger)), ported to Kotlin | Matthew Honnibal, Steven Loria, NLTK | MIT |
| [CPython for Android](https://www.python.org/downloads/android/) 3.14 (python.org's official build), for yt-dlp | Python Software Foundation | PSF-2.0 |
| [QuickJS-NG](https://github.com/quickjs-ng/quickjs) JavaScript runtime, for yt-dlp | QuickJS-NG contributors | MIT |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | yt-dlp contributors | Unlicense |
| [meriyah](https://github.com/meriyah/meriyah) and [astring](https://github.com/davidbonnet/astring), bundled inside yt-dlp for YouTube's JavaScript checks | KFlash and others; David Bonnet | ISC; MIT |
| [FFmpeg](https://ffmpeg.org) 7.1.6, built from source with only what the app needs | FFmpeg developers | LGPL-2.1-or-later |
| [LAME](https://lame.sourceforge.io) MP3 encoder, inside that FFmpeg | LAME developers | LGPL-2.0-or-later |
| Qualcomm AI Engine Direct (QNN) runtime 2.40.0: `libQnnHtp.so`, `libQnnSystem.so`, `libQnnHtpV79Skel.so`, `libQnnHtpV79Stub.so` | Qualcomm Technologies, Inc. | Qualcomm AI Stack License (proprietary, not GPL); see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) |
| Jetpack Compose, AndroidX, Kotlin, Apache Commons Compress | Google, JetBrains, Apache | Apache-2.0 |

Parakeet TDT 0.6B v2 by NVIDIA is used under [CC-BY-4.0](https://creativecommons.org/licenses/by/4.0/). The app downloads sherpa-onnx's ONNX conversions of it: int8 for the CPU, and a Qualcomm QNN build for the NPU. SpeechKit 404 makes no other changes to the model.

## Notes

- Signing: since build 17, release builds are signed with a key that lives only in two GitHub Actions secrets, `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD`. No key file is in the working tree. CI unpacks the key into the build machine's temp folder, signs, and deletes it. Forks and builds without the secrets get the standard debug key and are never published.
- Retired keys: two early signing keys were once committed to this repo. One signed build 1 and its password was public too, so anyone who copied it can sign an APK with it. The other signed only builds 7 and 13. Both were replaced before build 17, and in December 2026 they were removed from the git history and those releases were taken down. That rewrite changed the commit hashes, so clones made before it need a fresh `git clone`. If you still have build 1, 7 or 13, uninstall it instead of updating. Any APK signed with anything other than the certificate below is not an official SpeechKit 404 release.
- Release certificate SHA-256: `E2:D6:FA:F5:26:92:A1:E8:88:F6:3F:3E:77:37:D7:8E:BD:99:B4:39:41:C6:D9:FE:BA:A2:E4:2D:73:07:95:30`. Every release build prints it in the "Signing key" step of its Actions log. To check an APK you downloaded: `apksigner verify --print-certs SpeechKit404-buildN-npu.apk` and compare the "certificate SHA-256 digest" line (apksigner shows it without colons, in lower case).
- Models live in the app's private storage. Uninstalling removes them.

## Credits

- **Created & Directed by:** [Uni404x64](https://github.com/Uni404x64)
- **Special Thanks:** Gemini — sounding board, design bounce-offs, and a second pair of eyes
- **Powered by:** Kokoro TTS, Misaki, NVIDIA Parakeet, sherpa-onnx, ONNX Runtime, AndroidX Media3, yt-dlp, FFmpeg

## License and third-party notices

SpeechKit 404 is free software under the [GNU General Public License v3.0](LICENSE) (GPL-3.0). You can use, study, share and change it; if you share a changed version, share its source under the same license. The parts it's built on keep their own licenses; none of them is GPL.

Copyright (C) 2026 Uni404x64.

**Additional permission under GNU GPL version 3 section 7:** If you modify this Program, or any covered work, by linking or combining it with the Qualcomm AI Engine Direct (QNN) runtime libraries of the Qualcomm AI Runtime (QAIRT) SDK (or a modified version of those libraries), containing parts covered by the terms of the Qualcomm AI Stack License, the licensors of this Program grant you additional permission to convey the resulting work.

**Carve-out:** the four Qualcomm QNN libraries in the APK are not under the GPL. They are Qualcomm's, under the Qualcomm AI Stack License, distributed only as object code inside the app; don't extract and share them on their own. They are fetched by CI and never committed here. The permission above covers only Uni404x64's own code.

Every bundled library and downloadable model, with versions, licenses, hashes and the FFmpeg build details, is in **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)**, also in the app under Settings → About → **Licenses & notices**.
