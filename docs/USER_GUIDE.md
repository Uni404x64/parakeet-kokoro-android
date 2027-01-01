# SpeechKit 404 user guide

This is the full walkthrough of the app: every mode, button, menu and setting, where to find it, and what to do when something goes wrong. It's written so that a person, or an AI assistant helping someone, can answer "where is X?" or "why does Y happen?" from this page alone. It matches the current release.

SpeechKit 404 is a free Android app that works fully on the phone, with no account and no internet once set up:

- **Edge Dictation:** talk into any app from the **Edge Tab** on the screen edge; NVIDIA Parakeet types it into the text box you're in, or copies it. The **Edge Drawer** keeps your transcripts. See [Edge Dictation](#edge-dictation-in-share--edge-dictation).
- **Text to speech (TTS):** reads text aloud with Kokoro voices, saves it as an audio file, adds **Read aloud** to other apps' share and selection menus, and can be Android's own text-to-speech engine for every app. See [System TTS engine](#system-tts-engine-in-voices).
- **Speech to text and clips:** turns audio, video, YouTube links and your own voice into text, and trims clips out of videos.

Names used here: **Edge Dictation** is the feature, the **Edge Tab** is the small tab on the screen edge, and the **Edge Drawer** is the list of transcripts you swipe out from it.

## The layout in one minute

- **Top bar:** **History** (clock icon, top left), the **Speak | Clip | Text** switcher in the middle, **Settings** (gear, top right). Tap a mode, or swipe the card left or right in any mode. The highlight slides along with your swipe. In Clip, swiping on the timeline scrubs, zooms or moves the handles, never the page.
- **Status strip** (thin line under the top bar): when nothing is running it shows "SpeechKit 404 · build N". While something runs it shows what, like "NPU · 42%", "Downloading 63%" or "Exporting clip 2/3… 40%", with a short "· bN" build tag at the end, so a screenshot always shows the build. While sound is live it also shows a small meter:
  - **Dictation:** the bar is your mic level, and its color shifts with your voice pitch. It flashes red if the mic clips (too loud). A line under the bar stays full while you talk and shrinks during a pause; when it runs out, that sentence is sent to Parakeet and the meter blinks. The card's edge glows with your voice too.
  - **Speak:** the bar follows the voice as you hear it. The line under it shows how many seconds are already made ahead of playback (full line = 10 s).
  - **Clip:** while the clip plays, or you scrub or drag a trim handle, the bar shows how loud the source is at that spot. It goes grey and says "Silence here · clean cut" where the audio is quiet, which is a safe place to cut.
  - A **CPU**, **NPU** or amber **FALLBACK** badge says where the work runs. Kokoro voices always run on the CPU, so Speak shows CPU. FALLBACK means the NPU was wanted but the job is running on the CPU.
- **Diagnostics:** tap the strip to open a small panel with the build and code version, input level in dB and pitch in Hz, the mic in use, where Parakeet runs, Kokoro's buffer, the last speed (like "Parakeet on NPU, 14.2x realtime") and a **Copy diagnostics** button for bug reports. Tap outside it or tap the strip again to close it.
- **The card** fills the rest of the screen down to the bottom, so the main buttons sit within thumb reach.
- **History** opens as a sheet from the bottom; swipe it down or tap outside to close. **Settings** opens as a full page; Back (or the arrow at the top left) closes it.
- **One shared text:** Speak and Text use the same text. A transcript lands in Text, **Read in Speak** sends it to Speak, and anything you type in Speak is there in Text too.
- **Background:** an optional animated background (Neural net, Matrix rain or Scope) behind the card. It pauses when the app is in the background and dims during heavy work like exports and transcription. With **Audio-reactive background** on (the default), it brightens, speeds up and takes on your voice's color while you talk or a voice plays. Settings → Appearance → **Background**.

## First launch: setup

The first time you open the app it shows **One-time download**.

- **Voice quality** comes first. Pick one; the app preselects it from your phone's memory:
  - **High quality** (about 350 MB): clean, natural sound. Preselected on phones with about 8 GB of memory or more.
  - **Lighter** (about 130 MB): smaller and easier on older or low-memory phones, but can sound slightly hissy.
  - You can switch later in Settings → Voices → Voice quality.
- It then lists what it will download: Parakeet (transcription, about 460 MB), the Kokoro voice model you picked, and the speech detector (2 MB). About 600 to 800 MB in total. Wi-Fi recommended.
- On a phone with a **Snapdragon 8 Elite** (Galaxy S25 Ultra and similar), setup shows two buttons:
  - **Download with the NPU pack**: adds about 420 MB and turns on the NPU (faster transcription).
  - **Skip the NPU pack**: just the normal models. You can add the NPU pack later in Settings → Dictation.
- On other phones there's one button: **Download models**.
- Each model shows its stage: **Downloading** with a percentage, then **Unpacking** with a percentage, then **Finishing up** with a moving bar. Unpacking takes a minute or two per model. **It is not frozen.**
- If the download stops (lost Wi-Fi, etc.), a red message appears and the button becomes **Try again**. It continues each model from where it stopped. Every model is checked before it's unpacked; if one arrived damaged, the message says so and Try again downloads it fresh.

## Speak (text to speech)

From top to bottom of the card:

1. **Top row**
   - **Voice chip**: the current voice and its accent, like "Heart · US English". Tap it to open **Pick a voice**: a searchable list of all 54 voices, grouped by language, each with a speaker icon to hear a sample.
   - **Speed chip** ("1.00x"): tap it for a slider (0.50x to 2.00x) and quick picks 0.8x, 1x, 1.2x and 1.5x.
   - **⋮ menu** (More): **Hear a sample** and **Pronunciations**.
2. **Progress bar** while it reads or makes a file.
3. **Text box**: paste or type anything. Long text is fine; it starts talking after the first sentence. Words Kokoro probably doesn't know are **underlined in red**, like a spell checker.
4. **Under the text box**: **Paste**, **Clear** and **Copy** icons, a badge like "2 to check" when there are underlined words, and the character count.
5. **Word hint row**: 'Kokoro may misread "Termux"' with **Fix how it sounds**.
6. **Player strip** (after audio has been made): play/pause, a seek slider and the time. The **×** hides it. It replays the last finished audio without making it again.
7. **Bottom buttons**: **Read it** and **Save file**. While it reads: **Stop** and a pause/resume icon.

### Saving audio (MP3, M4A, WAV)

Tap **Save file**. A box called **Save the audio** asks for the format:

- **MP3**: plays anywhere, small file.
- **M4A**: smaller at the same quality, good for phones.
- **WAV**: full quality, big file, for editing.

Then Android asks where to save it (any folder, Google Drive, etc.). If the text hasn't been read yet, or you changed the text, voice or speed since, the app makes the audio first, **without playing it**. This is fine for very long text, like an hour-long script. If the audio is already made, it saves straight away. The box also has **Share WAV** to send the finished audio to another app.

### Fixing how words sound (pronunciations)

English voices use **Natural pronunciation** (Settings → Voices, on by default): Kokoro's own pronunciation engine, Misaki. It reads words like *read*, *record*, *live*, *lead* and *close* the right way for the sentence, says "thee apple" but "thuh hat", and gives British voices British vowels. Words it has no entry for are built from known parts (downloader = download + er) or, as a last resort, guessed from the spelling; guessed words stay underlined. The app also turns numbers, money, dates, times and web addresses into words.

- **Inline fix, right in the text**: `[Kokoro](/kˈOkəɹO/)` says that word with exactly those phonemes; `[read](+2)` stresses it more, `[the](-2)` not at all (-2, -1, -0.5, +0.5, +1, +2). `[pause 1.5s]` adds a pause there. Natural pronunciation only.
- **Pacing**: Natural pronunciation reads in pieces of about 160 to 260 characters and pauses to fit the text (short after a comma-like break, longer after a sentence, list item, paragraph or heading). Pasted Markdown headings and bullets get those pauses, and their symbols aren't read.
- **Studio polish** (Settings → Voices): EQ, leveling, a de-esser, a compressor and a limiter on the voice, plus a faint room tone in pauses. Turn it off for Kokoro's raw sound.
- **Read symbols as written** (Settings → Voices): for code, file paths and links; says slash, dot, underscore and the like.

### Word reader, subtitles and dialogue

- **Word reader**: with Natural pronunciation on, the line being read shows above the player with the current word lit. When the reading has finished, tap a word to play from there.
- **Save subtitles (.srt)**: Speak → **⋮** → **Save subtitles (.srt)**, after reading or making the file. One line per cue, timed to the audio, words as spoken (numbers written out).
- **More than one voice**: type `[emma]Hello there.[/emma]` to read part of the text in another voice (`[/]` also ends it), or write script lines like `Emma: Where were you?`. Names can be a voice's name, a code like `bf_emma`, or one of your Voice lab voices.
- **Quotes in another voice** (Settings → Voices): pick a voice and everything in "quotes" is read by it.
- **Grades** next to each voice in the picker are hexgrad's (how much good audio the voice was trained on). The best come first.

### Voice lab (your own voices)

Settings → Voices → **Voice lab** → **Open**. Needs Natural pronunciation on.

- **New voice**: give it a name, then pick up to three American or British voices for the **Mix**, each with a weight slider. **Add a voice** adds another; the **X** removes one.
- **Delivery**: **From the mix**, or from another voice, to keep the mix's sound but borrow that voice's pacing and pitch movement.
- **Calm ↔ Animated**: left for calmer, right for livelier. **Delivery shift**: brisk to unhurried, without changing the speed.
- **Hear it** plays a sample; **Save** keeps it and picks it. Saved voices are listed in the lab (hear, edit, delete) and at the top of the voice picker under **My voices**.
- **Natural short lines** (Settings → Voices, on by default): very short lines borrow a longer line's melody so they don't sound flat.

- **Underlined word**: tap it in the text box, or tap **Fix how it sounds**. A box asks 'How do you say "word"?'.
- **Sounds like**: type everyday words that sound like it, for example `you knee` for Uni, or `term mucks` for Termux. Tap the speaker icon (**Hear it**) to hear it in the current voice before saving. Then tap **Save**.
- **The saved list**: Speak → **⋮** → **Pronunciations**. It opens a panel from the bottom with every word you've taught it, one per line, like `Uni = you knee`. Edit or delete lines, then **Save**, or **Undo changes**. Advanced: `Uni || j ˈ u n i` gives exact phonemes in Kokoro's dictionary style (with Natural pronunciation the spaces are optional).
- Fixes apply to every voice with the same accent, and they're saved on the phone in `lexicon-custom.txt`.

## Clip (the pre-editor: cut parts out of videos)

Clip is for grabbing parts of a YouTube video or a video/audio file on your phone, one after another, without reloading. It also transcribes a file or link.

**Picking a source** (when nothing is loaded):

- **YouTube**: the link box (with a **Paste** icon), a quality choice (**1080p**, **720p**, **Best**, **Audio only**), then **Load** to load it for cutting, or **Transcribe** to transcribe the audio straight away. Loading downloads the video into the app's cache with yt-dlp (a percentage shows, with an **×** to cancel). The quality you pick is remembered, and Share → Save video uses it too. The English audio track is preferred when the video has several.
- **Your files**: **Pick a file** opens Android's file picker. Any video or audio works.
- **Shared from another app**: share a YouTube link to SpeechKit and Clip shows **Load video for clipping** and **Transcribe audio now**. Share a video or audio file and it opens in Clip, ready to cut.
- If a download fails, a red message shows the reason and an **Update yt-dlp** button.

**The editor** (once something is loaded):

- **Top**: the title, the length, and **×** (Close). Close takes you back to the empty Clip screen. A YouTube video stays in the Clip cache if that's on (Settings → Storage → Clip cache), otherwise its downloaded copy is deleted. A file from your phone is only closed, never deleted. If you marked parts, it asks first.
- **Preview**: the video at its own shape (a tall video shows square, so the editor stays in reach), or a music note for audio. Tap it to play or pause. **Double tap** it, or tap the full-screen icon in its corner, for **Watch mode**.
- Playback keeps going with the screen off or in another app, like any player; the notification says **Playing** with the title and has **Stop**. Switching to Speak or Text, or opening Settings, pauses it. Unplugged headphones pause it instead of switching to the speaker, and a video keeps the screen on while it plays.
- **Timeline**: a ruler with times on top, then picture frames (video) or loudness bars (audio). The white line in the middle is the playhead and stays put; the strip slides under it, like phone video editors. The time above the timeline is where the playhead is.
  - **Drag the strip** (or the ruler) left or right to scrub. Let go mid-swipe and it keeps gliding, then stops. If it was playing, it carries on from where you stop.
  - **Pinch** to zoom in or out around the playhead. Zoomed in, the frames get sharper as they load.
  - **Tap** anywhere on it to jump there.
  - **Drag a handle** (the bright bars with a grip line) to move In or Out. A touch that starts on a handle moves the handle, not the strip. Hold a handle near either edge and the strip slides that way, so you can drag it past what's on screen.
  - The bright part between the handles is the selection; the rest is dimmed. Swiping on the timeline never switches tabs.
- Under it: the In time, **Selection: 0:14.3**, and the Out time.
- **Controls**: **Play/Pause** (plays the selection), **Loop** (repeats the selection), **Set In** and **Set Out** (at the playhead), and the zoom button: **Zoom to the selection**, or **Show the whole source** when you're zoomed in.
- **Fine adjust ▾**: opens the nudge row. Pick **In** or **Out**, then −0.5, −0.1, +0.1, +0.5 seconds. It's closed until you need it.
- **Snap to quiet** (in Fine adjust, on by default): let go of a handle within 0.15 s of a quiet spot and it moves onto it with a small tick, so cuts land between words. Off leaves handles exactly where you drop them.
- **Output**: **Video MP4**, **Audio MP3**, **M4A** or **WAV** (MP4 is hidden for audio-only sources).
- **Save clip**: saves the selection as `<title>_clip01.mp4`, then `_clip02`, and so on. Video goes to **Movies/SpeechKit404**, audio to **Music/SpeechKit404**. The source stays loaded, so move the handles and save again.
- **+ Mark**: adds the selection to a list of chips like `#1 0:12–0:24 ×`. Tap a chip to jump back to it, **×** to remove it. **Export all (N)** saves every mark, either as **Separate files** or **One joined file** in order.
- **Transcribe** (subtitles icon): tap to transcribe just the selection, or **hold** to transcribe the whole source. The text appears in Text, with timestamps that match the source.
- Exporting shows progress in the card and the status strip, with an **×** to cancel.

**Watch mode** (for watching or listening rather than cutting):

- The file fills the screen and the system bars hide (swipe from the edge to see them for a moment). A wide video turns the phone sideways by itself; the rotate icon at the top flips between sideways and upright.
- The whole file plays: In and Out are left alone, and nothing stops at Out.
- **Tap** shows or hides the controls; they fade after 3 seconds of playing. **Double tap** the left or right third of the screen to skip 10 seconds back or forward (keep tapping to skip more), or the middle to play or pause.
- Big **back 10 s**, **Play/Pause** and **forward 10 s** buttons in the middle, and a seek bar with the time along the bottom.
- The speed button at the top steps through **1×**, **1.25×**, **1.5×**, **2×**, **0.5×** and **0.75×**. Back in the editor, playback is normal speed again.
- An audio file shows a big music note and its title, with the controls always showing.
- **Back** (or the exit icon, top left) returns to the editor at the same spot.
- Straight to Watch mode: the **play** icon on a row in History → Media, or **Open with** → SpeechKit 404 on a video or audio file in your file manager. It opens in the same SpeechKit 404 you already had open, so switching apps and coming back always lands on the player.
- **Media controls:** while Clip plays, the notification shade and the lock screen show the title with **Play/Pause**, seeking and **Stop**; headphone and Bluetooth buttons work too. **Stop** pauses it, goes back to the start and takes the notification away; the file stays loaded in Clip. The notification also opens Clip.

## Text (transcripts and dictation)

- The card shows the current text: a transcript from Clip, a dictation, or whatever is in Speak.
- **Top row**: **Plain**, **Paragraphs** and **Timestamps** views, **Save to History** (only when automatic saving is off), **Copy** and **Share**.
- While a transcript runs: what it's doing, a progress bar and an **×** to cancel.
- **Start talking**: live dictation. The button glows while it listens. **Stop** ends it, and the dictation is saved to History (when saving is on).
  - While you talk, the words so far appear in grey italics at the end of the text, updated about every 1.3 seconds. When you pause, the final sentence replaces them in normal text. Copy and Share only take the final text.
  - If you talk without stopping, or a noisy room keeps the mic open, the app still commits text: after 10 seconds it cuts at the next breath or gap between words, and by 15 seconds at the quietest moment of the last half second. It never waits for a long silence.
  - **Mic noise filter** (Settings → Dictation) sets how easily the mic opens: **Quiet room** catches soft speech, **Normal** is the usual setting, **Noisy room** ignores fans, machinery and chatter. It applies from the next Start talking.
  - It keeps going with the screen locked or in another app. A notification shows **Listening…** with a timer and a **Stop** button; tap it to come back to Text. Read-aloud in Speak and model downloads work the same way. Swiping the app out of Recents saves the dictation to History and stops everything.
  - Long dictations are saved to History every 45 seconds as one entry that keeps growing, so nothing is lost if the phone dies.
  - If a call or another app takes the mic, the strip says "Mic paused by a call or another app" and dictation picks up again afterwards.
- **Clear** empties the text. **Read in Speak** (speaker-person icon) switches to Speak with the text ready to read.
- Asks for microphone permission the first time. Nothing leaves the phone.
- Parakeet only understands English. YouTube downloads pick the English audio track: an original English track first, then an English dub, then the video's default track. If no English track exists, a blank result says so, for example `track: ru (no English track offered)`.

## History (top left)

Two chips at the top, like Settings: **Transcripts** and **Media**.

**Transcripts**
- Every saved transcript, newest first. **Search history** and **Clear all** (asks first; can't be undone) are at the top, with the **Save new** switch (turn it off to stop saving new transcripts automatically).
- Tap an entry to load its text into Speak and Text. The arrow shows the whole text. Each entry has **Copy**, **Share**, **Read aloud** and **Delete**.

**Media**
- Your saved videos and audio: everything in Movies/SpeechKit404 and Music/SpeechKit404 (Save video, Save as MP3 and Clip's own saved clips), read straight from the phone, so files you delete in the gallery disappear here too. Also the YouTube videos in the Clip cache, and ones the cache already cleared (title and link only).
- Tap a row to open it in Clip. The icons are **Watch** or **Listen** (the play icon: opens it full screen in Watch mode, playing), **Transcribe** (the transcript lands in Text and in Transcripts), **Share** and **Delete** (asks first; deleting a saved file can't be undone). A cleared video has a **Download again** icon instead; tapping it downloads it at the same quality.
- **Open folder** at the top opens your file manager at Movies/SpeechKit404 (it asks which folder when you have both videos and audio).
- Without extra permission, Media shows the files this install of the app saved. Files from before a reinstall need **Allow access** at the bottom of the list.

History is only on this phone.

## Settings (top right)

A full page with six groups: **Appearance**, **Voices**, **Dictation**, **Storage**, **Share & Edge Dictation** and **About**. Tap a group to open it; Back returns to the list, and Back again closes Settings. Each control has one short line at most; the details are here.

### Appearance

- **Background**: **Off**, **Neural net**, **Matrix rain** or **Scope** (an old oscilloscope tracing loops: your pitch picks the shape, loudness its size), and an **Intensity** slider. With a background on, **Audio-reactive background** (on by default) makes it react to your voice and to playback.
- **Panel opacity**: **Cards** (the main card and every panel), **Bars** (the mode switcher, bottom button bar, status popup and Settings' top bar) and **Sheets and Edge Drawer** (History, the Settings page and the Edge Drawer), 10% to 100%, and **Reset opacity**. Lower them so the background shows through; text, icons and borders stay sharp. While you drag, Settings itself changes over the live background.
- **Presets**: Midnight, AMOLED, 404 Red, Synthwave, Terminal, Paper.
- **Dark mode** switch.
- **Colors**: tap a color to edit it with **Hue**, **Saturation** and **Brightness** sliders, or type a **Hex** code.
- **Text and shape**: **App text size**, **Transcript text size**, **Corner roundness**, **Monospace transcripts**.
- **Save this look**: give it a **Theme name** and **Save**. **Your themes** lists them, with **Use** and **Delete**.
- Everything here is saved on the phone.

### Voices

- **Voice quality** (Kokoro model):
  - **High quality** (about 350 MB): clean, natural sound. Best on phones with 8 GB of memory or more.
  - **Lighter** (about 130 MB): smaller, easier on older or low-memory phones, but can sound slightly hissy, like static.
  - Picking the one you don't have downloads it, then switches. Once both are downloaded, a **Delete** button removes the one you don't use.
- **CPU threads**: 1 to 8. 4 is a good default. More isn't always faster.
- These are locked while something is running ("Stop what's running to change these.").

### System TTS engine (in Voices)

Kokoro as Android's own text-to-speech engine, so other apps (e-book readers, Select to Speak, TalkBack, maps) read with it. No root needed.

- **Open Android TTS settings** opens Android's text-to-speech page. Set **Preferred engine** to **SpeechKit 404** there; **Play** reads a sample. On Samsung it's also at Settings → General management → Text-to-speech. Android's settings button next to the engine opens this page in SpeechKit 404.
- **Voice for other apps**: **Same as the app** (the default: the voice picked in Speak) or any American or British voice, Voice lab voices included. An app that asks for a voice by name gets that voice. When the voice doesn't match Android's language (US or UK), the best voice for that accent reads instead: Heart for US, Emma for UK.
- **Free memory after**: **1 min**, **5 min** (default), **15 min** or **Never**. Kokoro stays loaded while other apps keep reading, so back-to-back sentences start at once, then unloads after that long with nothing to read. It loads again on the next request (a second or two).
- Android's **Speech rate** slider sets Kokoro's speed, from half to double. Pitch isn't changed.
- Everything the app's reader does applies: Natural pronunciation, text cleanup, your pronunciations, Studio polish and dialogue tags. Text is read sentence by sentence, so the first words come quickly and Stop ends it between words.
- Only English (US and UK) is offered to other apps. For other languages Android keeps using its other engine.
- Before Kokoro is downloaded, Android shows the engine as needing voice data; its install button opens SpeechKit 404's setup.

### Dictation

- **Use the NPU** (Snapdragon 8 Elite only) and **NPU model pack** with **Download** / **Remove**. Parakeet runs on the NPU; Kokoro and the speech detector stay on the CPU. If the NPU fails, it says "NPU didn't start" and uses the CPU; if it crashed the app, the next launch switches back to the CPU and says "NPU crashed last time. Toggle to retry."
- **Mic noise filter**: **Quiet room**, **Normal** or **Noisy room**, for how easily dictation's mic opens. Noisy room ignores fans, machinery and chatter. It applies from the next Start talking.
- **Mic for dictation**: **Auto**, **Phone mic** (always the phone's own, even with a headset or USB-C hub plugged in) or **Bluetooth** (a connected headset's or earbuds' mic, at call quality; LE Audio earbuds are used first). With Bluetooth, dictation waits for Android to confirm the headset mic is switched on (the Edge Tab stays amber, Start talking says "Connecting the Bluetooth mic…"), so a quiet room never makes it give up. If Android hasn't confirmed it within 4 seconds, it switches to the phone mic and says so. **Music and videos while dictating**: **Lower volume** (default), **Pause** or **Leave alone**. Both apply to Start talking and Edge Dictation.
- **Battery use**: says **Optimized** or **Unrestricted**. On Optimized, Android may slow long sessions with the screen off. **Open** takes you to the app's system page; tap Battery and pick Unrestricted.

### Storage

- **YouTube downloader**: the installed yt-dlp version and an **Update** button. You rarely need it, because yt-dlp updates itself before YouTube downloads.
- **Clip cache**: keeps YouTube videos you loaded in Clip, so they reopen from History → Media without downloading again. **Keep loaded videos**: **Off**, **24 hours** (the default; counted from when you last opened the video), **7 days** or **Until full**. **Max size**: **1 GB**, **2 GB** (default), **5 GB** or **Custom** (type any number of GB); it always leaves 1 GB free on the phone. **Using** shows how much it takes, with **Clear**. Saved files in Movies and Music are never cleared. It lives in the app's cache, so Android's own "Clear cache" empties it too, and Android may clear it when the phone runs low on space. With **Off**, a loaded video is kept only until you close it. A cleared video stays in History → Media as its title and link, with **Download again**.
- **History**: **History keeps** **500**, **2,000** or **No limit** (the default) transcripts; pinned ones are always kept. **Delete all transcripts** clears History except pinned ones.

### About

- The build you're on ("SpeechKit 404 · build N · code version") and the phone's chip.
- **App updates**: **Check for updates** asks GitHub whether a newer build is out (only when you tap it). If one is, **Open release** opens its page in your browser; download the APK there and it installs over this one.
- **User guide** opens this page.
- **Licenses & notices**: every library and model the app uses, with its license and the license texts. It works offline.
- **Bug reports**: **Copy diagnostics** is always there. If this build has crashed since you last cleared it, the crash shows too, with **Copy crash report** and **Clear**. Crash reports from older builds are deleted when you update.
- **Credits**: tap to show the list.

### Share & Edge Dictation

**Share actions**: optional entries for Android's share menu and the text-selection menu. All are off until you switch them on. A change can take a moment to show up; close and reopen the share menu.

- **Transcribe**: share a YouTube link or an audio/video file. It's transcribed in the background while you stay in the other app. A notification shows the video's title, progress and **Cancel**; when it's done, the transcript is in History and the notification has **Copy**, **Open** and **Share**. These transcripts always go to History, even with **Save new** off, because the notification's buttons read them from there.
- **Save as MP3**: share a YouTube link or an audio/video file. The MP3 is saved to Music/SpeechKit404 in the background. Tap the **MP3 saved** notification to open it in Clip; its buttons are **Open folder** and **Share**.
- **Save video**: share a YouTube link. The video is saved to Movies/SpeechKit404 in the background, at the quality picked in Clip (**1080p**, **720p** or **Best**; 1080p until you change it, and **Audio only** there counts as 1080p here). Tap the **Video saved** notification to open the video in Clip; its buttons are **Open folder** (opens your file manager at that folder) and **Share**.
- **Open in Clip**: share a link or a file and it loads straight into Clip, with no question first.
- **Read aloud**: share text and Speak opens and starts reading it.
- **Read aloud (selected text)**: select text in another app and pick **Read aloud** from the menu.

Background actions run one at a time, with up to 5 waiting; sharing a sixth says it's busy, and sharing the same link twice says it's already queued. They need notifications on (switching one on asks); with notifications off, the app opens instead. A shared file is copied into the app right away and deleted when the action finishes. Swiping the app out of Recents doesn't stop actions already running.

If something goes wrong, an action always ends with a notification that says why, instead of a progress bar that never finishes: a download that gets no data from YouTube for 2 minutes (5 minutes while the video is being finished) is stopped, anything running over 3 hours is stopped, a video too big for the free space is refused before it starts, and an action Android closed along with the app is reported the next time the app starts. **Cancel** on the progress notification stops it at once.

### Edge Dictation (in Share & Edge Dictation)

A small tab on the edge of the screen (the **Edge Tab**) that sits over any app: tap it for **Edge Dictation**, swipe it out for the **Edge Drawer**. It replaces the old voice keyboard, which is gone (if it was your keyboard, Android switches back to your normal one).

**Turning it on** (once):

1. Settings → Share & Edge Dictation → **Turn on Edge Dictation**. Android's Accessibility settings open. Find **SpeechKit 404 Edge Dictation** (under Installed apps or Downloaded apps) and turn it on.
2. Android 13 and later block this the first time for apps installed from a file ("Restricted setting", or "App was denied access"). Back in SpeechKit, open **Blocked or "App was denied access"?** and follow its steps:
   1. In Accessibility, tap the greyed-out SpeechKit row once and hit **Close** or **OK**. (Android only shows the next option after this.)
   2. Back in SpeechKit, tap **Open App info**.
   3. **⋮** (top right) → **Allow restricted settings**, and confirm.
   4. Come back and turn it on in Accessibility.
3. If it says **Mic permission missing**, tap **Allow mic**. The panel shows **On** when it's ready, with a **?** for a short "How it works".

**Edge Dictation: tap the Edge Tab, talk, tap again.** The tab is dark with the app's cyan mic peeking out of the edge. Nothing else pops up while you talk: the tab itself shows what's happening.

- **Amber:** listening has started but the mic hasn't sent sound yet (Bluetooth mics take a moment).
- **Red, glowing with your voice:** it's hearing you.
- **Cyan, breathing:** you tapped stop and Parakeet is finishing the last words.
- Brighter while a text box has focus, and a short pulse when the tab first appears.

When it's done you feel a tick and see a short line beside the tab for a couple of seconds:

- **Typed: …** if a normal text box was focused when you started. The words went in where the cursor is (a selection is replaced), with spaces added.
- **Copied: …** if no text box was focused. The words are on the clipboard, ready to paste anywhere.
- **Where the words go:** if you started in a text box, they stay locked to it, so tapping around other apps meanwhile never moves them. If you started with no text box focused (say, watching a video), you can switch apps and tap into a text box before you stop: the words go into that one instead of the clipboard. Password boxes are never used. If the text box goes away before the words get in, they're copied instead.
- Every dictation is also saved to History (unless History's **Save new** is off), so a misheard one is in the Edge Drawer to fix or copy again.
- If something stops it (no mic permission, models missing, Android holding the mic back), the line says why, with an amber edge and a short buzz. What it heard before that is still saved to History. With **Save new** off it never goes to History: the words wait in one private file and a **Dictation cut off** notification says "Tap to copy what you said." Tapping copies them and deletes the file; swiping the notification away deletes it too, and so does 24 hours passing. A newer cut-off dictation replaces the older one. If notifications are off for SpeechKit, the same line shows at the top of the Edge Drawer, with an × to delete it.
- **If Android kills the app mid-dictation:** once a dictation has run 15 seconds (or has two finished pieces), what you've said is kept in a small file as you go. The next time Edge Dictation starts, it saves that text to History (top of the Edge Drawer) and shows a **Dictation recovered** notification with **Copy** and **Continue** (Continue keeps dictating onto the same entry). With **Save new** off, it shows the **Dictation cut off** notification instead (see above) and nothing goes to History. On Android 11 and later it says what happened: Android killed it (low memory, Freezer or Memory Limiter), or SpeechKit itself crashed. Short dictations never write that file.
- Password boxes are never touched.
- A "SpeechKit 404 is listening" notification with **Stop** shows while it listens.

**Swipe the tab out** (toward the middle of the screen) for the **Edge Drawer**, your transcripts, over the app you're in:

- Top: **Mic** (dictates right in the drawer: the words are copied and land at the top of the list, and **Keep talking** adds more to the same one), **+ Clipboard** (adds what's on the clipboard to the list) and **×**. **Search** filters the list.
- Cards are your History transcripts, pinned first then newest. Each shows a preview, when, how many words, and **Copy**. Tap a card to see all of it, then **Copy** (copies and closes), **Insert** (puts it in the text box that was focused when you opened the drawer), **Pin** and **Delete** (tap twice).
- To close it: swipe it back toward its edge, tap outside it, press Back, or tap **×**.

**Web Fetch** (the globe at the top of the drawer; the list icon goes back to your transcripts) gets web pages and GitHub files for an AI chat while you stay in the chat:

1. **Copy AI prompt** and paste it into the chat once. It teaches the AI to ask in this form: `{"fetch":[{"do":"files","url":"https://github.com/owner/repo"},{"do":"read","url":"https://…","from":0},{"do":"links","url":"https://…"}]}`.
2. When the AI asks for something, copy its reply, open the drawer from the chat's text box and tap **Paste**. Plain links work too (each one is a **read** from the start). Every action and its full address is listed; blocked ones say why. Nothing loads until you tap **Fetch**.
3. When it's done, tap **Paste All**. The text goes into the chat's text box; you check it and press Send yourself.

- **files**: every file in a GitHub repo with its size, and how to turn a path into a **read** address. A private repo (or GitHub's hourly limit) gets a note saying to **read** the repo page instead, signed in.
- **read**: a page's text as the browser shows it, or a GitHub file's raw text. Long text comes in 50,000-character slices; each slice ends with the exact range and the request for the next slice, ready for the AI to send back. A page's first slice ends with its links (same site first, up to 150).
- **links**: only the page's links.
- Pages load in a hidden browser inside the app that keeps cookies, so a sign-in done once stays signed in. **Show** opens that browser over the app you're in; if a page seems to want a sign-in or a human check, the drawer (or a line beside the tab) asks you to. Sign in or clear it, then tap **Grab** to carry on, or **Skip**.
- Only https:// addresses load, and never this phone or your local network, on every redirect too. Links on fetched pages are only listed, never opened, so every round goes through your list and your Fetch tap.
- Closing the drawer doesn't stop a fetch; **Cancel** does. The result stays until you tap **Clear** or fetch again; it's never saved to History.
- **Paste All** puts everything in at once up to 250,000 characters, and in 50,000-character pieces above that, checking that each piece went in before the next. Your clipboard is put back once at the end. It never pastes into a password box. If a piece doesn't show up, or the text box changes, it stops and says **Check if it pasted**; **Copy** then hands you the text (in parts of about 240,000 characters when it's bigger than 250,000).

**Hold and drag the tab up or down** to move it. Under **Customize Edge Tab**: the **Side**, **Tab size** and **Idle visibility** (Faint, Normal, Strong). **Talk mode**: **Tap** (tap, talk, tap again; pauses to think never end it), **Hold** (talk while holding the tab) or **Continuous** (the text goes in at each pause).

Things Android does that the app can't change: putting text in some web pages and custom boxes needs a paste, and Android 13 and later show their own "Copied" popup each time. + Clipboard briefly gives the drawer focus so Android lets it read the clipboard, which closes the other app's keyboard for a moment. If Android won't give the mic to the tab, SpeechKit opens an invisible screen for a split second to get it; if that fails too, the line beside the tab says so.

Parakeet stays loaded for about 2.5 minutes after you stop so the next dictation starts fast, then it's freed unless the app or a share action is using it.

## "I can't find…"

| Looking for | Where it is |
|---|---|
| Paste button (Speak) | Under the Speak text box, the clipboard icon |
| Paste button (YouTube) | Clip → the clipboard icon inside the YouTube link box |
| Dictate into any app | Edge Dictation: the Edge Tab (turn it on in Settings → Share & Edge Dictation → Edge Dictation) |
| Voice picker | Speak → the voice chip, top left of the card |
| Speed | Speak → the speed chip ("1.00x") next to the voice |
| Save as MP3 / M4A / WAV | Speak → **Save file** → pick the format |
| Jump to a point in the audio / rewind | Speak → the player strip above the buttons, after audio is made |
| Words Kokoro may get wrong | Underlined in the Speak text box. Tap one to fix it |
| Pronunciations list | Speak → **⋮** → **Pronunciations** |
| Subtitles for the audio | Speak → **⋮** → **Save subtitles (.srt)** |
| Your own voices | Settings → Voices → **Voice lab** |
| Transcribe a file | Clip → **Pick a file** → the subtitles button (hold for the whole file), or share the file to SpeechKit |
| Transcribe a YouTube link | Clip → paste the link → **Transcribe** |
| Cut a clip out of a video | Clip → load a link or file → drag the handles → **Save clip** |
| Zoom the Clip timeline | Pinch on it, or the zoom button next to **Set Out** |
| Where saved clips go | Movies/SpeechKit404 (video) and Music/SpeechKit404 (audio); History → **Media** lists them |
| Saved videos, MP3s and clips | History → **Media** (tap to open in Clip; Transcribe, Share, Delete) |
| Open the saved-files folder | History → **Media** → **Open folder**, or **Open folder** on a "Video saved" notification |
| Close a video in Clip | The **×** next to its title |
| Keep YouTube videos to reopen later | Settings → **Storage** → **Clip cache** |
| Dictation / live mic | Text → **Start talking** |
| Copy a transcript | Text → **Copy** (top right of the card), or the copy icon on a History entry |
| The old tabs (Files, YouTube, Live) | Files and YouTube are now in Clip; Live is **Start talking** in Text |
| History | The clock icon, top left |
| Settings | The gear icon, top right |
| Voice quality / fix static | Settings → **Voices** → **Voice quality** |
| NPU | Settings → Dictation, or offered during first setup on Snapdragon 8 Elite phones |
| Update yt-dlp | Settings → Storage → **YouTube downloader** → **Update** |
| Themes, colors, animated background | Settings → **Appearance** |
| Turn off saving history | History → **Save new** switch |
| Which build you have | The strip under the top bar shows "SpeechKit 404 · build N" when nothing is running (and "· bN" while something runs). Tap it for the code version too. Settings → About shows both. The number matches the build-N release tag on GitHub |
| Copy diagnostics (for bug reports) | Settings → **About** → **Bug reports** (or tap the thin status strip under the top bar) |
| Crash report | Settings → **About** → **Copy crash report** (only shows after a crash on this build) |
| Mic noise filter | Settings → **Dictation** → **Mic noise filter** |
| Battery use / Unrestricted | Settings → **Dictation** → **Battery use** → **Open** |
| Stop dictation from the lock screen | The SpeechKit 404 notification → **Stop** |
| Check for updates | Settings → **About** → **App updates** |
| Share actions (Transcribe, Save as MP3, Save video, Read aloud) | Settings → **Share & Edge Dictation** |

## Troubleshooting

**How do I find my build number?**
Look at the thin strip under the top bar: "SpeechKit 404 · build N". N is the same number as the `build-N` release on GitHub. Open Settings → About and press **Copy diagnostics** (it's also behind the strip) to copy the build, code version, phone and engine details in one go; paste that into a bug report. The build is also at the bottom of Settings.

**A transcript finished but the box is empty.**
From build 21 the app never leaves the box silently empty. It shows a line like "No speech found… (95.0 s of audio, loudest 0.80, 0 speech parts, 0 with text (0 chars), 0 blank, build 22)". That line says which step lost the text:
- "No sound came through" or loudest near 0.00: the audio decoded as silence, so the file or download is the problem.
- 0 speech parts: the speech detector heard no talking, so the app read the whole clip anyway ("read the whole clip").
- Speech parts but 0 with text: Parakeet heard sound but no English words. It only understands English.
Send that whole line when reporting it.

**Will it run on my phone?**
It needs Android 8.0 or newer on a 64-bit ARM (arm64) device, which is nearly every Android phone since about 2017. It won't install on x86 Chromebooks, emulators or old 32-bit-only phones. 4 GB of memory is enough for the Lighter voices; 8 GB or more is best for High quality. Install the `.apk` from the [Releases page](https://github.com/Uni404x64/parakeet-kokoro-android/releases/latest); no GitHub account is needed.

**Voices sound staticky, hissy, crackly, fuzzy, or "like a broken speaker".**
This comes from the Lighter voice model (int8, compressed), not from the phone, the speaker or the player. Saved files sound the same. Fix: Settings → Voices → Voice quality → **High quality**. If it still sounds bad: lower the volume, try another voice, keep speed near 1.0x.

**Setup looks stuck between downloads.**
It's unpacking. Watch the "Unpacking" percentage or the moving bar. Give it a minute or two per model.

**Download stopped.**
Check Wi-Fi and free space (about 1 GB to be safe, more for High quality and NPU), then tap **Try again**.

**Some words are skipped or said wrong.**
Tap the underlined word in Speak and give it a "sounds like". See "Fixing how words sound".

**The first YouTube download takes a few extra seconds.**
The app unpacks yt-dlp's Python the first time it's needed. Later downloads start at once. After an app update it unpacks once more.

**Save file does nothing / I can't find my file.**
After you pick a format, Android's save screen opens. Choose a folder and tap Save there. The file is where you chose (often Downloads). If you backed out of that screen, nothing was saved.

**YouTube transcript is empty and the message shows `track: xx` that isn't `en`.**
The video's audio is in another language and YouTube offered no English track (dubbed or original), so there is nothing English for Parakeet to read. If the YouTube app plays it in English for you, send the link and that message line in an issue, because the English dub should have been picked.

**YouTube link fails.**
Check internet, then Settings → Storage → YouTube downloader → **Update**. Private, members-only and age-restricted videos may not work.

**Transcription is slow.**
On Snapdragon 8 Elite phones, turn on the NPU (Settings → Dictation). Otherwise try **CPU threads** at 4. Long files take a while; the progress bar shows how far it's got.

**The app closes when using the NPU.**
The next launch switches back to the CPU by itself and says so in Settings → Dictation.

**The app closed with "this app has a bug".**
Builds 56 and 60 closed as soon as they opened; build 63 and later fix it, so update first. If it happens again, open the app and go to Settings → About: tap **Copy crash report** and paste it into your bug report.

**Dictation or read-aloud stops after a while with the screen off.**
Some phones (Samsung especially) slow apps down in the background. Open Settings → Dictation → **Battery use**, tap **Open**, then Battery, and choose **Unrestricted**.

**Dictation keeps going and nothing appears, or noise sets it off.**
Set Settings → Dictation → **Mic noise filter** to **Noisy room**, then tap Start talking again. Long talk is still cut every 10 to 15 seconds, so text keeps coming.

**Dictation (Start talking) hears nothing.**
Allow the microphone in Android settings → Apps → SpeechKit 404 → Permissions.

**Update won't install over the old app.**
Uninstall the old version once, then install the new one. This only happens when the app's signing key changes: builds 1 to 6 used temporary keys, and anyone on build 7 or build 13 needs one uninstall before the next release, because the key was replaced to keep it out of the repository. Normally updates install over the top and keep your history and themes. Uninstalling deletes downloaded models, history and pronunciations, so copy anything you want to keep first.

**The text box is hidden by the keyboard.**
The bottom dock rises with the keyboard. If it doesn't on your phone, scroll or close the keyboard; please report it on GitHub.

## Where things are stored

Everything stays on the phone: models, history, themes, pronunciations (`lexicon-custom.txt`). Nothing is uploaded. Only YouTube downloads and model downloads use the internet.
