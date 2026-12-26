# Notes for AI assistants working on this repo

- **Changelog:** add every user-visible change to `## [Unreleased]` in `CHANGELOG.md` (Added / Changed / Fixed, plain words, no commit dumps) in the same commit as the change.
- **Releases:** a commit on `main` whose message contains `[release]` publishes GitHub release `build-N` (N = the Actions run number, shown in the app). The workflow uses the Unreleased section as the release notes. In the next commit after a release, rename `## [Unreleased]` to `## [build-N] - YYYY-MM-DD`, start a fresh empty Unreleased section, and add the link at the bottom.
- **Speech engines:** native sherpa-onnx (C++) only. No Python or PyTorch in the TTS/STT path; Python sherpa is used only in the CI test workflows under `tools/`.
- **Bug reports** name a build number. Check whether a later build already changed that code before editing it.
- **System TTS engine:** `tts/KokoroTtsService` must keep using the shared `Engine` (`SpeechKitApp.engine`) and its lock, never a second Kokoro loader; new readers or voices should be checked against `SystemVoices` too.
