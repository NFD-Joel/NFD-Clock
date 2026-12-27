# Eigene Klänge, selbst gerechnet: keine fremden Rechte, klein, laufen in Schleife.
# Aufruf im Hauptordner: python3 scripts/tones.py
import os, subprocess
import numpy as np
R=44100
def note(f,d,decay,harm):
    t=np.arange(int(R*d))/R
    s=sum(a*np.sin(2*np.pi*f*h*t)*np.exp(-t*decay*(1+0.5*(h-1))) for h,a in harm)
    s[:int(R*.004)]*=np.linspace(0,1,int(R*.004)); s[-int(R*.03):]*=np.linspace(1,0,int(R*.03)); return s
def mix(length,notes):
    o=np.zeros(int(R*length)+R*6)
    for at,s in notes: i=int(R*at); o[i:i+len(s)]+=s
    n=int(R*length)
    tail=o[n:].copy(); o=o[:n]; k=min(len(tail),n); o[:k]+=tail[:k]   # Ausklang in den Anfang, damit die Schleife nahtlos ist
    return o/np.max(np.abs(o))*0.89
bell=[(1,1),(2,.45),(3,.18),(4.2,.1)]; soft=[(1,1),(2,.25),(3,.08)]; wood=[(1,1),(4,.35),(9.2,.08)]
C=lambda n:261.63*2**(n/12)
songs={
 'morning':mix(8,[(i*.5,note(C(n),2.2,2.2,soft)) for i,n in enumerate([12,16,19,24,19,16,14,17,21,26,21,17,12,16,19,12])]),
 'bell':mix(3,[(0,note(C(24),2.5,2.4,bell)),(.35,note(C(28),2.4,2.4,bell)),(.7,note(C(31),2.3,2.2,bell))]),
 'marimba':mix(4,[(t,note(C(n),.9,6,wood)) for t,n in [(0,12),(.25,16),(.5,19),(1,24),(1.25,19),(2,14),(2.25,17),(2.5,21),(3,26),(3.25,21)]]),
 'classic':mix(1.2,[(i*.15,note(1960,.09,3,[(1,1),(3,.3)])) for i in range(4)]),
}
os.makedirs('app/src/main/res/raw',exist_ok=True)
for k,v in songs.items():
    subprocess.run(['ffmpeg','-v','error','-y','-f','s16le','-ar',str(R),'-ac','1','-i','-','-c:a','libvorbis','-q:a','3',f'app/src/main/res/raw/{k}.ogg'],input=(v*32767).astype('<i2').tobytes(),check=True)
    r=np.sqrt(np.mean(v**2)); print(k,len(v)/R,'s rms',round(float(r),3),os.path.getsize(f'app/src/main/res/raw/{k}.ogg'))
