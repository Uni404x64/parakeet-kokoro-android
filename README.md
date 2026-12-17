# SpeechKit 404

Free, offline text-to-speech and speech-to-text for Android. No account, no cloud, no fees.
Built on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (native C++), with Kokoro for voices and NVIDIA Parakeet TDT 0.6B v2 for transcription.

## Get it

1. Open the **Releases** page of this repo on your phone (signed in to GitHub).
2. Download the newest `SpeechKit404-buildN-npu.apk` and install it (allow "install unknown apps" for your browser once).
3. First launch downloads the models once, about 600 MB. Wi-Fi recommended.

Every push to `main` builds a new APK with GitHub Actions. Official builds are all signed with the same key, so a new one installs over the old one and keeps your history and themes.

## Tabs

| Tab | What it does |
|---|---|
| **Speak** | Paste or type text, pick one of 54 Kokoro voices, set speed, play / pause / stop. Starts talking after the first sentence. Share or save the WAV. |
| **Files** | Pick any audio or video file (memo, mp3, m4a, opus, mp4…) and get a transcript. |
| **YouTube** | Paste a link (or share from the YouTube app) → yt-dlp grabs the audio → Parakeet transcript. Built-in yt-dlp updater for when YouTube breaks things. |
| **Live** | Live mic dictation. Talk, pause, the text appears. |
| **History** | Every transcript saved on the phone. Search, copy, share, read aloud, delete. |
| **Style** | Presets (Midnight, AMOLED, 404 Red, Synthwave, Terminal, Paper), per-color editor with hex, text sizes, corner roundness, monospace transcripts, save your own themes. Also the Engine settings. |

Every transcript has a one-tap **Copy**, plus Share and "read it aloud". Views: plain, paragraphs, or timestamped.

**Share sheet:** share text to SpeechKit → Speak tab. Share a YouTube link → transcribes it right away. Share an audio/video file → Files tab transcribes it right away.

## NPU (Galaxy S25 Ultra, Snapdragon 8 Elite)

| Part | Runs on |
|---|---|
| Parakeet transcription | **Hexagon NPU** via Qualcomm QNN (optional ~420 MB NPU pack, download from Style → Engine) |
| Kokoro voices | CPU (sherpa-onnx has no NPU path for Kokoro) |
| Silero speech detector | CPU (tiny, doesn't matter) |
| yt-dlp | CPU |

- The NPU model takes fixed 20-second chunks. Speech is split at pauses so that's invisible.
- If the NPU fails to start, or crashes the app, the next launch drops back to CPU by itself and says so on the Style tab.
- Any other phone just uses the CPU.

## How it's built

- Kotlin + Jetpack Compose, one module, arm64 only.
- `sherpa-onnx` 2.0.4: CPU build from the official AAR; NPU build compiled from source in CI with `SHERPA_ONNX_ENABLE_QNN=ON` (see `scripts/build-sherpa-qnn.sh`, cached after the first run).
- Speech never touches Python or PyTorch. yt-dlp needs Python, so it uses the bundled runtime from `youtubedl-android`, only to download audio.
- Audio decoding: Android MediaCodec → 16 kHz mono → Silero VAD → Parakeet per segment.

## Notes

- Release APKs are signed with a key kept in GitHub Actions secrets (`SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, `SIGNING_KEY_ALIAS`). Forks and local builds without them get the standard debug key.
- Models live in the app's private storage. Uninstalling removes them.
