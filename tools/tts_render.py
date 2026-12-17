# Test-only: renders Kokoro through sherpa-onnx's Python wheel in CI to check
# the audio itself (levels, hiss, high-frequency noise). Not part of the app.
import sys, numpy as np, sherpa_onnx as so, wave
d, model, out, sid = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
threads = int(sys.argv[5]) if len(sys.argv) > 5 else 4
cfg = so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(kokoro=so.OfflineTtsKokoroModelConfig(
    model=f"{d}/{model}", voices=f"{d}/voices.bin", tokens=f"{d}/tokens.txt",
    lexicon=f"{d}/lexicon-us-en.txt,{d}/lexicon-zh.txt"), num_threads=threads, provider="cpu"), max_num_sentences=1)
t = so.OfflineTts(cfg)
txt = ("Hello there. This is a test of the Kokoro voice, reading a few lines so we can listen for static. "
       "The quick brown fox jumps over the lazy dog.")
a = t.generate(txt, sid=sid, speed=1.0)
x = np.array(a.samples, dtype=np.float32)
w = wave.open(out, "wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(a.sample_rate)
w.writeframes((np.clip(x, -1, 1) * 32767).astype("<i2").tobytes()); w.close()
