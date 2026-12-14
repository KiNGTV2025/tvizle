import numpy as np
from dsp import *
t=np.arange(SR*3)/SR
x=.35*np.sin(2*np.pi*60*t)+.06*np.sin(2*np.pi*4000*t)   # bas + zayıf tiz: kırpma/sınırlama ara-modülasyonu (çızırtı) testi
def im(y):
    y=y[SR:];n=len(y);S=np.abs(np.fft.rfft(y*np.hanning(n)))/n*2
    f=lambda hz:S[int(round(hz*n/SR))-2:int(round(hz*n/SR))+3].max()
    c=f(4000);sb=max(f(4000+60*k) for k in(-2,-1,1,2))
    return 20*np.log10(sb/c+1e-12)
for nm,fn in(('eski',old_chain),('yeni',new_chain)):
    y=fn(x,200);print(nm,'60Hz+4kHz @pct200: yan-bant/4kHz = %.1f dB  tepe %.3f  RMS %.1f dBFS'%(im(y),np.abs(y[SR:]).max(),20*np.log10(np.sqrt((y[SR:]**2).mean()))))
y=new_chain(x,100);print('yeni @pct100 kazanç (dB):',20*np.log10(np.sqrt((y[SR:]**2).mean())/np.sqrt((x[SR:]**2).mean())))
# darbe (alkış/patlama) testi: tek 0.95 tepeli kısa sinyal @%200 -> tepe aşımı var mı
x2=np.zeros(SR);x2[20000:20010]=.95*np.sin(np.linspace(0,np.pi,10));x2[:]+=.05*np.sin(2*np.pi*500*np.arange(SR)/SR)
for nm,fn in(('eski',old_chain),('yeni',new_chain)):
    y=fn(x2,200);print(nm,'darbe tepe %.3f'%np.abs(y).max())
