# Test-only: runs the app's speech-to-text steps (Silero VAD with the app's settings,
# then Parakeet) through sherpa-onnx's Python wheel in CI, printing counts at each
# step. Used to find where a transcript goes missing. Not part of the app.
import sys, wave, numpy as np, sherpa_onnx as so

P = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"

def load_wav(path):
    w = wave.open(path)
    sr, ch, n = w.getframerate(), w.getnchannels(), w.getnframes()
    x = np.frombuffer(w.readframes(n), dtype="<i2").astype(np.float32) / 32768
    return x.reshape(-1, ch).mean(axis=1), sr

def app_resample(x, in_rate, out_rate=16000, block=2048):
    """Same linear resampler as the app's Resampler class, fed in blocks."""
    if in_rate == out_rate: return x
    step = in_rate / out_rate; pos = 0.0; prev = 0.0; has_prev = False; out = []
    for b in range(0, len(x), block):
        inp = x[b:b + block]
        src = np.concatenate([[prev], inp]) if has_prev else inp
        avail = len(src) - 1 - pos
        n = int(np.ceil(avail / step)) if avail > 0 else 0
        k = 0
        while k < n and pos + 1 < len(src):
            i = int(pos); f = pos - i
            out.append(src[i] * (1 - f) + src[i + 1] * f); k += 1; pos += step
        pos -= (len(src) - 1); prev = src[-1]; has_prev = True
    return np.array(out, dtype=np.float32)

rec = so.OfflineRecognizer.from_transducer(
    encoder=f"{P}/encoder.int8.onnx", decoder=f"{P}/decoder.int8.onnx", joiner=f"{P}/joiner.int8.onnx",
    tokens=f"{P}/tokens.txt", num_threads=4, model_type="nemo_transducer")

def recognize(samples):
    s = rec.create_stream(); s.accept_waveform(16000, samples); rec.decode_stream(s)
    return s.result.text.strip()

def run(name, x):
    cfg = so.VadModelConfig()
    cfg.silero_vad.model = "silero_vad.onnx"
    cfg.silero_vad.threshold = 0.45
    cfg.silero_vad.min_silence_duration = 0.35
    cfg.silero_vad.min_speech_duration = 0.2
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 20
    cfg.sample_rate = 16000
    vad = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)
    parts = texts = 0; out = []
    for i in range(0, len(x) - 511, 512):
        vad.accept_waveform(x[i:i + 512])
        while not vad.empty():
            # read the samples BEFORE pop(): the Python binding returns a reference
            seg = np.array(vad.front.samples, dtype=np.float32); vad.pop(); parts += 1
            t = recognize(seg)
            if t: texts += 1; out.append(t)
    vad.flush()
    while not vad.empty():
        seg = np.array(vad.front.samples, dtype=np.float32); vad.pop(); parts += 1
        t = recognize(seg)
        if t: texts += 1; out.append(t)
    whole = recognize(x[:16000 * 20])
    print(f"== {name}: {len(x)/16000:.1f}s, peak {np.abs(x).max():.2f}, VAD parts {parts}, with text {texts}")
    print("   VAD text:", " ".join(out)[:400])
    print("   first 20 s without VAD:", whole[:400])

for path in sys.argv[1:]:
    x, sr = load_wav(path)
    print(f"-- {path}: {sr} Hz")
    if sr == 16000: run(path, x)
    else:
        run(path + " (app resampler)", app_resample(x, sr))
