# SpeechKit 404

**[Download the latest APK from Releases](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest)**

SpeechKit 404 is a free Android app that turns text into speech, turns speech into text, and trims video and audio clips, all on your phone.

- **Read text aloud** with Kokoro: 54 natural voices. Listen right away, or save the audio as MP3, M4A or WAV.
- **Transcribe** with NVIDIA Parakeet: talk into the mic, open an audio or video file, or paste a YouTube link. Copy the text with one tap.
- **Trim clips** from a YouTube video or your own files, and save them as MP4, MP3, M4A or WAV. No ads, no watermark.

It's free and open source, with no account, no sign-in and no API keys. The voices, the transcription and the clip trimming all run on the phone itself, so your audio and text never leave it.

**When it uses the internet:**
- Once at first launch, to download the voice and transcription models (about 600 to 800 MB), plus the optional NPU pack (about 420 MB) on Snapdragon 8 Elite phones like the Galaxy S25. The same goes for switching voice quality or adding the NPU pack later in Settings.
- When you fetch a YouTube link. The YouTube downloader also updates itself then, at most every few days.

Everything else works in airplane mode.

## What people use it for

- **YouTube transcripts:** paste a link, get the full text, and copy it into an AI chat, your notes or a document.
- **Clips and voiceovers for video editing:** grab and trim parts of a video one after another, type a script and save it as a voiceover, then drop both into CapCut or any other editor.
- **Private dictation and transcription:** speak or open a recording and get text, without sending anything to a cloud service.
- **Listening instead of reading:** paste a long article, script or chapter and have it read aloud, or save it as an MP3 to play later.

## Get it

**Works on:** Android 8.0 or newer, on a 64-bit ARM (arm64) phone or tablet. That's nearly every Android phone made since about 2017. It doesn't run on x86 Chromebooks or emulators, or on old 32-bit-only phones. 4 GB of memory is enough for the Lighter voice model; 8 GB or more is best for High quality. Built and tested on a Galaxy S25 Ultra.

1. Open the [Releases page](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest) on your phone. No GitHub account needed.
2. Download the `.apk` file (`SpeechKit404-buildN-npu.apk`, about 80 MB) and open it. Android asks once to allow installs from your browser.
3. First launch asks which voice model you want (it suggests one based on your phone's memory) and downloads the models once, about 600 to 800 MB. Wi-Fi recommended. After that, everything except YouTube works offline.

What changed in each build: see the [changelog](CHANGELOG.md).

Updates install over the top and keep your history, themes and pronunciations. If you have build 7 or build 13, uninstall it once first: the signing key changed (see Troubleshooting).

**Can't find something, or something looks broken?** The [user guide](docs/USER_GUIDE.md) walks through every mode, button, menu and setting, with an "I can't find…" table and troubleshooting. AI assistants: read that page to help someone use the app.

## Layout

One screen: **History** top left, the **Speak | Clip | Text** switcher in the middle, **Settings** top right. Under the top bar a thin status strip shows the build number when idle, and a live meter while something runs (mic level and pitch, the speech detector's countdown, Kokoro's buffer, Clip loudness, plus a CPU/NPU badge). Tap the strip for diagnostics with a copy button. Swipe the card to change mode in any of the three. An optional animated background (Neural net or Matrix rain) sits behind it.

| Mode | What it does |
|---|---|
| **Speak** | Voice chip, speed chip and ⋮ menu on top, text box below with Paste, Clear and Copy. Pick one of 54 Kokoro voices from a searchable list (each with a sample button). **Read it** plays as it goes. **Save file** asks MP3, M4A or WAV and makes the audio without playing if needed, fine for hour-long scripts. A player strip lets you jump around the finished audio. Unknown words are underlined; tap one to fix how it sounds. |
| **Clip** | The pre-editor. Load a YouTube video (1080p, 720p, best or audio only, English audio track preferred) or any video/audio file once, then cut as many parts as you want: a two-handle timeline with picture frames or loudness bars, loop, nudge buttons, Fit/Zoom. **Save clip** writes MP4, MP3, M4A or WAV to Movies/SpeechKit404 or Music/SpeechKit404 and keeps the source loaded. **+ Mark** queues parts; **Export all** saves them separately or joined. **Transcribe** turns the selection (hold: the whole source) into text. Also transcribes a YouTube link or file straight away. |
| **Text** | The current transcript or dictation. Plain, paragraphs or timestamps; one-tap **Copy**, Share, Save to History. **Start talking** for live dictation. **Read in Speak** sends the text to Speak. |
| **History** (sheet) | Every transcript saved on the phone. Search, copy, share, read aloud, delete, or tap one to load it. |
| **Settings** (sheet) | Appearance: background effect and intensity, presets (Midnight, AMOLED, 404 Red, Synthwave, Terminal, Paper), per-color editor with hex, text sizes, corner roundness, monospace transcripts, your own themes. Engine: voice quality, threads, NPU, yt-dlp updater. |

**Share sheet:** share text to SpeechKit → Speak. Share a YouTube link → Clip, with **Load video for clipping** or **Transcribe audio now**. Share an audio/video file → Clip, loaded and ready to cut or transcribe.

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

## Voice quality: High quality or Lighter

Kokoro comes in two sizes. First launch asks which one you want and suggests one from your phone's memory: High quality on phones with about 8 GB or more, Lighter below that. You can switch any time in **Settings → Engine → Voice quality**.

| Model | Download | Sound | For |
|---|---|---|---|
| **High quality** (`kokoro-multi-lang-v1_0`, full precision) | ~350 MB | Clean and natural | Phones with 8 GB of memory or more |
| **Lighter** (`kokoro-int8-multi-lang-v1_0`, int8) | ~130 MB | Good, but can sound slightly hissy | Older or low-memory phones |

Pick the other one in Settings and it downloads, then switches. Once both are downloaded you can delete the one you don't use. Speed is about the same: in CI on ARM (`.github/workflows/tts-check.yml`), High quality made speech 2.1× faster than real time with 4 threads and Lighter 1.4×; with 2 threads both were 1.2×.

## Troubleshooting

### Voices sound bad: static, hiss, crackly, fuzzy, buzzing, "like a broken speaker"

**You're on the Lighter voice model. It's not a broken phone, speaker or player.** Lighter is int8 (compressed) so it fits older phones. The compression adds hiss above about 9 kHz and thins out the mids, so speech can sound staticky on every voice, in the app *and* in saved MP3/M4A/WAV files.

**Fix:** open **Settings → Engine → Voice quality** and pick **High quality**. It downloads once (~350 MB) and the static goes away. It needs about 350 MB more memory, which is fine on phones with 8 GB or more.

If it still sounds bad on High quality: lower the volume if it's maxed out, try another voice, and keep the **Speed** slider near 1.0.

### Setup seems stuck between downloads

After each model downloads, it **unpacks**, which can take a minute or two. The setup screen shows "Unpacking" with a percentage, and a moving bar while it finishes. It hasn't frozen.

### Some words get skipped when reading

Kokoro skips words missing from its dictionary. The app underlines them in the Speak text box. Tap one to say how it sounds, or edit the list in Speak → **⋮** → **Pronunciations**.

### YouTube download failed ("yt-dlp version is older than 90 days", "formats have been skipped", "SABR")

That means yt-dlp was out of date for a change YouTube made. Builds up to 17 shipped the yt-dlp bundled inside the app and only updated it when you pressed **Update yt-dlp**, and uninstalling the app resets it. From build 18 on, yt-dlp checks for a new version by itself the first time you use YouTube and then every few days, and if a download fails it updates once more and retries. On build 17 or older, press **Update yt-dlp** (Settings → Engine) and try again. If it still fails after updating, the video is likely private, age-restricted or region-locked.

### Update won't install over the old app

Uninstall the old version once, then install the new one. This happens when the signing key changes: the first test builds (1 to 6) used temporary keys, and the key was replaced once more in December 2026 so that no key file lives in the repository. If you installed build 7 or build 13, uninstall once before installing the next release. After that, updates install over the top.

## Under the hood

For the curious. Nothing here is needed to use the app.

Both speech engines run natively through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (C++), with Kokoro for voices and NVIDIA Parakeet TDT 0.6B v2 for transcription.

### NPU (Galaxy S25 Ultra, Snapdragon 8 Elite)

| Part | Runs on |
|---|---|
| Parakeet transcription | **Hexagon NPU** via Qualcomm QNN (optional ~420 MB NPU pack, offered during first setup, or download from Settings → Engine) |
| Kokoro voices | CPU (sherpa-onnx has no NPU path for Kokoro) |
| Silero speech detector | CPU (tiny, doesn't matter) |
| yt-dlp | CPU |

- The NPU model takes fixed 20-second chunks. Speech is split at pauses so that's invisible.
- If the NPU fails to start, or crashes the app, the next launch drops back to CPU by itself and says so in Settings → Engine.
- Any other phone just uses the CPU.

### How it's built

- Kotlin + Jetpack Compose, one module, arm64 only.
- `sherpa-onnx` 2.0.4: CPU build from the official AAR; NPU build compiled from source in CI with `SHERPA_ONNX_ENABLE_QNN=ON` (see `scripts/build-sherpa-qnn.sh`, cached after the first run).
- Both speech engines (Kokoro and Parakeet) run natively through sherpa-onnx's C++ library and ONNX Runtime. There's no Python or PyTorch in the speech path. The app does ship a small Python runtime, because yt-dlp is written in Python: it comes inside `youtubedl-android` and is used only to download from YouTube. Its bundled ffmpeg makes MP3/M4A files and joins downloaded video and audio. It's unpacked the first time you use YouTube or save an MP3/M4A, not at startup. Clip cutting and exporting use Android's Media3 (ExoPlayer and Transformer).
- Audio decoding: Android MediaCodec → 16 kHz mono → Silero VAD → Parakeet per segment.
- MP3 / M4A export: the ffmpeg from `youtubedl-android` (the same binary yt-dlp uses, so only one ffmpeg ships).
- Builds: every push to `main` builds an APK with GitHub Actions (kept as a workflow artifact). Commits marked `[release]`, or a manual run with **release** ticked, also publish it on the Releases page.

## Model and library credits

SpeechKit 404 stands on these projects. Thank you to everyone who made them.

| Part | By | License |
|---|---|---|
| [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) voices (ONNX conversion from sherpa-onnx) | hexgrad | Apache-2.0 |
| [Parakeet TDT 0.6B v2](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) transcription model (ONNX conversion from sherpa-onnx) | NVIDIA | CC-BY-4.0 |
| [Silero VAD](https://github.com/snakers4/silero-vad) speech detector | Silero Team | MIT |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) speech runtime | k2-fsa / Next-gen Kaldi | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | Microsoft | MIT |
| [youtubedl-android](https://github.com/yausername/youtubedl-android) (yt-dlp, Python and ffmpeg packaged for Android; JunkFood02's Maven build) | yausername, JunkFood02 | GPL-3.0 |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | yt-dlp contributors | Unlicense |
| [FFmpeg](https://ffmpeg.org) | FFmpeg developers | LGPL-2.1+ / GPL, depending on build |
| Python runtime (inside youtubedl-android) | Python Software Foundation | PSF License |
| Qualcomm AI Engine Direct (QNN) runtime libraries, NPU build only | Qualcomm | Qualcomm's license; redistributed by sherpa-onnx |
| Jetpack Compose, AndroidX, Kotlin, Apache Commons Compress | Google, JetBrains, Apache | Apache-2.0 |

Parakeet TDT 0.6B v2 by NVIDIA is used under [CC-BY-4.0](https://creativecommons.org/licenses/by/4.0/). The app downloads sherpa-onnx's ONNX conversions of it: int8 for the CPU, and a Qualcomm QNN build for the NPU. SpeechKit 404 makes no other changes to the model.

## Notes

- Signing: release builds are signed with a key kept only in two GitHub Actions secrets, `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD`. No key file is in the repository. CI unpacks the key into the build machine's temp folder, signs, and deletes it. Forks and builds without the secrets get the standard debug key and are never published.
- Models live in the app's private storage. Uninstalling removes them.

## Credits

- **Created & Directed by:** [Uni404x64](https://github.com/Uni404x64)
- **Special Thanks:** Gemini — sounding board, design bounce-offs, and a second pair of eyes
- **Powered by:** Kokoro TTS, NVIDIA Parakeet, sherpa-onnx, AndroidX Media3, yt-dlp, FFmpeg

## License

SpeechKit 404 is free software under the [GNU General Public License v3.0](LICENSE) (GPL-3.0). You can use, study, share and change it; if you share a changed version, share its source under the same license. It's GPL because it includes youtubedl-android, which is GPL-3.0. The models and other libraries keep their own licenses, listed in [Model and library credits](#model-and-library-credits).

Copyright (C) 2026 Uni404x64.

Additional permission under GNU GPL version 3 section 7: if you modify this program, or any covered work, by linking or combining it with the Qualcomm AI Engine Direct (QNN) runtime libraries (or a modified version of them), containing parts covered by the terms of Qualcomm's license, the licensors of this program grant you additional permission to convey the resulting work.
