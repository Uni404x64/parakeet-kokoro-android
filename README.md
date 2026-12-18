# SpeechKit 404

Free, offline text-to-speech and speech-to-text for Android. No account, no cloud, no fees.
Built on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (native C++), with Kokoro for voices and NVIDIA Parakeet TDT 0.6B v2 for transcription.

## Get it

1. Open the **Releases** page of this repo on your phone (signed in to GitHub).
2. Download the newest `SpeechKit404-buildN-npu.apk` and install it (allow "install unknown apps" for your browser once).
3. First launch downloads the models once, about 600 MB. Wi-Fi recommended.

Every push to `main` builds an APK with GitHub Actions (kept as a workflow artifact). Commits marked `[release]`, or a manual run with **release** ticked, also publish it on the Releases page. Official builds are all signed with the same key, so a new one installs over the old one and keeps your history and themes.

**Can't find something, or something looks broken?** The [user guide](docs/USER_GUIDE.md) walks through every tab, button, menu and setting, with an "I can't find…" table and troubleshooting. AI assistants: read that page to help someone use the app.

## Tabs

Swipe left or right to change tabs. On every tab the text box and main buttons sit at the bottom, in thumb reach, and rise with the keyboard.

| Tab | What it does |
|---|---|
| **Speak** | Voice and speed on top, text box below with **Paste** and **Clear** under it. Pick one of 54 Kokoro voices from a searchable list (each with a sample button). **Read it** plays as it goes. **Save file** asks MP3, M4A or WAV and makes the audio without playing if needed, fine for hour-long scripts. A seek bar lets you jump around the finished audio. Unknown words are underlined; tap one to fix how it sounds. |
| **Files** | Pick any audio or video file (memo, mp3, m4a, opus, mp4…) and get a transcript. |
| **YouTube** | Paste a link (or share from the YouTube app) → yt-dlp grabs the audio → Parakeet transcript. Built-in yt-dlp updater for when YouTube breaks things. |
| **Live** | Live mic dictation. Talk, pause, the text appears. |
| **History** | Every transcript saved on the phone. Search, copy, share, read aloud, delete. |
| **Settings** | Appearance: presets (Midnight, AMOLED, 404 Red, Synthwave, Terminal, Paper), per-color editor with hex, text sizes, corner roundness, monospace transcripts, save your own themes. Engine: voice quality, threads, NPU, yt-dlp updater. The Appearance / Engine switch is at the bottom. |

Every transcript has a one-tap **Copy**, plus Share and "read it aloud". Views: plain, paragraphs, or timestamped.

**Share sheet:** share text to SpeechKit → Speak tab. Share a YouTube link → transcribes it right away. Share an audio/video file → Files tab transcribes it right away.

## Text cleanup and pronunciations

Kokoro skips anything that isn't in its dictionary, so the app cleans text first:

- Numbers, money, percents, ordinals, years, decades, times, versions, `&`, `#5`, `°F`, web addresses → words ("$1,234.56" → "one thousand two hundred thirty four dollars and fifty six cents").
- ALL-CAPS acronyms are spelled out (NPU → "N P U"). Normal words are never spelled letter by letter.
- Plurals and past tenses the dictionary lacks are worked out from the base word and remembered.
- Anything still unknown is underlined in the Speak text box, like a spell checker. Tap it to say how it sounds, with a **Hear it** button to check first.

Your fixes live in Speak → **⋮** → **Pronunciations** (`lexicon-custom.txt`), one per line:

```
Uni = you knee        # say it like these words
Uni || j ˈ u n i      # exact phonemes, Kokoro dictionary style
```

## Voice quality: Standard or High quality

Settings → Engine → **Voice quality** picks the Kokoro model:

| Model | Download | Sound |
|---|---|---|
| **Standard** (default, `kokoro-int8-multi-lang-v1_0`) | ~130 MB | Fine on any phone, but a little hissy |
| **High quality** (`kokoro-multi-lang-v1_0`) | ~350 MB | Clean. Needs ~350 MB more memory |

Pick High quality and it downloads, then switches. You can switch back any time and delete the one you don't use (once both are downloaded).

## Troubleshooting

### Voices sound bad: static, hiss, crackly, fuzzy, buzzing, "like a broken speaker"

**This is expected with the default Standard voice model, not a broken phone or a bug in playback.** The Standard model is int8 (compressed). The compression adds hiss above about 9 kHz and makes voices sound thinner, so speech can sound staticky or crackly, on every voice, in the app *and* in saved MP3/M4A/WAV files.

**Fix:** open **Settings → Engine → Voice quality** and pick **High quality**. It downloads once (~350 MB) and the static goes away. Measured in CI (`.github/workflows/tts-check.yml`): High quality also ran as fast or faster than Standard on ARM.

If it still sounds bad on High quality: check the phone volume isn't maxed into distortion, try another voice, and check the **Speed** slider is near 1.0.

### Setup seems stuck between downloads

After each model downloads, it **unpacks**, which can take a minute or two. The setup screen shows "Unpacking" with a percentage, and a moving bar while it finishes. It hasn't frozen.

### Some words get skipped when reading

Kokoro skips words missing from its dictionary. The app underlines them in the Speak text box. Tap one to say how it sounds, or edit the list in Speak → **⋮** → **Pronunciations**.

### Update won't install over the old app

Builds 1 to 6 were signed with throwaway keys. Uninstall the old app once, then install the new one. From build 7 on, updates install over the top.

## NPU (Galaxy S25 Ultra, Snapdragon 8 Elite)

| Part | Runs on |
|---|---|
| Parakeet transcription | **Hexagon NPU** via Qualcomm QNN (optional ~420 MB NPU pack, offered during first setup, or download from Settings → Engine) |
| Kokoro voices | CPU (sherpa-onnx has no NPU path for Kokoro) |
| Silero speech detector | CPU (tiny, doesn't matter) |
| yt-dlp | CPU |

- The NPU model takes fixed 20-second chunks. Speech is split at pauses so that's invisible.
- If the NPU fails to start, or crashes the app, the next launch drops back to CPU by itself and says so in Settings → Engine.
- Any other phone just uses the CPU.

## How it's built

- Kotlin + Jetpack Compose, one module, arm64 only.
- `sherpa-onnx` 2.0.4: CPU build from the official AAR; NPU build compiled from source in CI with `SHERPA_ONNX_ENABLE_QNN=ON` (see `scripts/build-sherpa-qnn.sh`, cached after the first run).
- Speech never touches Python or PyTorch. yt-dlp needs Python, so it uses the bundled runtime from `youtubedl-android`, only to download audio.
- Audio decoding: Android MediaCodec → 16 kHz mono → Silero VAD → Parakeet per segment.
- MP3 / M4A export: the ffmpeg from `youtubedl-android` (the same binary yt-dlp uses, so only one ffmpeg ships).

## Notes

- Signing: add one repository secret, `SIGNING_PASSWORD` (Settings → Secrets and variables → Actions → New repository secret), set to a long random password. The next build creates `signing/release.p12` locked with it, commits it, and signs every later build with it. Lose the password and you'd need a new key, which means uninstalling once. Forks and builds without the secret get the standard debug key.
- Models live in the app's private storage. Uninstalling removes them.
