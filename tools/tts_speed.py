# Test-only: times Kokoro generation in CI. Not part of the app.
import sys,time,sherpa_onnx as so
d,m=sys.argv[1],sys.argv[2]
t=so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(kokoro=so.OfflineTtsKokoroModelConfig(model=f"{d}/{m}",voices=f"{d}/voices.bin",tokens=f"{d}/tokens.txt",lexicon=f"{d}/lexicon-us-en.txt"),num_threads=4)))
txt="This is a longer paragraph used only to time how fast the voice model runs. It has a few sentences, some commas, and ordinary words. We want a fair number."
t.generate("warm up",sid=0)
s=time.time(); a=t.generate(txt,sid=0); e=time.time()-s
print(m, "audio %.1fs gen %.1fs => %.1fx realtime"%(len(a.samples)/a.sample_rate,e,len(a.samples)/a.sample_rate/e))
