#!/usr/bin/env python3
"""Build-time only (stdlib, no runtime Python): turns Misaki's English dictionaries and
NLTK's averaged-perceptron POS tagger into compact files the app reads from assets/g2p.

  prep-g2p.py <misaki data dir> <tagger dir> <out dir>

Dictionaries -> <us|gb>_<gold|silver>.tsv, one "word<TAB>phonemes" per line. A word whose
reading depends on its part of speech ("read", "record") is "word<TAB>@TAG=ps;TAG=ps", where
an empty ps means "no reading for this tag" (Misaki's None).

Tagger -> tagger.bin (big-endian, read by PosTagger.kt):
  int classes, then each class as UTF
  int tagdict size, then (word UTF, class index short)
  int features, then for each: feature UTF, short count, then count x (class short, weight int in thousandths, exact for these 3-decimal weights)
"""
import json, os, struct, sys

misaki, tagger, out = sys.argv[1:4]
os.makedirs(out, exist_ok=True)

for name in ("us_gold", "us_silver", "gb_gold", "gb_silver"):
    d = json.load(open(os.path.join(misaki, name + ".json"), encoding="utf-8"))
    with open(os.path.join(out, name + ".tsv"), "w", encoding="utf-8", newline="\n") as f:
        for k in sorted(d):
            v = d[k]
            if "\t" in k or "\n" in k:
                continue
            if isinstance(v, dict):
                v = "@" + ";".join(f"{t}={'' if p is None else p}" for t, p in sorted(v.items()))
            f.write(f"{k}\t{v}\n")

def find(suffix):
    return next(os.path.join(tagger, n) for n in os.listdir(tagger) if n.endswith(suffix))

weights = json.load(open(find(".weights.json"), encoding="utf-8"))
tagdict = json.load(open(find(".tagdict.json"), encoding="utf-8"))
classes = sorted(json.load(open(find(".classes.json"), encoding="utf-8")))
idx = {c: i for i, c in enumerate(classes)}

def utf(f, s):
    b = s.encode("utf-8")
    f.write(struct.pack(">H", len(b)) + b)

with open(os.path.join(out, "tagger.bin"), "wb") as f:
    f.write(struct.pack(">i", len(classes)))
    for c in classes:
        utf(f, c)
    f.write(struct.pack(">i", len(tagdict)))
    for w in sorted(tagdict):
        utf(f, w)
        f.write(struct.pack(">h", idx[tagdict[w]]))
    f.write(struct.pack(">i", len(weights)))
    for feat in sorted(weights):
        ws = weights[feat]
        utf(f, feat)
        f.write(struct.pack(">h", len(ws)))
        for c in sorted(ws):
            f.write(struct.pack(">hi", idx[c], round(ws[c] * 1000)))
print("g2p assets in", out, sorted(os.listdir(out)))
