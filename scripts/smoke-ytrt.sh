#!/system/bin/sh
# Runs inside an Android emulator (adb shell), from /data/local/tmp/ytrt: checks that the
# YouTube runtime's programs start and work. arm64 code runs through the image's ARM translation.
set -e
R=/data/local/tmp/ytrt
cd $R
J=$R/jni/arm64-v8a
mkdir -p py/lib bin tmp
[ -d py/lib/python3.14 ] || unzip -q assets/ytrt/python.zip -d py/lib
ln -sf $J/libffmpeg.so bin/ffmpeg; ln -sf $J/libffprobe.so bin/ffprobe; ln -sf $J/libqjs.so bin/qjs
cat /system/etc/security/cacerts/* /apex/com.android.conscrypt/cacerts/* 2>/dev/null | sed -n '/BEGIN CERT/,/END CERT/p' > cacert.pem
export PYTHONHOME=$R/py LD_LIBRARY_PATH=$J SSL_CERT_FILE=$R/cacert.pem HOME=$R TMPDIR=$R/tmp PYTHONUTF8=1 PATH=$R/bin:$PATH
PY="$J/libpylaunch.so"
echo "== python"; $PY -c 'import sys, ssl, sqlite3, ctypes; print(sys.version); print(ssl.OPENSSL_VERSION)'
echo "== https"; $PY -c 'import urllib.request; print(urllib.request.urlopen("https://github.com", timeout=30).status)'
echo "== quickjs"; bin/qjs -e 'console.log("qjs", 6*7)'
echo "== yt-dlp"; $PY assets/ytrt/yt-dlp --version
echo "== ffmpeg"; bin/ffmpeg -hide_banner -version | head -3
$PY -c 'import wave,math,struct
w=wave.open("tmp/t.wav","wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000)
w.writeframes(b"".join(struct.pack("<h", int(8000*math.sin(i/10))) for i in range(48000))); w.close()'
bin/ffmpeg -hide_banner -nostdin -y -i tmp/t.wav -codec:a libmp3lame -b:a 128k tmp/t.mp3
bin/ffmpeg -hide_banner -nostdin -y -i tmp/t.wav -c:a aac -b:a 128k -movflags +faststart tmp/t.m4a
bin/ffmpeg -hide_banner -nostdin -y -i tmp/t.m4a -vn -codec:a pcm_s16le tmp/t2.wav
bin/ffprobe -hide_banner -v error -show_entries format=format_name,duration -of csv=p=0 tmp/t.mp3
bin/ffprobe -hide_banner -v error -show_entries format=format_name,duration -of csv=p=0 tmp/t.m4a
echo "== yt-dlp download + merge (direct file)"
$PY assets/ytrt/yt-dlp --ignore-config --no-cache-dir --ffmpeg-location $R/bin --js-runtimes quickjs:$R/bin/qjs \
  --newline --progress -o "tmp/%(id)s.%(ext)s" --print after_move:FILE=%\(filepath\)s "https://www.w3schools.com/html/mov_bbb.mp4"
echo "== yt-dlp YouTube (may hit YouTube's bot check from a data centre)"
$PY assets/ytrt/yt-dlp --ignore-config --no-cache-dir --ffmpeg-location $R/bin --js-runtimes quickjs:$R/bin/qjs -v \
  -f "bv*[height<=360][ext=mp4]+ba[ext=m4a]/b" --merge-output-format mp4 -o "tmp/yt.%(ext)s" \
  "https://www.youtube.com/watch?v=jNQXAC9IVRw" 2>&1 | tail -40 || true
ls -l tmp
echo SMOKE-OK
