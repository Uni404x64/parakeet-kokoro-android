#!/usr/bin/env bash
# Builds sherpa-onnx (JNI, TTS on) with Qualcomm QNN so Parakeet can run on the
# Snapdragon NPU. Output: qnn-out/*.so (sherpa jni + onnxruntime + 4 QNN runtime libs).
set -euxo pipefail

VER=v2.0.4
QNN=2.40.0.251030
REL=https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models-qnn
OUT=$PWD/qnn-out
mkdir -p "$OUT" build-src && cd build-src

[ -d sherpa-onnx ] || git clone --depth 1 --branch "$VER" https://github.com/k2-fsa/sherpa-onnx.git
cd sherpa-onnx

curl -fSL -o qnn-include.tar.bz2 "$REL/qnn-include-$QNN.tar.bz2"
tar xf qnn-include.tar.bz2 && rm qnn-include.tar.bz2
export QNN_SDK_ROOT=$PWD/qnn-include-$QNN

export ANDROID_NDK=${ANDROID_NDK:-$ANDROID_NDK_LATEST_HOME}
export SHERPA_ONNX_ENABLE_TTS=ON
export SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF
export SHERPA_ONNX_ENABLE_QNN=ON
export SHERPA_ONNX_ENABLE_BINARY=OFF
export SHERPA_ONNX_ENABLE_C_API=OFF
export SHERPA_ONNX_ANDROID_PLATFORM=android-26
./build-android-arm64-v8a.sh

cp -v build-android-arm64-v8a/install/lib/libsherpa-onnx-jni.so "$OUT/"
cp -v build-android-arm64-v8a/install/lib/libonnxruntime.so "$OUT/"

curl -fSL -o qnn-libs.tar.bz2 "$REL/qnn-libs-$QNN.tar.bz2"
tar xf qnn-libs.tar.bz2 && rm qnn-libs.tar.bz2
# Only what the S25 (Hexagon v79) needs at runtime; skips the 74 MB prepare lib.
for f in libQnnHtp.so libQnnSystem.so libQnnHtpV79Skel.so libQnnHtpV79Stub.so; do
  cp -v "qnn-libs-$QNN/$f" "$OUT/"
done
ls -lh "$OUT"
