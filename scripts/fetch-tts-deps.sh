#!/usr/bin/env bash
# Downloads what the natural reader needs, every file pinned by SHA-256:
#  - ONNX Runtime's Java API (classes.jar + libonnxruntime4j_jni.so) from the exact ORT
#    1.28.2 build sherpa-onnx 2.0.4 links against, so the app keeps one libonnxruntime.so
#  - Misaki's English dictionaries (hexgrad/misaki, Apache-2.0)
#  - NLTK's averaged-perceptron POS tagger (MIT)
# then builds app/src/main/assets/g2p with scripts/prep-g2p.py (build time only).
set -euo pipefail
T=$(mktemp -d)
get() { curl -fsSL --retry 3 -o "$2" "$1"; echo "$3  $2" | sha256sum -c - >/dev/null; }

get https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip \
  "$T/ort.zip" 01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d
unzip -q -o "$T/ort.zip" classes.jar jni/arm64-v8a/libonnxruntime4j_jni.so -d "$T/ort"
mkdir -p app/libs app/ortlibs/arm64-v8a
cp "$T/ort/classes.jar" app/libs/onnxruntime-1.28.2.jar
cp "$T/ort/jni/arm64-v8a/libonnxruntime4j_jni.so" app/ortlibs/arm64-v8a/

M=https://raw.githubusercontent.com/hexgrad/misaki/fba1236595f2d2bf21d414ba6e57d25256afada3/misaki/data
mkdir -p "$T/misaki"
get $M/us_gold.json "$T/misaki/us_gold.json" dc414872a49a28ae6c141463d502fd945f3b2fde040484fdc47d00cc4612686f
get $M/us_silver.json "$T/misaki/us_silver.json" de8f67be911bb6c659187b4a65fd966b6a30e56350e0f790d763210b053ac475
get $M/gb_gold.json "$T/misaki/gb_gold.json" 29e62f4b60261c88f7f3c2c7811ca3825978948090b72d2b27d565b729282f71
get $M/gb_silver.json "$T/misaki/gb_silver.json" 48131e2d92ccc41655f4543e87e0f938e71463eb5a54be7f0693bb712ebb6bce

get https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/taggers/averaged_perceptron_tagger_eng.zip \
  "$T/tagger.zip" 6025f530624335c67d6547d44757b357b4e79bae030a0383e9887a92c1718f0b
unzip -q -o "$T/tagger.zip" -d "$T"

python3 scripts/prep-g2p.py "$T/misaki" "$T/averaged_perceptron_tagger_eng" app/src/main/assets/g2p
rm -rf "$T"
