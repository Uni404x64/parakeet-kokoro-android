# SpeechKit 404 user guide

This is the full walkthrough of the app: every tab, button, menu and setting, where to find it, and what to do when something goes wrong. It's written so that a person, or an AI assistant helping someone, can answer "where is X?" or "why does Y happen?" from this page alone. It matches the current release.

SpeechKit 404 is a free Android app that does two things fully on the phone, with no account and no internet once set up:

- **Text to speech (TTS):** reads text aloud with Kokoro voices, and saves it as an audio file.
- **Speech to text (STT):** turns audio, video, YouTube links and your own voice into text with NVIDIA Parakeet.

## The layout in one minute

- **Six tabs** along the bottom: **Speak, Files, YouTube, Live, History, Settings**.
- **Swipe left or right** anywhere on the screen to move to the next or previous tab. Tapping a tab at the bottom works too.
- **Everything you tap is near the bottom of the screen** (thumb reach). Each tab has a bottom panel (the "dock") with its text box and main buttons. Results and transcripts show above the dock.
- When the keyboard opens, the dock moves up with it.
- Sliders (speed, seek bar, colors) drag normally; swiping on a slider moves the slider, not the tab.

## First launch: setup

The first time you open the app it shows **One-time download**.

- **Voice quality** comes first. Pick one; the app preselects it from your phone's memory:
  - **High quality** (about 350 MB): clean, natural sound. Preselected on phones with about 8 GB of memory or more.
  - **Lighter** (about 130 MB): smaller and easier on older or low-memory phones, but can sound slightly hissy.
  - You can switch later in Settings → Engine → Voice quality.
- It then lists what it will download: Parakeet (transcription, about 460 MB), the Kokoro voice model you picked, and the speech detector (2 MB). About 600 to 800 MB in total. Wi-Fi recommended.
- On a phone with a **Snapdragon 8 Elite** (Galaxy S25 Ultra and similar), setup shows two buttons:
  - **Download with the NPU pack**: adds about 420 MB and turns on the NPU (faster transcription).
  - **Skip the NPU pack**: just the normal models. You can add the NPU pack later in Settings → Engine.
- On other phones there's one button: **Download models**.
- Each model shows its stage: **Downloading** with a percentage, then **Unpacking** with a percentage, then **Finishing up** with a moving bar. Unpacking takes a minute or two per model. **It is not frozen.**
- If the download stops (lost Wi-Fi, etc.), a red message appears and the button becomes **Try again**. It picks up the models that are still missing.

## Speak tab (text to speech)

From top to bottom:

1. **Voice row** (top panel)
   - **Voice button**: shows the current voice and its accent, like "Heart · US English". Tap it to open **Pick a voice**: a searchable list of all 54 voices, grouped by language, each with a speaker icon to hear a sample. Tap a name to choose it.
   - **Speaker icon** (Hear a sample): plays a short sample of the current voice.
   - **⋮ menu** (More): has **Pronunciations**, the list of words you've taught Kokoro (see below).
2. **Speed slider**: from 0.50x to 2.00x, in steps of 0.05. 1.00x is normal.
3. **Status line**: shows progress while reading or making a file.
4. **Seek bar** (appears after audio has been made): a play/pause button, a slider you can drag to any point, and the time, like 0:42 / 3:10. It plays the last finished audio, so you can jump back and replay part of it without making it again.
5. **Text box**: paste or type anything. Long text is fine; it starts talking after the first sentence. Words Kokoro probably doesn't know are **underlined in red**, like a spell checker.
6. **Under the text box**: **Paste** (pastes from the clipboard), **Clear** (empties the box) and the character count.
7. **Word hint row**: if there are underlined words, it says something like 'Kokoro may misread "Termux"' with a **Fix how it sounds** button.
8. **Bottom buttons**:
   - **Read it**: reads the text aloud as it goes.
   - **Save file**: saves the audio as a file (see below).
   - While reading: **Pause / Resume** and a **Stop** button. While making a file: **Making the file** and **Stop**.

### Saving audio (MP3, M4A, WAV)

Tap **Save file**. A box called **Save the audio** asks for the format:

- **MP3**: plays anywhere, small file.
- **M4A**: smaller at the same quality, good for phones.
- **WAV**: full quality, big file, for editing.

Then Android asks where to save it (any folder, Google Drive, etc.). If the text hasn't been read yet, or you changed the text, voice or speed since, the app makes the audio first, **without playing it**. This is fine for very long text, like an hour-long script. If the audio is already made, it saves straight away. The box also has **Share WAV** to send the finished audio to another app.

### Fixing how words sound (pronunciations)

Kokoro skips or misreads words that aren't in its dictionary, like names, slang and brand names. The app already turns numbers, money, dates, times, web addresses and ALL-CAPS acronyms into words.

- **Underlined word**: tap it in the text box, or tap **Fix how it sounds**. A box asks 'How do you say "word"?'.
- **Sounds like**: type everyday words that sound like it, for example `you knee` for Uni, or `term mucks` for Termux. Tap the speaker icon (**Hear it**) to hear it in the current voice before saving. Then tap **Save**.
- **The saved list**: Speak tab → **⋮** → **Pronunciations**. It opens a panel from the bottom with every word you've taught it, one per line, like `Uni = you knee`. Edit or delete lines, then **Save**, or **Undo changes**. Advanced: `Uni || j ˈ u n i` gives exact phonemes in Kokoro's dictionary style.
- Fixes apply to every voice with the same accent, and they're saved on the phone in `lexicon-custom.txt`.

## Files tab (transcribe a file)

- Shows a **Transcript** area at the top and a bottom dock.
- **Pick a file to transcribe** (in the dock): opens Android's file picker. Any audio or video works: voice memos, mp3, m4a, opus, wav, mp4, call recordings.
- While it runs: a progress bar and an **X** (Cancel) button.
- When done: **Copy**, **Share** and **Read aloud** (speaker-person icon, sends the text to the Speak tab) sit in the dock.
- The transcript view has three styles: **Plain**, **Paragraphs** and **Timestamps**.
- Shortcut: in any other app, share a file to **SpeechKit 404** and it transcribes straight away.

## YouTube tab

- The dock has the **YouTube link** box with a **Paste** icon, and **Get transcript**.
- It downloads only the audio with yt-dlp, then transcribes it on the phone. The download needs internet; the transcription doesn't.
- The very first time, it says "Setting up the YouTube downloader (first time only)" for a few seconds while it unpacks yt-dlp. That only happens once.
- Shortcut: in the YouTube app, tap **Share → SpeechKit 404**.
- When done: **Copy**, **Share**, **Read aloud**, same as Files.
- yt-dlp keeps itself up to date: the first time you use YouTube, and then every few days, it checks for a new version before downloading ("Checking yt-dlp is up to date…"). If a download still fails, it updates once more and retries automatically. Normal links, youtu.be links and Shorts links all work.
- **Language:** Parakeet only understands English. Many videos now carry several audio tracks, including YouTube's AI dubs, and SpeechKit downloads the English one: an original English track first, then an English dub, then the video's default track. If no English track exists, a blank result says so, for example `track: ru (no English track offered)`.
- If it still fails after that, the error shows the real reason (private, age-restricted, region-locked video, or no internet) and an **Update yt-dlp** button. You can also update by hand in Settings → Engine → **YouTube downloader → Update**.

## Live tab (dictation)

- **Start talking** in the dock. Talk normally; each time you pause, the text appears.
- **Stop** ends it. **Clear** empties it. The save icon (**Save to history**) keeps it in History.
- Copy, Share and Read aloud are in the dock, like the other tabs.
- Asks for microphone permission the first time. Nothing leaves the phone.

## History tab

- A list of saved transcripts, newest first. Each shows the kind (file, YouTube, live), the date and the word count, with **Copy**, **Share**, **Read aloud** and **Delete** icons.
- Bottom dock: how many are saved, the **Save new** switch (turn it off to stop saving new transcripts), **Search transcripts**, and **Clear all** (asks first; can't be undone).
- History is only on this phone.

## Settings tab

The two section buttons, **Appearance** and **Engine**, are at the bottom of the screen.

### Appearance

- **Presets**: Midnight, AMOLED, 404 Red, Synthwave, Terminal, Paper.
- **Dark mode** switch.
- **Colors**: tap a color to edit it with **Hue**, **Saturation** and **Brightness** sliders, or type a **Hex** code.
- **Text and shape**: **App text size**, **Transcript text size**, **Corner roundness**, **Monospace transcripts**.
- **Save this look**: give it a **Theme name** and **Save**. **Your themes** lists them, with **Use** and **Delete**.
- Everything here is saved on the phone.

### Engine

- **Voice quality** (Kokoro model):
  - **High quality** (about 350 MB): clean, natural sound. Best on phones with 8 GB of memory or more.
  - **Lighter** (about 130 MB): smaller, easier on older or low-memory phones, but can sound slightly hissy, like static.
  - Picking the one you don't have downloads it, then switches. Once both are downloaded, a **Delete** button removes the one you don't use.
- **CPU threads**: 1 to 8. 4 is a good default. More isn't always faster.
- **NPU** (Snapdragon 8 Elite only): **NPU model pack** with **Download** / **Remove**, and **Use the NPU for transcription**. Shows the phone's chip. If the NPU fails, it says "NPU didn't start this session" and uses the CPU.
- **YouTube downloader**: the installed yt-dlp version and an **Update** button. You rarely need it, because yt-dlp updates itself before YouTube downloads.

## "I can't find…"

| Looking for | Where it is |
|---|---|
| Paste button (Speak) | Under the text box, bottom of the Speak tab |
| Paste button (YouTube) | The clipboard icon inside the link box, at the bottom |
| Voice picker | Speak tab, the voice button at the top |
| Speed | Speak tab, slider under the voice button |
| Save as MP3 / M4A / WAV | Speak tab → **Save file** (bottom right) → pick the format |
| "Make file only" | Gone. **Save file** now makes the file without playing it |
| Jump to a point in the audio / rewind | The seek bar on the Speak tab, above the text box, after audio is made |
| Words Kokoro may get wrong | Underlined in the Speak text box. Tap one to fix it |
| Pronunciations list | Speak tab → **⋮** (top right) → **Pronunciations**. It's no longer in Settings |
| Copy a transcript | **Copy** in the bottom dock of Files, YouTube or Live, or the copy icon on a History item |
| Voice quality / fix static | Settings → **Engine** (bottom of the screen) → **Voice quality** |
| NPU | Settings → Engine, or offered during first setup on Snapdragon 8 Elite phones |
| Update yt-dlp | Settings → Engine → **YouTube downloader** → **Update** |
| Themes and colors | Settings → **Appearance** |
| Turn off saving history | History tab → **Save new** switch in the bottom dock |
| Switch tabs without reaching | Swipe left or right |
| Which build you have | The small grey label at the very top of every screen ("SpeechKit 404 · build 22 · abc1234"), and again at the bottom of Settings. The number matches the build-N release tag on GitHub |

## Troubleshooting

**How do I find my build number?**
Look at the small grey label at the very top of the screen: "SpeechKit 404 · build N · abc1234". N is the same number as the `build-N` release on GitHub, and the letters after it are the code version. It's also at the bottom of Settings. Include it when you report a problem.

**A transcript finished but the box is empty.**
From build 21 the app never leaves the box silently empty. It shows a line like "No speech found… (95.0 s of audio, loudest 0.80, 0 speech parts, 0 with text (0 chars), 0 blank, build 22)". That line says which step lost the text:
- "No sound came through" or loudest near 0.00: the audio decoded as silence, so the file or download is the problem.
- 0 speech parts: the speech detector heard no talking, so the app read the whole clip anyway ("read the whole clip").
- Speech parts but 0 with text: Parakeet heard sound but no English words. It only understands English.
Send that whole line when reporting it.

**Will it run on my phone?**
It needs Android 8.0 or newer on a 64-bit ARM (arm64) device, which is nearly every Android phone since about 2017. It won't install on x86 Chromebooks, emulators or old 32-bit-only phones. 4 GB of memory is enough for the Lighter voices; 8 GB or more is best for High quality. Install the `.apk` from the [Releases page](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest); no GitHub account is needed.

**Voices sound staticky, hissy, crackly, fuzzy, or "like a broken speaker".**
This comes from the Lighter voice model (int8, compressed), not from the phone, the speaker or the player. Saved files sound the same. Fix: Settings → Engine → Voice quality → **High quality**. If it still sounds bad: lower the volume, try another voice, keep speed near 1.0x.

**Setup looks stuck between downloads.**
It's unpacking. Watch the "Unpacking" percentage or the moving bar. Give it a minute or two per model.

**Download stopped.**
Check Wi-Fi and free space (about 1 GB to be safe, more for High quality and NPU), then tap **Try again**.

**Some words are skipped or said wrong.**
Tap the underlined word on the Speak tab and give it a "sounds like". See "Fixing how words sound".

**The first MP3 or M4A save takes a few extra seconds.**
The app unpacks its audio converter (ffmpeg) the first time it's needed. Later saves are quick. WAV never needs it.

**Save file does nothing / I can't find my file.**
After you pick a format, Android's save screen opens. Choose a folder and tap Save there. The file is where you chose (often Downloads). If you backed out of that screen, nothing was saved.

**YouTube transcript is empty and the message shows `track: xx` that isn't `en`.**
The video's audio is in another language and YouTube offered no English track (dubbed or original), so there is nothing English for Parakeet to read. If the YouTube app plays it in English for you, send the link and that message line in an issue, because the English dub should have been picked.

**YouTube link fails.**
Check internet, then Settings → Engine → YouTube downloader → **Update**. Private, members-only and age-restricted videos may not work.

**Transcription is slow.**
On Snapdragon 8 Elite phones, turn on the NPU (Settings → Engine). Otherwise try **CPU threads** at 4. Long files take a while; the progress bar shows how far it's got.

**The app closes when using the NPU.**
The next launch switches back to the CPU by itself and says so in Settings → Engine.

**Live tab hears nothing.**
Allow the microphone in Android settings → Apps → SpeechKit 404 → Permissions.

**Update won't install over the old app.**
Uninstall the old version once, then install the new one. This only happens when the app's signing key changes: builds 1 to 6 used temporary keys, and anyone on build 7 or build 13 needs one uninstall before the next release, because the key was replaced to keep it out of the repository. Normally updates install over the top and keep your history and themes. Uninstalling deletes downloaded models, history and pronunciations, so copy anything you want to keep first.

**The text box is hidden by the keyboard.**
The bottom dock rises with the keyboard. If it doesn't on your phone, scroll or close the keyboard; please report it on GitHub.

## Where things are stored

Everything stays on the phone: models, history, themes, pronunciations (`lexicon-custom.txt`). Nothing is uploaded. Only YouTube downloads and model downloads use the internet.
