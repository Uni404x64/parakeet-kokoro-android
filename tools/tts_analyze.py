import sys, numpy as np, wave
for fn in sys.argv[1:]:
    w=wave.open(fn); x=np.frombuffer(w.readframes(w.getnframes()),"<i2").astype(np.float32)/32768; sr=w.getframerate()
    X=np.abs(np.fft.rfft(x))**2; f=np.fft.rfftfreq(len(x),1/sr)
    hi=X[f>7000].sum()/X.sum()
    fr=x[:len(x)//480*480].reshape(-1,480); r=np.sqrt((fr**2).mean(1))
    print(fn.split('/')[-1], "hi>7k %.4f"%hi, "floor10 %.1f dB"%(20*np.log10(np.percentile(r,10)+1e-9)), "peak %.2f"%np.abs(x).max())
