# Changelog

Notable changes to SpeechKit 404, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Each version is a GitHub release named `build-N`, where N is the build number shown at the top of the app. Builds that were never released aren't listed.

## [Unreleased]

### Added
- **Web Fetch in the Edge Drawer**: fetch web pages and GitHub files for an AI chat without leaving it. Tap the globe at the top of the drawer.
  - **Copy AI prompt** teaches any AI a short request format (`files`, `read`, `links`). Paste its reply (or plain links) with **Paste**; every action and full address is listed, and nothing loads until you tap **Fetch**. Links found on pages are only listed, never followed.
  - **files** lists every file in a GitHub repo with its size. **read** gives a page's text, or a GitHub file's raw text, in 50,000-character slices, each ending with the exact request for the next slice; a page's first slice also lists its links. **links** lists a page's links only.
  - Pages load in a hidden in-app browser that keeps your sign-ins. If a page wants you to sign in or pass a human check, **Show** opens it over the app you're in; sign in, then tap **Grab**.
  - **Paste All** puts the whole result into the text box you opened the drawer from (in pieces when it's huge) and puts your clipboard back once at the end. It never pastes into a password box and never presses Send. If a piece doesn't go in, it stops and says "Check if it pasted", with **Copy** to hand.
  - Only https:// addresses are fetched, never this phone or your local network, on every redirect too. Closing the drawer doesn't stop a fetch; only **Cancel** does.

### Changed
- **Licenses & notices** now name meriyah (ISC) and astring (MIT), two small JavaScript libraries yt-dlp bundles for YouTube's checks, and carry the full LGPL texts for FFmpeg and LAME. Each release also attaches the FFmpeg and LAME source archives next to the APK.

### Fixed
- **Playing a file opened from your file manager no longer gets lost.** **Open with** → SpeechKit 404 used to start a second copy of the app inside the file manager. Switching apps and coming back showed the first copy, with no player, while the second kept playing and nothing could stop it. Now there's only ever one SpeechKit 404, so coming back always shows the player.
- **Clip playback has proper media controls**: a media notification and lock-screen controls with the title, **Play/Pause**, seeking and **Stop**, and headphone buttons work. **Stop** pauses, goes back to the start and removes the notification.
- **Cancelling a YouTube download no longer crashes the app.** On Android 15 and 16, stopping yt-dlp woke its output reader with an error that nothing caught. Cancel from Clip, from the YouTube transcript and from the notification (and the stall and low-space stops) now end the download quietly, with no error text, and a new download right after a Cancel can't be stopped by the old one.
- **Cancel works while it says "Checking yt-dlp is up to date"**: the update stops and no download starts. A Cancel during the English-track retry stops it too, instead of carrying on with the first file.
- **yt-dlp can't break itself any more.** Its update runs on a copy, which has to start before it replaces the one in use, and it's swapped in only when no download is using it. If yt-dlp ever stops starting at all, the copy in the app goes back by itself and the download is tried again; a dead link, a YouTube block or no internet never does that.
- **Deleting a transcript, or Clear all, now removes it from History's backup file too.** Before, the last deleted transcript (or everything after Clear all) stayed in the backup and could come back if the main file was ever damaged. Clear all also removes old damaged-file copies. Pinned entries still survive Clear all.
- A very long download can no longer push the saved file's name out of yt-dlp's output.
- **With History's Save new off, a cut-off Edge Dictation no longer goes into History.** When an error stops it or Android kills the app, the words wait in one private file instead, with a **Dictation cut off** notification: tap it to copy what you said (the file goes once it's copied), swipe it away to delete it. It's deleted after 24 hours either way, and a newer cut-off dictation replaces it. With notifications off, the same line shows at the top of the Edge Drawer, with an × to delete it. With Save new on, nothing changes.
- **A dead mic no longer spins forever.** If the mic starts giving errors, Text's mic and Edge Dictation reopen it once; if that doesn't help they stop, keep every word heard so far and say "The mic stopped." A phone call or another app taking the mic still keeps the session open, and now it waits quietly instead of running a core flat out.

## [build-137] - 2026-12-26

### Added
- **Kokoro as Android's text-to-speech engine**: SpeechKit 404 now shows up in Android's Settings → Text-to-speech → Preferred engine, so any app that reads aloud (e-book readers, Select to Speak, TalkBack) uses Kokoro, with no root.
  - The 28 American and British English voices and your Voice lab voices, with the same reader as the app: Natural pronunciation, text cleanup, your pronunciations and Studio polish.
  - Text streams sentence by sentence, so the first words come quickly and Stop is immediate. Android's speech rate slider sets the speed (half to double), and **Play** in Android's settings reads a sample.
  - **Settings → Voices → System TTS engine**: **Open Android TTS settings**, **Voice for other apps** (Same as the app, or any English voice), and **Free memory after** 1, 5 (default) or 15 minutes, or Never.

## [build-135] - 2026-12-21

### Changed
- **YouTube downloads run on SpeechKit's own runtime** instead of youtubedl-android (GPL-3.0): python.org's official Python for Android, the official yt-dlp release, QuickJS-NG for YouTube's JavaScript checks, and an FFmpeg with LAME built for just what the app does, all built in CI from upstream sources. The APK has no third-party GPL code beside the Qualcomm NPU libraries now, and the APK is about 37 MB smaller (55 MB instead of 92 MB).
- yt-dlp updates itself with its own `-U`, which checks the release's SHA-256 sums.
- Cancel stops yt-dlp and the FFmpeg it started (merging) together.
- The first YouTube download after this update unpacks Python once; the old downloader's files (a few hundred MB) are deleted then.

## [build-131] - 2026-12-21

### Added
- **Licenses & notices** (Settings → About): the full list of bundled libraries and downloadable models, with their licenses, versions and the license texts, readable offline. The same file is `THIRD_PARTY_NOTICES.md` in the repository.

### Changed
- The license notes now name the Qualcomm QNN libraries' own license (Qualcomm AI Stack License) and keep them out of the GPL, and correct FFmpeg to the GPL-3.0-or-later build the app actually ships.

## [build-129] - 2026-12-21

### Added
- **Watch mode** (Clip): the loaded video or audio file full screen, for watching or listening rather than cutting. Open it with the full-screen icon on the preview or a double tap on it.
  - The system bars hide, a wide video turns the phone sideways by itself, and a rotate button flips it.
  - The whole file plays, ignoring In and Out.
  - Big back 10 s, Play/Pause and forward 10 s buttons, a seek bar with times, and a speed button (0.5× to 2×). Tap shows or hides the controls; they fade after 3 seconds.
  - Double tap the left or right third to skip 10 seconds, the middle to play or pause.
- **Watch / Listen** icon on each History → Media row: opens the file straight in Watch mode, playing.
- **Open with → SpeechKit 404** on a video or audio file in a file manager now opens it in Watch mode, playing (it was labeled Transcribe and only opened Clip).

### Changed
- Clip's preview shows a video at its own shape instead of always 16:9; a tall video shows square.
- Clip playback keeps going with the screen off or in another app; the notification shows **Playing** with the title and **Stop**. Switching to Speak or Text still pauses it.
- Turning the phone no longer pauses Clip's playback or restarts the screen.
- A video playing in Clip keeps the screen on.

### Fixed
- Unplugging headphones (or a Bluetooth speaker dropping out) pauses Clip, reading aloud and the Speak player, instead of carrying on out of the phone's speaker. A call or another app's sound pauses Clip too.

## [build-127] - 2026-12-20

### Added
- **Word reader** (Speak, Natural pronunciation): while Kokoro reads, the line being said shows above the player with the current word lit, timed from Kokoro's own phoneme durations. After the reading, tap any word to play the audio from there.
- **Save subtitles (.srt)** (Speak → ⋮): subtitles timed to the saved audio, one line per cue (about 42 characters, 5 seconds at most), each sentence cut into even lines, ready for CapCut. They use the words as spoken, so numbers are written out.
- **Dialogue in one text** (Natural pronunciation), with no reload between voices:
  - `[emma]Hello there.[/emma]` reads the tagged part in that voice (`[/]` also ends it). A name can be one of your Voice lab voices, a code like `bf_emma`, or a voice's name.
  - Script lines like `Emma: Where were you?` read that line in that voice, when the name is a voice.
  - **Quotes in another voice** (Settings → Voices): pick a voice to read "quoted speech", Narrator plus Dialogue style.
- **Voice grades** in the voice picker: hexgrad's own overall grades (how much good training audio each voice had), with the best voices first in each language: Heart A, Bella A-, Nicole B-, Emma B-.

## [build-125] - 2026-12-20

### Added
- **Voice lab** (Settings → Voices → Voice lab, with Natural pronunciation on): make your own voices from the American and British ones. They show up at the top of the voice picker under **My voices**.
  - **Mix** up to three voices with a weight each. The blend is spherical (SLERP), done separately for the half of Kokoro's style vector that sets who is speaking and the half that sets delivery, so a mix keeps its strength instead of going dull the way a plain average does.
  - **Delivery from** another voice: keep the mix's timbre and borrow someone else's pacing and pitch movement.
  - **Calm ↔ Animated**: a direction measured from the voices themselves (the eight with the most pitch movement minus the eight with the least). At full Animated, Heart's pitch moved 3.8 semitones instead of 2.7; at full Calm, 2.0.
  - **Delivery shift**: nudges pacing and inflection without changing the speed.
  - **Hear it** before saving; edit or delete saved voices any time.
- **Natural short lines** (Settings → Voices, on by default): very short lines ("Okay, let's go.") use a longer line's style, because Kokoro's lowest style rows sound flat (2.2 semitones of pitch movement for that line at its own row, 2.8 from row 20 up).

## [build-123] - 2026-12-20

### Added
- **Smoother reading** with Natural pronunciation on:
  - Text is read in pieces of about 160 to 260 characters: short sentences are packed together so their melody has room, long ones break at a semicolon, colon or dash before a comma, and a heading, list item or paragraph always ends its own piece.
  - Kokoro's uneven silent padding is cut from every piece (using the model's own timing for its start and end tokens), with a short fade so cuts never click, and then a pause that fits the text: about 0.12 s after a clause, 0.3 s after a sentence, 0.38 s after a list item, 0.6 s after a paragraph and 0.65 s after a heading. Pauses get shorter as the speed goes up.
  - `[pause 1.5s]` (or `[pause 500ms]`, or just `[pause]`) in the text box adds a pause right there.
  - Pasted Markdown reads cleanly: `# headings`, `- bullets` and `1.` lists get their pauses, and `**bold**`, `_italics_`, `` `code` ``, `[links](…)` and `> quotes` lose their symbols.
- **Studio polish** (Settings → Voices, on by default): a small mastering chain on every voice: each piece leveled toward the same loudness, a high-pass at 75 Hz, +1.5 dB warmth at 200 Hz and presence at 3.5 kHz, a de-esser on the 6.5 to 7.5 kHz band, a soft-knee compressor so quiet last syllables stay clear, and a peak limiter at -1 dBFS. Pauses carry a faint room tone (about -60 dBFS) instead of dead digital silence.
- **Read symbols as written** (Settings → Voices, off by default): says slash, dot, underscore, hash and the like in code, paths and links, and leaves Markdown as typed.
- Units and multipliers are spoken: 64GB, 512 MB, 44.1kHz, 120fps, 10 ms, 5 km, 1.15x, 24/7, 1/2, 3/4.

## [build-120] - 2026-12-20

### Added
- **Natural pronunciation** (Settings → Voices, on by default) for American and British voices. Kokoro was trained on text read by Misaki, hexgrad's own pronunciation engine, and now reads that way: Misaki is ported to Kotlin and Kokoro runs straight on ONNX Runtime (the same runtime sherpa-onnx ships, so the app holds one copy). No Python, nothing online.
  - Words whose sound changes with grammar come out right: "I *read* it yesterday" vs "I like to *read*", "*record* the *record*", "they *live*" vs "a *live* show", *lead*, *close*, *used to*, *present*. A part-of-speech tagger (NLTK's averaged perceptron, ported to Kotlin) decides, with a fix for commands at the start of a sentence ("Record your voice").
  - "The" says *thee* before a vowel sound, and *a*, *an*, *to*, *in* get their weak forms in a sentence.
  - British voices use Misaki's UK dictionary instead of US vowels.
  - Acronyms (NPU, NASA, U.S.) are spelled with one main stress, like a person says them, and capitals no longer lose their meaning (US vs us).
  - Words in no dictionary are built from known parts (downloader = download + er), or from two known words, before a spelling guess; only guesses stay underlined.
  - Inline fixes in the text box, Misaki's syntax: `[Kokoro](/kˈOkəɹO/)` for exact phonemes, `[read](+2)` or `[the](-2)` for more or less stress.
- Turn it off to get the previous reader. Chinese and the other languages still use sherpa-onnx's reader.

## [build-117] - 2026-12-20

### Added
- **Edge Dictation survives Android killing the app.** Once a dictation passes 15 seconds (or two finished pieces), what you've said so far is kept in one small file, rewritten with each new piece and deleted the moment you finish. If Android kills the app mid-dictation, the next time Edge Dictation starts it saves that text to History (top of the Edge Drawer) and posts a notification with **Copy** and **Continue**. On Android 11 and later it says why, honestly: "Your Android tried to assassinate me (LMK)" (or Freezer, Memory Limiter) when Android killed it, and "SpeechKit crashed mid-dictation" when the app itself crashed.
- A dictation that stops on an error now keeps what it heard in History too.

## [build-115] - 2026-12-20

### Added
- **Edge Dictation, late focus:** start dictating with no text box focused (say, watching a video), switch apps and tap into a text box before you stop, and the words go into that box instead of the clipboard. Password boxes are never used, and a dictation that started in a text box still stays locked to it.
- **Edge Drawer:** swipe it back toward its edge to close it.
- **Verifiable releases:** every release now carries `SHA256SUMS.txt` and a GitHub build-provenance attestation. Signing is unchanged, so updates still install over earlier builds. The README explains how to check a download and how to get automatic updates with Obtainium.

## [build-113] - 2026-12-20

### Fixed
- Edge Dictation: when a text box needs the paste fallback, a clip on the clipboard that the copying app marked sensitive (a password, say) is no longer put back afterwards, so Android's clipboard preview never shows it unmasked.
- Settings: the first row no longer sits flush against the top bar, on the main page and in every group, and rows scrolling up under a see-through bar now fade out instead of cutting off.
- Settings → Appearance: the color editor box now follows **Panel opacity → Cards** like every other card.

## [build-111] - 2026-12-20

### Added
- **Panel opacity** (Settings → Appearance): three sliders, **Cards**, **Bars** and **Sheets and Edge Drawer**, from 10% to 100%, plus **Reset opacity**. Lower them and the animated background (Scope, Neural net, Matrix rain) shows through. Only the fills fade; text, icons and borders stay sharp. While Settings is open, only the background sits behind it, so you see each change live as you drag.

### Changed
- README and user guide now lead with Edge Dictation (talk into any app, fully offline, no keyboard swap), then Kokoro read-aloud, then Clip and share-to-transcribe. One set of names everywhere: **Edge Dictation** (the feature), **Edge Tab** (the tab on the edge), **Edge Drawer** (your transcripts). The Android 13 to 16 restricted-settings steps are spelled out in both.

## [build-109] - 2026-12-20

### Changed
- **Settings is now a full page** instead of a sheet: the gear opens it, Back closes it. Six groups: **Appearance**, **Voices**, **Dictation**, **Storage**, **Share & Edge Dictation** and **About**. **History keeps** moved to Storage (with **Delete all transcripts**); the build, **Check for updates**, a **User guide** link, **Copy diagnostics**, **Copy crash report** and **Credits** live in About.
- **Edge Dictation settings** show only what you need: while it's off, one **Turn on Edge Dictation** button and a **Blocked or "App was denied access"?** helper with the four steps (tap the greyed-out row first). Once it's on: talk mode, **Customize Edge Tab** (side, size, idle visibility) and a **?** with how it works. In Android's Accessibility list it's now called **SpeechKit 404 Edge Dictation**.
- Shorter words everywhere: one short line at most under each setting, plain one-line errors and notifications. The details moved to the user guide.
- The voice sample is now a full sentence: "Hi, I'm (name). This is how my voice sounds."

## [build-104] - 2026-12-20

### Fixed
- **Bluetooth mic (Settings → Engine → Mic for dictation → Bluetooth):** LE Audio earbuds now work, and are picked first. Dictation waits for Android to confirm the headset mic is actually switched on before trusting it, instead of guessing from the sound level, so a quiet room no longer looks like a dead mic. If Android doesn't confirm within 4 seconds, it moves to the phone mic and tells you. While it connects, the Edge Tab stays amber and Start talking says "Connecting the Bluetooth mic…".
- Edge Dictation no longer gives up on a Bluetooth mic that takes a few seconds to start.

## [build-102] - 2026-12-20

### Changed
- **Edge Dictation:** the floating card next to the tab is gone. Tap the tab, talk, tap again: the words go into the text box you're in, or onto the clipboard if none is focused. You feel a tick and see a short "Typed: …" or "Copied: …" line for a couple of seconds. Every dictation is saved to History, so a misheard one is in the Edge Drawer.
- **The Edge Tab** got a redesign: a compact dark tab with the app's cyan mic peeking out of the edge. Amber while the mic starts, red and glowing with your voice while listening, breathing while Parakeet finishes, brighter when a text box has focus, and a short pulse when it first appears. It stays clear of Android's Back swipe wherever you drag it.
- Edge Drawer: its mic now copies what you said and adds it to the list; **Keep talking** adds to the same one.

### Removed
- The **Copy notes when done** switch: copying is now how dictation works when no text box is focused.

### Fixed
- Pinned cards in the Edge Drawer had black text on a dark card.

## [build-99] - 2026-12-20

### Fixed
- Edge Drawer and Start talking could add made-up words at the very end of a dictation. Parakeet was being fed the tap that stopped it and the room noise after your last word. The last 150 ms (the stop tap) is now left out, the end is cut back to your last real sound, and an end piece with no real sound isn't read at all.

## [build-97] - 2026-12-20

### Changed
- **Copy diagnostics** now sits at the bottom of Settings under **Bug reports**, right next to **Copy crash report**, and is always there. It still opens from the status strip too.

### Fixed
- An old crash report stuck around after updating (build 91 still showed build 89's crash). Crash reports and the handled-error log from older builds are now deleted the first time a new build opens.

## [build-95] - 2026-12-20

### Added
- **Scope** background (Settings → Appearance → Background): an old phosphor oscilloscope tracing looping figures. Your pitch picks the shape, loudness its size and spin, with a fading trail.

## [build-93] - 2026-12-20

### Added
- Clip: **Snap to quiet** (in Fine adjust, on by default). A trim handle let go within 0.15 s of a quiet spot moves onto it, with a small tick.

### Fixed
- If Android refused the Edge Drawer's mic, the app could close on the spot. It now steps back cleanly and the pill says Android blocked the mic.

## [build-91] - 2026-12-20

### Fixed
- The Edge Drawer crashed the moment you swiped or touched its tab (build 89), and stayed gone until a Force stop. Its drawer and pill windows now get everything they need before they open. A quick tap no longer opens the drawer by accident either: it takes a clear swipe toward the middle.

## [build-89] - 2026-12-19

### Added
- **Edge Drawer** (Settings → Share): a slim tab on the screen edge, over any app. Tap it to dictate with Parakeet into the text box you're in, where the cursor is, or into a note that's saved to History and copied when no text box is focused. A pill shows the words as they come, with a grey preview of what you're still saying and a Field / Note switch. Swipe the tab out for the transcript shelf: search, + Clipboard, pin, copy, or insert into the text box. Tap to talk, Hold to talk or Continuous. Setup walks you through Android's Accessibility settings, including the one-time "Allow restricted settings" step for apps installed from a file.
- Settings → Engine: **Mic for dictation** (Auto, Phone mic, Bluetooth) and **Music and videos while dictating** (lower, pause, leave alone), for Start talking and the Edge Drawer.
- History entries can be pinned (from the Edge Drawer). Pinned ones stay through Clear all and the limit.

### Changed
- History no longer stops at 500 transcripts; set a limit in Settings → Share → Edge Drawer → History keeps.

### Removed
- The Voice keyboard. If it was your keyboard, Android switches back to your normal one. The Edge Drawer replaces it.

## [build-87] - 2026-12-19

### Changed
- **Clip's timeline works like a phone video editor.** The playhead stays in the middle and the strip slides under it: drag to scrub (with a glide when you let go), pinch to zoom around the playhead, tap to jump. A ruler with times sits on top, frames get sharper as you zoom in, and holding a trim handle near an edge slides the strip so you can drag it past the screen. Swipes on the timeline never switch tabs.
- The zoom button jumps between the selection and the whole source; the nudge buttons moved under **Fine adjust**, closed until you need them.

## [build-84] - 2026-12-19

### Added
- **History → Media**: a second chip next to Transcripts. It lists your saved videos, MP3s and clips, read straight from Movies/SpeechKit404 and Music/SpeechKit404 (so files deleted in the gallery disappear here too), plus YouTube videos in the Clip cache. Tap one to open it in Clip; **Transcribe**, **Share** and **Delete** are on each row, and **Open folder** is at the top. Files from before a reinstall show after **Allow access**.
- **Clip cache** (Settings → Engine): YouTube videos loaded in Clip stay for **24 hours** by default (also **Off**, **7 days** or **Until full**), up to **2 GB** (1, 5 or any number of GB; it always leaves 1 GB free). Loading the same video at the same quality again opens it at once. **Using** shows the size, with **Clear**. Saved files in Movies and Music are never touched. A cleared video stays in History → Media with **Download again**.

### Changed
- Clip's **New source** is now an **×** (Close) next to the title. It goes back to the empty Clip screen; it asks first if you marked parts.

## [build-82] - 2026-12-19

### Fixed
- **Share → Save video, Save MP3 and Transcribe** stopped at once with "Couldn't start" on Android 15 and newer, even with the app open. The app asked for a background type that a support library quietly turned into "none", which Android refuses. Share actions now always run as a data sync, the type is checked before it reaches Android, and it can never be "none" again.
- "Couldn't start" no longer says "Open the app once, then share it again" when that can't help. It only says so when Android itself refused background work; for an app bug it says so and asks for Copy diagnostics.

## [build-78] - 2026-12-19

### Fixed
- **Share → Save video** could leave a "Downloading video · YouTube video" notification behind that never went away, even after "Video saved", and whose **Cancel** did nothing. The progress notification now belongs to the background service alone and is always removed with it, and **Cancel** works even if the service is gone. A leftover from an older build is cleared when the app next starts.
- Long downloads that hung for hours with no file and no message: a share action now only runs while Android keeps it in the foreground (if Android refuses, it says so), a download that gets no data for 2 minutes (5 while the video is being finished) is stopped with a message, anything over 3 hours is stopped, a video too big for the free space is refused up front, and an action Android closed along with the app is reported on the next start.
- The progress bar never moved and the title stayed "YouTube video" until the end: progress now shows as a percentage (in the notification and in Clip), and the real title appears as soon as YouTube sends it.
- Sharing to SpeechKit 404 no longer counts as swiping the app away, which could stop dictation or read-aloud running in the app.
- Clip's **Set Out** button no longer shrinks to "Set".
- The voice keyboard only says Parakeet is busy while a share action is transcribing, not while one saves a video or an MP3.

### Changed
- **Save video** uses the quality picked in Clip (1080p, 720p or Best), and Clip remembers that choice across restarts. It used to be 1080p always.
- Tapping **Video saved** or **MP3 saved** opens the file in Clip. The notification's buttons are **Open folder** and **Share**.
- Copy diagnostics includes the background service's state and the running share action.

## [build-75] - 2026-12-19

### Added
- **Voice keyboard** (Settings → Share, off until you switch it on): a keyboard for any app that's just a big mic button. Parakeet types what you say, offline.
  - **Tap to talk** (tap, talk, tap again) or **Continuous** (text goes in at each pause until Stop).
  - Status line with mic level, a CPU/NPU badge, and plain messages when the mic is held by another app, Parakeet is busy with a share action, or models aren't downloaded.
  - Bottom row: back to your other keyboard (hold for the list), delete with hold-to-repeat, space, Undo last dictation, and an Enter key that matches the box (Send, Search, Go…).
  - Automatic spacing, and an option to hop back to your normal keyboard after each dictation.
  - The mic is open only while the keyboard is on screen. Parakeet is freed about 2.5 minutes after you stop, unless the app or a share action is using it.

## [build-71] - 2026-12-19

### Added
- Share actions (Settings → Share, all off until you switch them on):
  - **Transcribe**, **Save as MP3** and **Save video** from the share menu run in the background, so you stay in YouTube or wherever you were. They run one at a time with up to 5 waiting, show progress with Cancel, and each result gets its own notification (transcripts: Copy, Open, Share; also saved to History).
  - **Open in Clip** loads a shared link or file straight into Clip.
  - **Read aloud** for shared text, and **Read aloud** in the text-selection menu of other apps.
- Settings → Engine → **Check for updates**: asks GitHub (only when tapped) whether a newer build is out and opens its release page.

### Changed
- The screen and the share actions now share one speech engine and one History file, so Parakeet is never loaded twice.
- Sharing a very long transcript no longer risks a crash; the app says it's too long and suggests Copy.

## [build-66] - 2026-12-19

### Changed
- Error handling where outside things can fail: files, the mic, playback, the clip player, model downloads, yt-dlp and background jobs. When one fails, the app now shows a short message and keeps running instead of closing. Each failure is also logged, and Copy diagnostics includes the last few.
- The mic now says plainly when another app is holding it, instead of recording silence.

## [build-63] - 2026-12-19

### Fixed
- Builds 56 and 60 crashed as soon as they opened ("SpeechKit 404 closed because this app has a bug"). The new screen-off support checked what was running before the app had finished setting itself up. It now waits until setup is done, and a unit test keeps it that way.

### Added
- If the app ever crashes, the next launch shows the error at the bottom of Settings with a Copy crash report button, and Copy diagnostics mentions it too.

### Changed
- The screen-off service now only starts while the app is on screen, and if Android refuses it, the app carries on without it instead of being closed. Saving to History shows a message instead of crashing if the save fails.

## [build-60] - 2026-12-18

### Fixed
- Model downloads pick up where they stopped after a dropped connection, a locked screen or a closed app, instead of starting over. Every model is checked against its published SHA-256 before it's unpacked; a damaged download is thrown away and Try again fetches it fresh.
- History can no longer be wiped by a damaged save. Each save keeps the last good copy, and if the main file is ever unreadable the app restores that copy. Two entries saved in the same instant can't clash any more; old entries load as before.
- Live dictation can't run the phone out of memory if Parakeet falls far behind: up to 30 seconds of audio waits in line. If a slow phone ever has to skip audio, Text says how much, and so do the diagnostics.

### Changed
- CI checks the sherpa-onnx library's checksum before building, and runs unit tests for History recovery and download resume.

## [build-56] - 2026-12-18

### Added
- Dictation, read-aloud and model downloads keep running when the screen locks or you switch apps. A silent notification shows what's running with a timer, opens the app at the right mode when tapped, and has a Stop button for dictation and read-aloud. It goes away as soon as nothing is running.
- Android 13 and newer asks once for notifications when the first session starts. Saying no only hides the notification; everything still runs.
- A running dictation is saved to History every 45 seconds (one entry, updated in place), and again if you swipe the app out of Recents, so a dead battery or a closed app doesn't lose it.
- When a phone call or another app takes the mic, the status strip and notification say "Mic paused by a call or another app", and dictation carries on when the mic is free.
- Settings → Engine → Battery use shows whether Android may slow the app down with the screen off, with a button to the app's system page to set it to Unrestricted.

### Changed
- Swiping the app out of Recents saves the dictation and stops everything; nothing keeps running in the background after that.
- Dictation's memory use stays flat over long sessions: audio already transcribed is let go right away.
- The status strip's meter pauses while the app is off screen. Recording and transcription don't.

## [build-52] - 2026-12-18

### Added
- Live draft text while dictating: the words you're saying appear in grey italics about every 1.3 seconds, then the final sentence replaces them when you pause. Drafts never stack up and never hold up the mic.
- Settings → Engine → Mic noise filter: Quiet room, Normal (the old behavior) or Noisy room, for how easily the mic's speech detector opens. Applies from the next Start talking, and shows in Copy diagnostics.

### Fixed
- Dictation could go a minute or more with no text when you talked non-stop or room noise kept the mic open. It now cuts long speech at a breath or word gap after 10 seconds, and at the quietest moment of the last half second by 15 seconds, so words aren't chopped in half. The status strip's meter blinks at each cut, like at a pause.

## [build-49] - 2026-12-18

### Fixed
- After a fast fling to the bottom of Settings or History, the whole sheet could keep bouncing up and down by itself. The lists now keep their leftover upward scroll and fling instead of passing it to the sheet (a Material3 1.4.0 bug). Pulling down at the top of a list still closes the sheet.
- The last Credits line at the bottom of Settings was cut off. Both sheets now leave room for the navigation bar and keyboard inside the list.
- Settings no longer stretches at its ends, same as History.

## [build-46] - 2026-12-18

### Added
- A thin status strip under the top bar. Idle, it shows "SpeechKit 404 · build N". While something runs it shows what, with a short build tag, plus a live meter:
  - Dictation: mic level, a pitch-tinted color, a red flash when the mic clips, and the speech detector's countdown before it sends a sentence. The card's edge glows with your voice.
  - Speak: the voice's level as you hear it, and how many seconds are made ahead.
  - Clip: how loud the source is at the playhead or trim handle, with "Silence here · clean cut" where it's quiet.
  - A CPU, NPU or amber FALLBACK badge for where the work runs.
- Tap the strip for diagnostics: build and code version, input dB and pitch, the mic in use, Parakeet's backend, Kokoro's buffer, the last realtime speed, and a Copy diagnostics button.
- Settings → Appearance → Audio-reactive background (on by default): Neural net and Matrix rain brighten, speed up and take on your voice's color while sound is live. Backgrounds still pause in the background and dim during exports and transcription.
- A Credits section in the README.

### Changed
- The Speak | Clip | Text switcher moved into the top bar, between History and Settings, and fits phones down to 360dp wide.
- The card now reaches down to just above the navigation bar, so the main buttons sit within thumb reach.

## [build-41] - 2026-12-18

### Fixed
- The lit Speak | Clip | Text pill now slides with your swipe instead of waiting until the page has fully settled. Each label's text color changes as the pill passes under it.

## [build-39] - 2026-12-18

### Added
- `CHANGELOG.md`, and release notes on GitHub now come from its Unreleased section.

### Fixed
- The History, Settings, Copy and Share icons (and other plain icons) showed black on dark themes. They now use the theme's text color. The lit Speak | Clip | Text pill keeps its own contrasting text.
- Tapping between tabs quickly (Clip, Speak, Clip) could leave the screen stuck a few percent off a page until you tapped again. Only a swipe now changes the mode from the pager side, and the pager always finishes on a page.
- Swiping between modes works in all three modes, Clip and Text included. In Clip, dragging on the trim strip still moves the handles and playhead, not the page.
- Clip's video pauses whenever you leave Clip.

### Changed
- Test: the History list no longer stretches at its ends, to check whether that stretch caused the jitter when scrolling to the bottom.

## [build-37] - 2026-12-18

### Fixed
- Transcripts no longer clip the first or last syllable of a speech part, or add stray periods in the middle of a sentence. Each part gets about 0.3 s of real audio on each side, and parts with short gaps are joined before Parakeet reads them.

### Changed
- On the CPU, Parakeet reads up to 60 s in one pass (was 20 s), so a 1-minute Short is read in one go. The NPU keeps its fixed 20 s window.
- Audio longer than one pass is read in pieces that overlap by 3.5 s and joined at the middle of the overlap using Parakeet's word timings, so repeated words like "no, no" are kept.
- The Timestamps view shows one line per sentence, each with its own time.

## [build-35] - 2026-12-18

### Changed
- New layout: History (top left), a status pill, Settings (top right), and a Speak | Clip | Text switcher at the bottom. Swipe the card to change mode. History and Settings open as sheets.
- Speak and Text share one text: transcripts land in Text, and Read in Speak sends them to Speak.
- Speak: voice and speed chips with a speed slider and quick picks, Copy under the text box, a collapsible player strip.
- The Files and YouTube tabs moved into Clip; Live dictation is Start talking in Text.
- Shared YouTube links open in Clip with "Load video for clipping" or "Transcribe audio now"; shared files open in Clip.

### Added
- Clip, a pre-editor for video: load a YouTube video (1080p, 720p, best or audio only) or any video/audio file once, then cut as many parts as you want. Two-handle timeline with picture frames or loudness bars, loop, nudge buttons, zoom.
- Save clip as MP4, MP3, M4A or WAV to Movies/SpeechKit404 or Music/SpeechKit404, numbered `_clip01`, `_clip02`… The source stays loaded.
- Marks: queue several parts and export them as separate files or one joined file.
- Transcribe the selection (or hold for the whole source) into Text, with timestamps that match the source.
- Optional animated background (Neural net or Matrix rain) with an intensity setting.

## [build-33] - 2026-12-18

### Fixed
- YouTube videos with several audio tracks (such as YouTube's AI dubs) now download the English track: an original English track first, then an English dub, then the default. Before, the original track (for example Russian) came back as an empty transcript.

### Added
- An empty transcript names the audio track it used, for example `track: ru (no English track offered)`.

## [build-25] - 2026-12-18

### Added
- The build number and commit show at the top of the app and in Settings, matching the `build-N` release tag.

## [build-21] - 2026-12-18

### Added
- An empty transcript explains why, with counts from each step (audio length, loudness, speech parts found, parts with text).

### Changed
- If the speech detector finds nothing (speech under loud music, say), the whole clip is read anyway.

## [build-18] - 2026-12-18

### Fixed
- YouTube and Shorts downloads failing with an old yt-dlp: yt-dlp now updates itself on first use and every few days, and updates and retries once if a download fails.

## [build-17] - 2026-12-18

### Changed
- First launch suggests the voice model based on the phone's memory.
- yt-dlp is unpacked the first time it's needed, not at startup.
- Licensed under GPL-3.0. The release signing key moved into GitHub Actions secrets. Builds 7 and 13 need one uninstall before installing this or later builds.

### Added
- `llms.txt` and credits for the models and libraries.

## [build-13] - 2026-12-18

### Added
- Voice quality choice: High quality (full-precision Kokoro, fixes static) or Lighter.
- Setup shows each download's stage (downloading, unpacking, finishing up), so it never looks frozen.
- Words Kokoro may not know are underlined; tap one to fix how it sounds.
- Seek bar for the finished audio.
- NPU pack offered during first-run setup on Snapdragon 8 Elite phones.
- User guide (`docs/USER_GUIDE.md`) covering every screen and setting.

### Changed
- Thumb-reach layout with the main buttons at the bottom; swipe between tabs.
- One Save button that asks MP3, M4A or WAV.

## [build-7] - 2026-12-17

### Changed
- First build signed with the permanent release key. Earlier builds need one uninstall.

## [build-4] - 2026-12-17

### Added
- Save audio as MP3, M4A or WAV; make a file without playing it, fine for very long text.
- Voice picker with samples.
- Text cleanup (numbers, dates, money, acronyms) and custom pronunciations in `lexicon-custom.txt`.

### Fixed
- Crashes and layout problems from the first build.

## [build-3] - 2026-12-17

### Changed
- Release builds signed from GitHub secrets.

## [build-1] - 2026-12-17

### Added
- First release: Speak (Kokoro, 54 voices), Files and YouTube transcription (Parakeet), Live dictation, History, theme settings, share sheet, and NPU transcription on Snapdragon 8 Elite.

[Unreleased]: https://github.com/Uni404x64/parakeet-kokoro-android/compare/build-137...main
[build-137]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-137
[build-135]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-135
[build-131]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-131
[build-129]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-129
[build-127]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-127
[build-125]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-125
[build-123]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-123
[build-120]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-120
[build-117]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-117
[build-115]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-115
[build-113]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-113
[build-111]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-111
[build-109]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-109
[build-104]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-104
[build-102]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-102
[build-99]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-99
[build-97]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-97
[build-95]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-95
[build-93]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-93
[build-91]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-91
[build-89]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-89
[build-87]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-87
[build-84]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-84
[build-82]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-82
[build-78]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-78
[build-75]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-75
[build-71]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-71
[build-66]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-66
[build-63]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-63
[build-60]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-60
[build-56]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-56
[build-52]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-52
[build-49]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-49
[build-46]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-46
[build-41]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-41
[build-39]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-39
[build-37]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-37
[build-35]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-35
[build-33]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-33
[build-25]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-25
[build-21]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-21
[build-18]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-18
[build-17]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-17
[build-13]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-13
[build-7]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-7
[build-4]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-4
[build-3]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-3
[build-1]: https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-1
