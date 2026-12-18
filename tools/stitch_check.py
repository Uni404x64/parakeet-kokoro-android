# Test-only: a Python copy of the app's chunking rules (Transcriber.kt + SpeechStitch.kt):
# VAD parts padded 0.28 s each side, joined when the gap is under 0.3 s and the total fits
# one pass, long ranges read in passes overlapping by 3.5 s and joined at a timestamp seam,
# then split into sentences. Run with a normal pass limit and a tiny one to force seams.
import sys, wave, numpy as np, sherpa_onnx as so
P = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"
R = 16000
rec = so.OfflineRecognizer.from_transducer(
    encoder=f"{P}/encoder.int8.onnx", decoder=f"{P}/decoder.int8.onnx", joiner=f"{P}/joiner.int8.onnx",
    tokens=f"{P}/tokens.txt", num_threads=4, model_type="nemo_transducer")
M = "\u2581"

def load(path):
    w = wave.open(path); n = w.getnframes()
    x = np.frombuffer(w.readframes(n), dtype="<i2").astype(np.float32) / 32768
    return x.reshape(-1, w.getnchannels()).mean(axis=1)

def recog(x):
    s = rec.create_stream(); s.accept_waveform(R, x); rec.decode_stream(s)
    return s.result.text.strip(), list(s.result.tokens), list(s.result.timestamps)

def words(tokens, ts, base, end):
    out = []; cur = ""; st = 0.0
    for t, a in zip(tokens, ts):
        opens = t.startswith(M) or t.startswith(" ") or cur == ""
        if opens:
            if cur.strip(): out.append([cur.strip(), st, base + a])
            cur = ""; st = base + a
        cur += t.replace(M, " ").lstrip() if opens else t
    if cur.strip(): out.append([cur.strip(), st, end])
    return out

def plain(s): return "".join(c for c in s.lower() if c.isalnum())

def stitch(a, b, a_end, b_start):
    seam = (a_end + b_start) / 2
    left = [w for w in a if (w[1] + w[2]) / 2 < seam]; right = [w for w in b if (w[1] + w[2]) / 2 >= seam]
    if left and right and plain(left[-1][0]) == plain(right[0][0]) and abs(right[0][1] - left[-1][1]) < 0.35: right = right[1:]
    return left + right

def passes(total, limit, overlap):
    if total <= limit: return [(0, total)]
    step = max(limit - overlap, limit // 2); out = []; s = 0
    while True:
        e = min(total, s + limit); out.append((s, e))
        if e >= total: return out
        s += step

def read(x, a, b, limit, lines):
    seg = x[a:b]; ws = []; prev_end = 0
    for i, (p0, p1) in enumerate(passes(len(seg), limit, int(3.5 * R))):
        text, toks, ts = recog(seg[p0:p1])
        base = (a + p0) / R; end = (a + p1) / R
        w = words(toks, ts, base, end)
        ws = w if i == 0 else stitch(ws, w, prev_end, base); prev_end = end
    cur = []
    for w in ws:
        cur.append(w)
        if w[0].rstrip("\"')").endswith((".", "?", "!")): lines.append(cur); cur = []
    if cur: lines.append(cur)

def run(x, limit_sec):
    limit = int(limit_sec * R); pad = int(0.28 * R)
    cfg = so.VadModelConfig(); v = cfg.silero_vad
    v.model = "silero_vad.onnx"; v.threshold = 0.45; v.min_silence_duration = 0.35; v.min_speech_duration = 0.2
    v.window_size = 512; v.max_speech_duration = max(limit_sec - 1.2, 2); cfg.sample_rate = R
    vad = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=600)
    ranges = []
    def drain():
        while not vad.empty():
            s0 = vad.front.start; s1 = s0 + len(vad.front.samples); vad.pop()
            ranges.append((max(0, s0 - pad), min(len(x), s1 + pad)))
    for i in range(0, len(x) - 511, 512): vad.accept_waveform(x[i:i + 512]); drain()
    vad.flush(); drain()
    joined = []
    for a, b in ranges:
        if joined and a - joined[-1][1] < int(0.3 * R) and max(b, joined[-1][1]) - joined[-1][0] <= limit:
            joined[-1] = (joined[-1][0], max(b, joined[-1][1]))
        else:
            if joined: a = max(a, joined[-1][1])
            joined.append((a, b))
    lines = []
    for a, b in joined: read(x, a, b, limit, lines)
    print(f"== pass limit {limit_sec}s: {len(ranges)} VAD parts -> {len(joined)} ranges")
    for l in lines: print(f"   [{l[0][1]:6.2f}-{l[-1][2]:6.2f}] " + " ".join(w[0] for w in l))
    return " ".join(w[0] for l in lines for w in l)

# Real speech: the model's test clips glued with 0.15 s, 0.5 s and 1.5 s gaps.
clips = [load(p) for p in sys.argv[1:]] * 4  # repeated, so there is enough speech to need seams
gaps = [0.15, 0.5, 1.5]
x = np.concatenate([np.concatenate([c, np.zeros(int(gaps[i % 3] * R), np.float32)]) for i, c in enumerate(clips)])
print(f"{len(x)/R:.1f}s of test speech from {len(clips)} clips")
t, toks, ts = recog(clips[0]); print("token sample:", list(zip(toks[:12], [round(v, 2) for v in ts[:12]])))
ref = " ".join(recog(c)[0] for c in clips)
print("== each clip alone:\n  ", ref)
a = run(x, 60); b = run(x, 8)
print("VAD path, 60 s vs 8 s passes same words:", plain(a) == plain(b))
for lim in (60, 9, 6):
    lines = []; read(x, 0, len(x), int(lim * R), lines)  # one range in overlapping passes, like the no-VAD fallback
    got = " ".join(w[0] for l in lines for w in l)
    print(f"== whole clip in {lim}s passes, seams at the overlap midpoints:\n   {got}")
    print("   same words as reading each clip alone:", plain(got) == plain(ref))
