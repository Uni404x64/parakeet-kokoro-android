# Third-party notices

SpeechKit 404 is free software under the GNU General Public License version 3 (see [LICENSE](LICENSE)), with the additional permission below for Qualcomm's runtime libraries. It ships, or downloads when you ask, the third-party parts listed here. Each keeps its own license. This file is also inside the app: **Settings → About → Licenses & notices**.

Checked on 2026-12-21. The Qualcomm files were checked in build 129's APK; the YouTube runtime (section 3) is built from upstream sources, with no youtubedl-android code or binaries (it replaced youtubedl-android in the first build after 131).

## 1. Additional permission under GNU GPL version 3 section 7

Copyright (C) 2026 Uni404x64.

If you modify this Program, or any covered work, by linking or combining it with the Qualcomm AI Engine Direct (QNN) runtime libraries of the Qualcomm AI Runtime (QAIRT) SDK (or a modified version of those libraries), containing parts covered by the terms of the Qualcomm AI Stack License, the licensors of this Program grant you additional permission to convey the resulting work.

What this covers: only the code whose copyright Uni404x64 holds (everything in this repository's `app/`, `scripts/` and `tools/` folders). It does not, and cannot, change the license of any third-party part below. The APK now holds no third-party GPL code (the youtubedl-android library and its GPL FFmpeg were replaced), so nothing else under the GPL sits in the app beside the Qualcomm libraries. The Qualcomm libraries are not under the GPL; section 2 says what they are under.

## 2. Qualcomm QAIRT / QNN runtime libraries (not GPL, not open source)

| | |
|---|---|
| What | Qualcomm AI Engine Direct (QNN) runtime, part of the Qualcomm AI Runtime (QAIRT) SDK |
| Version | 2.40.0.251030 (`AISW_VERSION: 2.40.0`, build `v2.40.0.251030114326_189385`) |
| Copyright | Copyright (c) Qualcomm Technologies, Inc. and/or its subsidiaries. All rights reserved. |
| License | Qualcomm **AI Stack License** (Terms and Conditions of Use), proprietary |
| Where CI gets them | `qnn-libs-2.40.0.251030.tar.bz2` from sherpa-onnx's `asr-models-qnn` release, fetched during the GitHub Actions build by `scripts/build-sherpa-qnn.sh`. They are never committed to this repository. |
| Used for | Parakeet on the Snapdragon NPU (Hexagon v79, Snapdragon 8 Elite). The app falls back to the CPU without them. |

Files inside the APK (`lib/arm64-v8a/`), with SHA-256:

| File | SHA-256 |
|---|---|
| `libQnnHtp.so` | `328cf737ca8942c2dde5c6f3e32a113378df2750afb9af1aafdd1775bef59875` |
| `libQnnSystem.so` | `2d42b6bb2710155fa963ee623ce3c320f8a9896b9cfd8dcc25506affb41ab8ab` |
| `libQnnHtpV79Skel.so` | `24472a899716745ac90e42f8a4fa2538a6324c06f7cb9300be75a457bc1c9fa5` |
| `libQnnHtpV79Stub.so` | `ea0a4eb083789edf0cbc7ea515553cb5d4d63efabc93edb8854edd14e9629450` |

Carve-out from this project's license:

- These four files are **not** licensed under the GNU GPL, and nothing in this repository relicenses them. They are Qualcomm's, under the Qualcomm AI Stack License.
- That license lets an app developer "distribute and sublicense the Software solely in object code format and as incorporated in Your software application". They are distributed here only that way: as object code inside the SpeechKit 404 APK. **Do not extract them and distribute them on their own**; the license says it grants no right "to distribute or sublicense the Software on a standalone basis".
- The license also says: no reverse engineering, decompiling or disassembling; no removing Qualcomm's copyright or proprietary notices; no use for the "Unacceptable Risk Applications" it lists (for example social scoring, predictive policing, or real-time remote biometric identification in public spaces for law enforcement); Qualcomm may end the license.
- Building or forking: the CI script downloads the libraries; if you build or redistribute an APK that contains them, you take them under the Qualcomm AI Stack License yourself. Builds without them (no `qnn-libs` artifact) run on the CPU only.
- The license text checked for this file is the `LICENSE.pdf` (titled "TERMS AND CONDITIONS OF USE, AI Stack License") inside Qualcomm's own package of the same release, `com.qualcomm.qti:qnn-runtime:2.40.0` on Maven Central: https://repo1.maven.org/maven2/com/qualcomm/qti/qnn-runtime/2.40.0/ . The sherpa-onnx tarball CI uses carries no license file of its own.
- The NPU model pack the app can download (section 4) is a QNN context binary made with Qualcomm's tools; it holds model data, not Qualcomm code.

Qualcomm, Snapdragon and Hexagon are trademarks of Qualcomm Incorporated.

## 3. Open-source parts inside the APK

| Part | Version | License | Copyright | Source |
|---|---|---|---|---|
| sherpa-onnx (JNI library built from source with QNN on, and the Java/Kotlin API from the AAR) | 2.0.4 | Apache-2.0 | Xiaomi Corporation and the k2-fsa / Next-gen Kaldi contributors | https://github.com/k2-fsa/sherpa-onnx |
| ONNX Runtime (`libonnxruntime.so`, `libonnxruntime4j_jni.so`, Java API), Android build from csukuangfj/onnxruntime-libs | 1.28.2 | MIT | Copyright (c) Microsoft Corporation | https://github.com/microsoft/onnxruntime |
| Misaki English G2P: US/UK dictionaries (in `assets/g2p`) and the lexicon logic ported to Kotlin | | Apache-2.0 | hexgrad | https://github.com/hexgrad/misaki |
| Averaged-perceptron POS tagger weights (`assets/g2p/tagger.bin`), ported to Kotlin | | MIT | Matthew Honnibal, Steven Loria, NLTK Project | https://github.com/sloria/textblob-aptagger , https://github.com/nltk/nltk_data |
| CPython for Android (`libpython3.14.so`, the launcher `libpylaunch.so`, the standard library in `assets/ytrt/python.zip`), python.org's official build | 3.14.11 | PSF-2.0 | Python Software Foundation | https://www.python.org/downloads/android/ |
| Libraries in that Python build: OpenSSL (`libssl_python.so`, `libcrypto_python.so`), SQLite (`libsqlite3_python.so`), and bzip2, xz, libffi and the others built into its modules | | Apache-2.0 (OpenSSL), public domain (SQLite), BSD-style / 0BSD / MIT (the rest) | their authors | https://github.com/python/cpython , https://github.com/beeware/cpython-android-source-deps |
| yt-dlp (`assets/ytrt/yt-dlp`, the official zipimport release, which bundles yt-dlp-ejs; the app updates it with yt-dlp's own `-U`) | 2026.12.12 at build time | Unlicense | yt-dlp contributors | https://github.com/yt-dlp/yt-dlp |
| QuickJS-NG (`libqjs.so`, yt-dlp's JavaScript runtime), built from source | 0.18.0 | MIT | Fabrice Bellard, Charlie Gordon, Ben Noordhuis, Saúl Ibarra Corretgé and contributors | https://github.com/quickjs-ng/quickjs |
| **FFmpeg** (`libffmpeg.so`, `libffprobe.so`), built from source | 7.1.6 | **LGPL-2.1-or-later** (no `--enable-gpl`, no `--enable-nonfree`) | the FFmpeg developers | https://ffmpeg.org |
| LAME MP3 encoder, built into that FFmpeg | 3.100 | LGPL-2.0-or-later | the LAME developers | https://lame.sourceforge.io |
| Jetpack Compose, Material 3, AndroidX (activity, core, lifecycle, graphics) | | Apache-2.0 | The Android Open Source Project | https://developer.android.com/jetpack |
| AndroidX Media3 (ExoPlayer, Transformer, Effect, UI Compose, Inspector) | 1.11.1 | Apache-2.0 | The Android Open Source Project | https://github.com/androidx/media |
| Kotlin standard library, kotlinx.coroutines | | Apache-2.0 | JetBrains s.r.o. and contributors | https://github.com/JetBrains/kotlin |
| Apache Commons Compress | 1.27.1 | Apache-2.0 | The Apache Software Foundation | https://commons.apache.org/proper/commons-compress/ |

### The YouTube runtime and FFmpeg build

`scripts/build-ytdlp-runtime.sh` builds the whole YouTube runtime in GitHub Actions from pinned upstream sources (every download checked by SHA-256, git sources by tag): python.org's CPython for Android, a three-line launcher, the official yt-dlp release, QuickJS-NG, LAME and FFmpeg. Nothing from youtubedl-android is used.

FFmpeg is configured with `--disable-everything` plus only what the app needs (stream-copy merging of YouTube's video and audio, MP3 / M4A / WAV export, and reading the audio of shared files), with LAME for MP3, and without `--enable-gpl` or `--enable-nonfree`; the build stops if either is on. So FFmpeg and LAME here are under the GNU LGPL. They run as separate programs that the app starts; they are not linked into the app's own code. No video is encoded with FFmpeg: Clip's MP4 export uses Android's own encoders through Media3.

Source code: FFmpeg `n7.1.6` from https://github.com/FFmpeg/FFmpeg and LAME 3.100 from https://lame.sourceforge.io , unmodified, built with the configure line in `scripts/build-ytdlp-runtime.sh`. If either source ever stops being available, ask in this repository's Issues and the source for the version shipped in a given build will be provided.

### Apache Commons Compress NOTICE

```
Apache Commons Compress
Copyright 2002-2024 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

## 4. Downloaded when you ask (not inside the APK)

The app downloads these from sherpa-onnx's GitHub releases on first setup or from Settings. SpeechKit 404 does not change them.

| Model | License | By | Notes |
|---|---|---|---|
| Kokoro-82M v1.0 (`kokoro-int8-multi-lang-v1_0` or `kokoro-multi-lang-v1_0`, sherpa-onnx ONNX conversion) | Apache-2.0 | hexgrad | The download also holds jieba dictionaries (MIT) and espeak-ng data (GPL-3.0-or-later) that sherpa-onnx packs with it; SpeechKit 404 reads only the model, voices, tokens and lexicons. |
| Parakeet TDT 0.6B v2 (`sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8`, sherpa-onnx ONNX conversion) | CC-BY-4.0 | NVIDIA | Attribution: "Parakeet TDT 0.6B v2" by NVIDIA, https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2 , licensed CC BY 4.0, https://creativecommons.org/licenses/by/4.0/ . Converted to ONNX and int8 by sherpa-onnx; no other changes. |
| Parakeet NPU pack (`sherpa-onnx-qnn-SM8750-binary-parakeet-tdt-0.6b-v2-…`) | CC-BY-4.0 (the model) | NVIDIA; compiled by sherpa-onnx | The same Parakeet model, compiled by sherpa-onnx into QNN context binaries for the Snapdragon 8 Elite NPU. Same attribution as above. |
| Silero VAD (`silero_vad.onnx`) | MIT | Silero Team | https://github.com/snakers4/silero-vad |
| yt-dlp updates (downloaded by yt-dlp's own `-U` every few days before YouTube use) | Unlicense | yt-dlp contributors | https://github.com/yt-dlp/yt-dlp |

## 5. License texts

- GNU GPL version 3: [LICENSE](LICENSE), or https://www.gnu.org/licenses/gpl-3.0.txt
- GNU LGPL version 2.1: https://www.gnu.org/licenses/old-licenses/lgpl-2.1.txt (FFmpeg); version 2: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.txt (LAME)
- Python Software Foundation License 2: https://docs.python.org/3/license.html
- Creative Commons Attribution 4.0: https://creativecommons.org/licenses/by/4.0/legalcode
- The Unlicense: https://unlicense.org
- Qualcomm AI Stack License: `LICENSE.pdf` in https://repo1.maven.org/maven2/com/qualcomm/qti/qnn-runtime/2.40.0/qnn-runtime-2.40.0.aar

### MIT License

Applies to ONNX Runtime (Copyright (c) Microsoft Corporation), Silero VAD (Copyright (c) Silero Team), QuickJS-NG (Copyright (c) Fabrice Bellard, Charlie Gordon and the QuickJS-NG contributors) and the perceptron tagger weights (Copyright (c) Matthew Honnibal and Steven Loria), each under its own copyright line as given in its source.

```
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Apache License 2.0

Applies to sherpa-onnx, Kokoro-82M, Misaki, AndroidX, Jetpack Compose, Media3, Kotlin, kotlinx.coroutines and Apache Commons Compress.

```
                                 Apache License
                           Version 2.0, January 2004
                        http://www.apache.org/licenses/

   TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

   1. Definitions.

      "License" shall mean the terms and conditions for use, reproduction,
      and distribution as defined by Sections 1 through 9 of this document.

      "Licensor" shall mean the copyright owner or entity authorized by
      the copyright owner that is granting the License.

      "Legal Entity" shall mean the union of the acting entity and all
      other entities that control, are controlled by, or are under common
      control with that entity. For the purposes of this definition,
      "control" means (i) the power, direct or indirect, to cause the
      direction or management of such entity, whether by contract or
      otherwise, or (ii) ownership of fifty percent (50%) or more of the
      outstanding shares, or (iii) beneficial ownership of such entity.

      "You" (or "Your") shall mean an individual or Legal Entity
      exercising permissions granted by this License.

      "Source" form shall mean the preferred form for making modifications,
      including but not limited to software source code, documentation
      source, and configuration files.

      "Object" form shall mean any form resulting from mechanical
      transformation or translation of a Source form, including but
      not limited to compiled object code, generated documentation,
      and conversions to other media types.

      "Work" shall mean the work of authorship, whether in Source or
      Object form, made available under the License, as indicated by a
      copyright notice that is included in or attached to the work
      (an example is provided in the Appendix below).

      "Derivative Works" shall mean any work, whether in Source or Object
      form, that is based on (or derived from) the Work and for which the
      editorial revisions, annotations, elaborations, or other modifications
      represent, as a whole, an original work of authorship. For the purposes
      of this License, Derivative Works shall not include works that remain
      separable from, or merely link (or bind by name) to the interfaces of,
      the Work and Derivative Works thereof.

      "Contribution" shall mean any work of authorship, including
      the original version of the Work and any modifications or additions
      to that Work or Derivative Works thereof, that is intentionally
      submitted to Licensor for inclusion in the Work by the copyright owner
      or by an individual or Legal Entity authorized to submit on behalf of
      the copyright owner. For the purposes of this definition, "submitted"
      means any form of electronic, verbal, or written communication sent
      to the Licensor or its representatives, including but not limited to
      communication on electronic mailing lists, source code control systems,
      and issue tracking systems that are managed by, or on behalf of, the
      Licensor for the purpose of discussing and improving the Work, but
      excluding communication that is conspicuously marked or otherwise
      designated in writing by the copyright owner as "Not a Contribution."

      "Contributor" shall mean Licensor and any individual or Legal Entity
      on behalf of whom a Contribution has been received by Licensor and
      subsequently incorporated within the Work.

   2. Grant of Copyright License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      copyright license to reproduce, prepare Derivative Works of,
      publicly display, publicly perform, sublicense, and distribute the
      Work and such Derivative Works in Source or Object form.

   3. Grant of Patent License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      (except as stated in this section) patent license to make, have made,
      use, offer to sell, sell, import, and otherwise transfer the Work,
      where such license applies only to those patent claims licensable
      by such Contributor that are necessarily infringed by their
      Contribution(s) alone or by combination of their Contribution(s)
      with the Work to which such Contribution(s) was submitted. If You
      institute patent litigation against any entity (including a
      cross-claim or counterclaim in a lawsuit) alleging that the Work
      or a Contribution incorporated within the Work constitutes direct
      or contributory patent infringement, then any patent licenses
      granted to You under this License for that Work shall terminate
      as of the date such litigation is filed.

   4. Redistribution. You may reproduce and distribute copies of the
      Work or Derivative Works thereof in any medium, with or without
      modifications, and in Source or Object form, provided that You
      meet the following conditions:

      (a) You must give any other recipients of the Work or
          Derivative Works a copy of this License; and

      (b) You must cause any modified files to carry prominent notices
          stating that You changed the files; and

      (c) You must retain, in the Source form of any Derivative Works
          that You distribute, all copyright, patent, trademark, and
          attribution notices from the Source form of the Work,
          excluding those notices that do not pertain to any part of
          the Derivative Works; and

      (d) If the Work includes a "NOTICE" text file as part of its
          distribution, then any Derivative Works that You distribute must
          include a readable copy of the attribution notices contained
          within such NOTICE file, excluding those notices that do not
          pertain to any part of the Derivative Works, in at least one
          of the following places: within a NOTICE text file distributed
          as part of the Derivative Works; within the Source form or
          documentation, if provided along with the Derivative Works; or,
          within a display generated by the Derivative Works, if and
          wherever such third-party notices normally appear. The contents
          of the NOTICE file are for informational purposes only and
          do not modify the License. You may add Your own attribution
          notices within Derivative Works that You distribute, alongside
          or as an addendum to the NOTICE text from the Work, provided
          that such additional attribution notices cannot be construed
          as modifying the License.

      You may add Your own copyright statement to Your modifications and
      may provide additional or different license terms and conditions
      for use, reproduction, or distribution of Your modifications, or
      for any such Derivative Works as a whole, provided Your use,
      reproduction, and distribution of the Work otherwise complies with
      the conditions stated in this License.

   5. Submission of Contributions. Unless You explicitly state otherwise,
      any Contribution intentionally submitted for inclusion in the Work
      by You to the Licensor shall be under the terms and conditions of
      this License, without any additional terms or conditions.
      Notwithstanding the above, nothing herein shall supersede or modify
      the terms of any separate license agreement you may have executed
      with Licensor regarding such Contributions.

   6. Trademarks. This License does not grant permission to use the trade
      names, trademarks, service marks, or product names of the Licensor,
      except as required for reasonable and customary use in describing the
      origin of the Work and reproducing the content of the NOTICE file.

   7. Disclaimer of Warranty. Unless required by applicable law or
      agreed to in writing, Licensor provides the Work (and each
      Contributor provides its Contributions) on an "AS IS" BASIS,
      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
      implied, including, without limitation, any warranties or conditions
      of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A
      PARTICULAR PURPOSE. You are solely responsible for determining the
      appropriateness of using or redistributing the Work and assume any
      risks associated with Your exercise of permissions under this License.

   8. Limitation of Liability. In no event and under no legal theory,
      whether in tort (including negligence), contract, or otherwise,
      unless required by applicable law (such as deliberate and grossly
      negligent acts) or agreed to in writing, shall any Contributor be
      liable to You for damages, including any direct, indirect, special,
      incidental, or consequential damages of any character arising as a
      result of this License or out of the use or inability to use the
      Work (including but not limited to damages for loss of goodwill,
      work stoppage, computer failure or malfunction, or any and all
      other commercial damages or losses), even if such Contributor
      has been advised of the possibility of such damages.

   9. Accepting Warranty or Additional Liability. While redistributing
      the Work or Derivative Works thereof, You may choose to offer,
      and charge a fee for, acceptance of support, warranty, indemnity,
      or other liability obligations and/or rights consistent with this
      License. However, in accepting such obligations, You may act only
      on Your own behalf and on Your sole responsibility, not on behalf
      of any other Contributor, and only if You agree to indemnify,
      defend, and hold each Contributor harmless for any liability
      incurred by, or claims asserted against, such Contributor by reason
      of your accepting any such warranty or additional liability.

   END OF TERMS AND CONDITIONS

   APPENDIX: How to apply the Apache License to your work.

      To apply the Apache License to your work, attach the following
      boilerplate notice, with the fields enclosed by brackets "[]"
      replaced with your own identifying information. (Don't include
      the brackets!)  The text should be enclosed in the appropriate
      comment syntax for the file format. We also recommend that a
      file or class name and description of purpose be included on the
      same "printed page" as the copyright notice for easier
      identification within third-party archives.

   Copyright [yyyy] [name of copyright owner]

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
```
