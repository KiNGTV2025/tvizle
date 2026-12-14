import numpy as np
from scipy.ndimage import minimum_filter1d
SR=48000
def old_chain(x,pct,tv=True):
    """Mevcut zincir: AutoGain(4x tepe tabanlı, tanh limiter) -> UmitBoost(+12dB*frac, 5ms lookahead, brickwall)"""
    frac=(pct-100)/100; boost=10**(frac*12/20)
    # AutoGain
    env=0;gain=1;ea=np.exp(-1/(SR*.002));er=np.exp(-1/(SR*.6));gd=np.exp(-1/(SR*.003));gu=np.exp(-1/(SR*.8))
    y=np.empty_like(x)
    for n,s in enumerate(x):
        p=abs(s);env+= (p-env)*(1-(ea if p>env else er))
        w=1.0 if env<.004 else min(max(.70/env,1),4.0)
        gain+= (w-gain)*(1-(gd if w<gain else gu))
        v=s*gain;m=abs(v)
        if m>.8:
            r=.18;v=np.sign(v)*(.8+r*np.tanh((m-.8)/r))
        y[n]=v
    x=np.clip(y,-1,1)
    # Boost
    fr=SR//200;delay=np.zeros(fr);pos=0;held=1;hold=0;g=1
    rel=1-np.exp(-1/(SR*.150));att=1-np.exp(-1/(fr/5))
    out=np.empty_like(x)
    for n,s in enumerate(x):
        pk=abs(s);b=boost
        need=.98/(pk*b) if (b>1 and pk*b>.98) else 1.0
        if need<=held: held=need;hold=fr
        elif hold>0: hold-=1
        else: held=min(need,held+(1-held)*rel)
        g+= (held-g)*(att if held<g else rel)
        yv=delay[pos]*b*g;delay[pos]=s;pos=(pos+1)%fr
        out[n]=np.clip(yv,-.98,.98)
    return out
def new_chain(x,pct,rms_lift=True,lift_cap=3.0):
    frac=(pct-100)/100; boost=10**(frac*12/20)
    L=int(SR*.008)  # 8 ms lookahead
    # RMS-tabanlı ek kazanç (yalnız sessiz yayınlar), yavaş yükselir / hızlı düşer
    lift=np.ones_like(x)
    if rms_lift and frac>0:
        ms=0;l=1;rc=1-np.exp(-1/(SR*.25));up=1-np.exp(-1/(SR*.8));dn=1-np.exp(-1/(SR*.003))
        tr=.10+(.20-.10)*frac;mx=1+(lift_cap-1)*frac
        for n,s in enumerate(x):
            ms+=(s*s-ms)*rc
            w=l if ms<.01**2 else min(max(tr/(np.sqrt(ms)*boost),1),mx)
            l+=(w-l)*(dn if w<l else up)
            lift[n]=l
    tot=boost*lift
    need=np.minimum(1.0,0.98/np.maximum(np.abs(x)*tot,1e-9))
    from numpy.lib.stride_tricks import sliding_window_view as swv
    m=swv(np.concatenate([np.ones(L-1),need]),L).min(axis=1)   # m[n]=min(need[n-L+1..n])
    mp=np.concatenate([np.ones(L-1),m]);c=np.cumsum(np.insert(mp,0,0));ma=(c[L:]-c[:-L])/L
    # yavaş bırakma (aşırı sönümlenme yok: r<=g)
    r=np.empty_like(ma);rc2=1-np.exp(-1/(SR*.18));cur=1.0
    for n,g in enumerate(ma):
        cur=g if g<cur else cur+(g-cur)*rc2
        r[n]=cur
    d=L-1
    xd=np.concatenate([np.zeros(d),x[:-d]])
    td=np.concatenate([np.ones(d),tot[:-d]])
    return xd*td*r
def thd(y,f0,sr=SR):
    n=len(y);w=np.hanning(n);S=np.abs(np.fft.rfft(y*w))
    k0=int(round(f0*n/sr));fund=S[k0-3:k0+4].max()
    tot=np.sqrt((S**2).sum());f2=np.sqrt(max(tot**2-(S[k0-3:k0+4]**2).sum(),0))
    return 20*np.log10(f2/fund+1e-12)
if __name__=='__main__':
    t=np.arange(SR*2)/SR
    # 1) %200'de 0.9 tepe, 100 Hz + 3 kHz karışımı (yüksek tepeli -> sınırlayıcı çalışmak zorunda)
    x=.55*np.sin(2*np.pi*100*t)+.35*np.sin(2*np.pi*3000*t)
    for nm,f in(('eski',old_chain),('yeni',new_chain)):
        y=f(x,200)
        seg=slice(SR//2,None)
        print(nm,'tepe %.3f'%np.abs(y).max(),'harmonik(düşük=iyi): %.1f dB'%thd(y[SR//2:],100))
    # tek ton THD
    x=.9*np.sin(2*np.pi*440*t)
    for nm,f in(('eski',old_chain),('yeni',new_chain)):
        y=f(x,200)[SR//2:]; print(nm,'440Hz 0.9 -> pct200  THD(düşük=iyi): %.1f dB, tepe %.3f'%(thd(y,440),np.abs(y).max()))
    # sessiz konuşma benzeri: AM gürültü, tepe 0.08
    rng=np.random.default_rng(1);env=(np.sin(2*np.pi*3*t)**2)*.8+.05
    x=.12*env*rng.standard_normal(len(t));x=np.clip(x,-1,1)
    x=x*(0.08/np.abs(x).max())
    for nm,f in(('eski',old_chain),('yeni',new_chain)):
        y=f(x,200);rms=lambda a:20*np.log10(np.sqrt((a**2).mean())+1e-12)
        print(nm,'sessiz yayın: giriş RMS %.1f dBFS -> çıkış RMS %.1f dBFS, tepe %.3f'%(rms(x),rms(y),np.abs(y).max()))
