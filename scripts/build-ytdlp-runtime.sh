#!/usr/bin/env bash
# Builds the YouTube downloader's runtime from upstream sources only, no youtubedl-android:
#  - CPython for Android (python.org's official build, PSF-2.0) + a tiny launcher
#  - yt-dlp (Unlicense), the official zipimport release with the EJS solver bundled
#  - QuickJS-NG (MIT), the JavaScript runtime yt-dlp needs for YouTube
#  - FFmpeg (LGPL-2.1-or-later, no --enable-gpl) with LAME (LGPL) for MP3, as two programs
# Output, in $OUT:
#   jni/   libpython3.x.so, lib*_python.so, libpylaunch.so, libqjs.so, libffmpeg.so, libffprobe.so
#   assets/ytrt/python.zip   (the standard library), assets/ytrt/yt-dlp, assets/ytrt/VERSIONS
# Every download is pinned by SHA-256 (git sources by tag).
set -euo pipefail

PY_VER=3.14.11
PY_SHA256=7d4ee7897a964d7045a4f0938d19491583a5e747165d69ad25dfa038189e8ab4
YTDLP_VER=2026.12.12
YTDLP_SHA256=64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf
QJS_TAG=v0.18.0
FFMPEG_TAG=n7.1.6
LAME_SHA256=ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e
API=26

ROOT=$PWD
OUT=${OUT:-$ROOT/ytrt-out}
W=$ROOT/ytrt-build
JNI=$OUT/jni/arm64-v8a
rm -rf "$OUT"; mkdir -p "$JNI" "$OUT/assets/ytrt" "$W"
cd "$W"

NDK=${ANDROID_NDK:-${ANDROID_NDK_LATEST_HOME:-$ANDROID_NDK_HOME}}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
CC=$TC/bin/aarch64-linux-android$API-clang
STRIP=$TC/bin/llvm-strip

get() { curl -fSL --retry 3 -o "$2" "$1"; }
check() {
  local got; got=$(sha256sum "$1" | cut -d' ' -f1)
  if [ -z "$2" ]; then echo "::warning::$1 not pinned yet; SHA-256 $got"; return 0; fi
  [ "$got" = "$2" ] || { echo "::error::$1 SHA-256 $got, expected $2"; exit 1; }
}

# ---- CPython (official Android release) ---------------------------------------------
get "https://www.python.org/ftp/python/$PY_VER/python-$PY_VER-aarch64-linux-android.tar.gz" py.tgz
check py.tgz "$PY_SHA256"
mkdir -p py && tar xzf py.tgz -C py
PREFIX=$(dirname "$(find py -type f -name 'libpython3*.so' | head -1)")/..
PREFIX=$(cd "$PREFIX" && pwd)
PYMM=$(basename "$(find "$PREFIX/lib" -maxdepth 1 -type d -name 'python3.*' | head -1)")
echo "Python prefix: $PREFIX ($PYMM)"; ls "$PREFIX/lib"
# The JNI libraries python.org says an app needs: libpython and the lib*_python.so
# builds of OpenSSL and SQLite that its extension modules load.
cp "$PREFIX"/lib/libpython3*.so "$PREFIX"/lib/lib*_python.so "$JNI/"
for m in "$PREFIX/lib/$PYMM"/lib-dynload/_ssl*.so; do "$TC/bin/llvm-readelf" -d "$m" | grep NEEDED; done
# Standard library without what a downloader never needs.
( cd "$PREFIX/lib" && rm -rf "$PYMM"/{test,idlelib,tkinter,turtledemo,ensurepip,lib2to3,pydoc_data,__phello__} \
    && find "$PYMM" -name '__pycache__' -prune -exec rm -rf {} + \
    && zip -qr -9 "$OUT/assets/ytrt/python.zip" "$PYMM" )
# The launcher: the "python" program, which the app starts in its own process.
# It loads the lib*_python.so files from its own folder first: Python's extension modules
# (_ssl, _sqlite3) name them only by file name, and the dynamic linker then finds them
# already loaded, whatever library path the system honours.
cat > pylaunch.c <<'EOF'
#include <Python.h>
#include <dlfcn.h>
#include <limits.h>
#include <string.h>
#include <unistd.h>
static void preload(const char *dir, const char *name) {
    char p[PATH_MAX];
    snprintf(p, sizeof p, "%s/%s", dir, name);
    dlopen(p, RTLD_NOW | RTLD_GLOBAL);
}
int main(int argc, char **argv) {
    char exe[PATH_MAX];
    ssize_t n = readlink("/proc/self/exe", exe, sizeof exe - 1);
    if (n > 0) {
        exe[n] = 0;
        char *slash = strrchr(exe, '/');
        if (slash) {
            *slash = 0;
            preload(exe, "libcrypto_python.so");
            preload(exe, "libssl_python.so");
            preload(exe, "libsqlite3_python.so");
        }
    }
    return Py_BytesMain(argc, argv);
}
EOF
"$CC" -O2 -fPIE -pie -Wl,-rpath,'$ORIGIN' -I"$PREFIX/include/$PYMM" pylaunch.c -L"$PREFIX/lib" -l"${PYMM}" -ldl -o "$JNI/libpylaunch.so"

# ---- yt-dlp ------------------------------------------------------------------------
get "https://github.com/yt-dlp/yt-dlp/releases/download/$YTDLP_VER/yt-dlp" "$OUT/assets/ytrt/yt-dlp"
check "$OUT/assets/ytrt/yt-dlp" "$YTDLP_SHA256"

# ---- QuickJS-NG --------------------------------------------------------------------
git clone -q --depth 1 --branch "$QJS_TAG" https://github.com/quickjs-ng/quickjs.git qjs
cmake -S qjs -B qjs/build -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-$API \
  -DBUILD_SHARED_LIBS=OFF >/dev/null
cmake --build qjs/build -j"$(nproc)" --target qjs_exe >/dev/null 2>&1 || cmake --build qjs/build -j"$(nproc)" --target qjs
QJS_BIN=$(find qjs/build -maxdepth 2 -type f -name qjs | head -1)
cp "$QJS_BIN" "$JNI/libqjs.so"

# ---- LAME + FFmpeg (LGPL) ----------------------------------------------------------
get https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz lame.tgz
check lame.tgz "$LAME_SHA256"
tar xzf lame.tgz
SYS=$W/sysroot; mkdir -p "$SYS"
( cd lame-3.100 && CC="$CC" ./configure --host=aarch64-linux-android --prefix="$SYS" \
    --enable-static --disable-shared --disable-frontend --disable-decoder --disable-gtktest >/dev/null \
  && make -j"$(nproc)" >/dev/null && make install >/dev/null )

git clone -q --depth 1 --branch "$FFMPEG_TAG" https://github.com/FFmpeg/FFmpeg.git ffmpeg
cd ffmpeg
# LGPL only: no --enable-gpl, no --enable-nonfree. Only what the app uses: yt-dlp merging
# (stream copy), MP3 / M4A / WAV export, and reading the audio of shared files.
./configure --prefix="$W/ff-out" --target-os=android --arch=aarch64 --cpu=armv8-a --enable-cross-compile \
  --cc="$CC" --cxx="${CC}++" --nm="$TC/bin/llvm-nm" --ar="$TC/bin/llvm-ar" --ranlib="$TC/bin/llvm-ranlib" --strip="$STRIP" \
  --enable-pic --disable-shared --enable-static --disable-doc --disable-debug --disable-autodetect \
  --disable-everything --disable-network \
  --enable-ffmpeg --enable-ffprobe --disable-ffplay \
  --enable-libmp3lame --extra-cflags="-I$SYS/include" --extra-ldflags="-L$SYS/lib" \
  --enable-protocol=file,pipe \
  --enable-demuxer=mov,matroska,webm_dash_manifest,mp3,aac,wav,ogg,flac,asf,amr,avi,flv,mpegts,ac3,eac3,w64,aiff,caf,dts,m4v,h264,hevc \
  --enable-muxer=mp4,ipod,mov,matroska,webm,mp3,wav,adts,ogg,opus,flac,null \
  --enable-decoder=aac,aac_latm,mp3,mp3float,mp2,opus,vorbis,flac,alac,ac3,eac3,dca,amrnb,amrwb,wmav1,wmav2,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s32le,pcm_f32le,pcm_u8,pcm_alaw,pcm_mulaw,adpcm_ima_wav,adpcm_ms,gsm,gsm_ms \
  --enable-encoder=libmp3lame,aac,pcm_s16le,flac \
  --enable-parser=aac,aac_latm,mpegaudio,opus,vorbis,flac,ac3,dca,h264,hevc,vp8,vp9,av1 \
  --enable-bsf=aac_adtstoasc,h264_mp4toannexb,hevc_mp4toannexb,vp9_superframe,extract_extradata,null \
  --enable-filter=aresample,aformat,anull,atrim,asetpts,volume,null,format,copy \
  --enable-swresample >/dev/null
grep -E "CONFIG_GPL |CONFIG_NONFREE " config.h
if grep -qE "#define CONFIG_(GPL|NONFREE) 1" config.h; then echo "::error::FFmpeg was configured GPL or nonfree"; exit 1; fi
make -j"$(nproc)" >/dev/null
cp ffmpeg "$JNI/libffmpeg.so"; cp ffprobe "$JNI/libffprobe.so"
cd "$W"

"$STRIP" "$JNI"/libpylaunch.so "$JNI"/libqjs.so "$JNI"/libffmpeg.so "$JNI"/libffprobe.so
printf 'python=%s\nyt-dlp=%s\nquickjs-ng=%s\nffmpeg=%s\nlame=3.100\n' "$PY_VER" "$YTDLP_VER" "$QJS_TAG" "$FFMPEG_TAG" > "$OUT/assets/ytrt/VERSIONS"
ls -lh "$JNI" "$OUT/assets/ytrt"
for b in libpylaunch.so libqjs.so libffmpeg.so; do echo "$b:"; "$TC/bin/llvm-readelf" -d "$JNI/$b" | grep NEEDED; done
unzip -l "$OUT/assets/ytrt/python.zip" | grep -c lib-dynload
