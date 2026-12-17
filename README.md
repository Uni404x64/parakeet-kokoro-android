# Parakeet + Kokoro for Android

A free, fully offline speech app for Android. Text-to-speech with **Kokoro**, speech-to-text with **Parakeet**, all running on the phone's CPU through **sherpa-onnx**. No cloud, no subscription, no Python.

> Status: planning. The app code hasn't been written yet. This README is the plan.

## How it's built

- **Kotlin** Android app using the **sherpa-onnx Android library**, so Kokoro and Parakeet run natively (C++ under the hood, CPU only, zero Python or PyTorch).
- **Models aren't bundled.** On first launch the app downloads them once, then works offline forever:
  - Kokoro `kokoro-int8-multi-lang-v1_0` (~140 MB)
  - Parakeet `sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8` (~650 MB)
- **GitHub Actions builds the APK** on every push. Download the APK from the Actions run (or a Release) and install it on the phone. No laptop or Android Studio needed for normal use.

Target device for testing: Snapdragon 865, 12 GB RAM.

## Tabs

1. **Speak** – paste text, pick a Kokoro voice, set speed, play/pause. Reads sentence by sentence so long text starts fast. Save or share the audio.
2. **Transcribe** – pick any audio or video file, Parakeet transcribes it, one-tap **Copy**.
3. **YouTube** – paste a link, built-in yt-dlp grabs the audio, Parakeet transcribes it, clean text plus **Copy**. Includes an "Update yt-dlp" button, since YouTube breaks it every so often.

## Build order

1. Skeleton + first-run model download
2. Speak tab
3. Transcribe tab
4. YouTube tab
5. Extras

## Possible extras

- **Share sheet:** share text from any app to hear it; share an audio file to transcribe it
- **Live mic dictation**
- **History** of past transcripts

## License

TBD.
