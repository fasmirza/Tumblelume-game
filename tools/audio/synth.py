#!/usr/bin/env python3
"""Synthesises every sound in the game from sine waves and noise (no samples). Writes res/raw/*.ogg via ffmpeg."""
import math, random, struct, subprocess, sys, os
SR = 32000
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/res/raw')
os.makedirs(OUT, exist_ok=True)
random.seed(7)
def hz(m): return 440 * 2 ** ((m - 69) / 12)
BELL = [(1, 1, 5), (2.0, .35, 8), (3.0, .18, 12), (5.4, .08, 22)]
WOOD = [(1, 1, 9), (4.0, .28, 22), (9.2, .08, 40)]
PAD = [(1, 1, .6), (1.004, .7, .6), (2, .2, .9)]
def note(buf, t, m, vol=.3, dur=1.0, part=BELL, attack=.004, wrap=False, release=.05):
    n0 = int(t * SR); L = int(dur * SR); N = len(buf); f = hz(m)
    for mul, a, dec in part:
        w = 2 * math.pi * f * mul / SR
        if f * mul > SR * .45: continue
        for i in range(L):
            k = n0 + i
            if k >= N:
                if not wrap: break
                k %= N
            x = i / SR
            e = min(1, x / attack) * math.exp(-dec * x) * min(1, (dur - x) / release)
            buf[k] += vol * a * e * math.sin(w * i)
def sweep(buf, t, f0, f1, dur, vol=.3, dec=4):
    n0 = int(t * SR); ph = 0
    for i in range(int(dur * SR)):
        if n0 + i >= len(buf): break
        x = i / (dur * SR); ph += 2 * math.pi * (f0 * (f1 / f0) ** x) / SR
        buf[n0 + i] += vol * math.sin(ph) * min(1, x * 30) * math.exp(-dec * x) * min(1, (1 - x) * 12)
def noise(buf, t, dur, vol=.3, dec=6, lp0=.5, lp1=.05):
    n0 = int(t * SR); y = 0
    for i in range(int(dur * SR)):
        if n0 + i >= len(buf): break
        x = i / (dur * SR); a = lp0 + (lp1 - lp0) * x
        y += a * (random.uniform(-1, 1) - y)
        buf[n0 + i] += vol * y * min(1, x * 40) * math.exp(-dec * x) * min(1, (1 - x) * 10)
def write(name, buf, peak=.8, kbps=64):
    m = max(abs(v) for v in buf) or 1
    g = peak / m
    raw = b''.join(struct.pack('<h', int(max(-1, min(1, v * g)) * 32767)) for v in buf)
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-f', 's16le', '-ar', str(SR), '-ac', '1', '-i', '-', '-ar', '48000', '-c:a', 'libopus', '-b:a', f'{kbps}k', f'{OUT}/{name}.ogg'], input=raw, check=True)
def sfx(name, dur, f, peak=.8):
    b = [0.0] * int(dur * SR); f(b); write(name, b, peak)

sfx('tap', .12, lambda b: note(b, 0, 79, .4, .12, WOOD), .5)
sfx('swap', .18, lambda b: (sweep(b, 0, 420, 820, .12, .3, 2), noise(b, 0, .12, .12, 4)), .45)
sfx('bad', .28, lambda b: (note(b, 0, 55, .4, .14, WOOD), note(b, .1, 51, .4, .18, WOOD)), .5)
scale = [72, 74, 76, 79, 81, 84]
for i, m in enumerate(scale):
    sfx(f'match{i+1}', .55, lambda b, m=m: (note(b, 0, m, .4, .5), note(b, .035, m + 4 if m not in (74, 81) else m + 3, .3, .5), note(b, .07, m + 7, .3, .48), noise(b, 0, .08, .2, 5)), .6)
sfx('land', .1, lambda b: note(b, 0, 60, .4, .1, WOOD), .3)
sfx('make', .5, lambda b: [note(b, i * .05, m, .3, .4) for i, m in enumerate((76, 81, 85, 88))], .6)
sfx('line', .5, lambda b: (noise(b, 0, .45, .7, 3, .9, .1), sweep(b, 0, 300, 2200, .35, .25, 2)), .6)
sfx('burst', .6, lambda b: (sweep(b, 0, 170, 45, .45, .9, 4), noise(b, 0, .5, .8, 5, .5, .02)), .8)
sfx('prism', 1.0, lambda b: ([note(b, i * .055, m, .25, .6) for i, m in enumerate((72, 76, 79, 83, 86, 88, 91, 95))], noise(b, 0, .7, .12, 2, .9, .4)), .7)
sfx('fly', .5, lambda b: ([sweep(b, i * .06, 900 + 80 * i, 1300 + 120 * i, .06, .3, 1) for i in range(6)]), .4)
sfx('crate', .35, lambda b: (note(b, 0, 48, .6, .2, WOOD), note(b, .03, 53, .5, .2, WOOD), noise(b, 0, .25, .7, 6, .6, .1)), .6)
sfx('frost', .4, lambda b: ([note(b, i * .025, m, .25, .3) for i, m in enumerate((96, 91, 98, 94))], noise(b, 0, .15, .3, 5, .9, .7)), .45)
sfx('lantern', .9, lambda b: [note(b, i * .08, m, .3, .7) for i, m in enumerate((79, 84, 88, 91))], .6)
sfx('gloom', .5, lambda b: sweep(b, 0, 160, 90, .45, .5, 1.5), .5)
sfx('shuffle', .6, lambda b: [noise(b, i * .07, .1, .4, 4, .7, .3) or note(b, i * .07, 67 + i * 2, .12, .15, WOOD) for i in range(7)], .5)
sfx('coin', .5, lambda b: (note(b, 0, 88, .4, .12), note(b, .07, 93, .4, .4)), .5)
sfx('star', .8, lambda b: (note(b, 0, 84, .4, .7), note(b, .03, 88, .3, .7), note(b, .06, 91, .3, .7), noise(b, 0, .2, .15, 4, .9, .6)), .65)
sfx('win', 2.4, lambda b: ([note(b, t, m, .3, 1.2) for t, m in ((0, 72), (.13, 76), (.26, 79), (.39, 84), (.6, 81), (.75, 83), (.9, 84))], [note(b, .9, m, .25, 1.4) for m in (60, 67, 76, 79)]), .75)
sfx('lose', 1.4, lambda b: [note(b, t, m, .3, .8) for t, m in ((0, 76), (.2, 74), (.4, 72), (.65, 67))] + [note(b, .65, 60, .2, .7)], .5)
sfx('whoosh', .4, lambda b: noise(b, 0, .4, .6, 2, .2, .6), .3)

def music(name, bpm, chords, melody, seed, bars):
    rnd = random.Random(seed); beat = 60 / bpm; total = bars * 4 * beat
    b = [0.0] * int(total * SR)
    for bar in range(bars):
        root, kind = chords[bar % len(chords)]
        tri = [0, 4, 7, 11] if kind == 'M' else [0, 3, 7, 10]
        t0 = bar * 4 * beat
        for k in tri[:3]: note(b, t0, root + 12 + k, .05, 4 * beat + .6, PAD, .5, True, .8)
        note(b, t0, root - 12, .2, 1.6, [(1, 1, 2), (2, .3, 4)], .01, True)
        note(b, t0 + 2.5 * beat, root - 5, .12, 1.0, [(1, 1, 3)], .01, True)
        for e in range(8):
            k = tri[[0, 2, 1, 2, 3, 2, 1, 2][e]]
            note(b, t0 + e * beat / 2, root + 12 + k, .075, .6, WOOD, .003, True)
        for (pos, deg, ln) in melody[bar % len(melody)]:
            note(b, t0 + pos * beat, deg, .16, ln * beat + .7, BELL, .006, True)
        for e in (1, 3): # soft shaker
            n0 = int((t0 + e * beat) * SR)
            for i in range(int(.06 * SR)):
                b[(n0 + i) % len(b)] += .02 * rnd.uniform(-1, 1) * math.exp(-i / SR * 60)
    write(name, b, .6, 72)

C = [(48, 'M'), (57, 'm'), (53, 'M'), (55, 'M'), (48, 'M'), (52, 'm'), (53, 'M'), (55, 'M')]
mel = [[(0, 79, 1), (1.5, 76, .5), (2, 72, 1), (3, 74, 1)], [(0, 76, 2), (2.5, 74, .5), (3, 72, 1)], [(0, 69, 1), (1, 72, 1), (2, 77, 1), (3, 76, 1)], [(0, 74, 3)],
       [(0, 79, 1), (1.5, 81, .5), (2, 79, 1), (3, 76, 1)], [(0, 79, 2), (2, 83, 1), (3, 79, 1)], [(0, 81, 1), (1, 79, 1), (2, 77, 1), (3, 76, 1)], [(0, 74, 1), (1, 76, .5), (1.5, 74, .5), (2, 71, 2)]]
music('music_home', 92, C, mel, 1, 16)
G = [(53, 'M'), (50, 'm'), (55, 'm'), (48, 'M'), (53, 'M'), (57, 'm'), (58 - 12, 'M'), (48, 'M')]
mel2 = [[(0, 81, .5), (.5, 84, .5), (1.5, 81, .5), (2, 77, 1)], [(0, 79, .5), (1, 77, .5), (2, 74, 1.5)], [(0, 74, .5), (.5, 77, .5), (1.5, 79, .5), (2.5, 82, 1)], [(0, 81, .5), (.5, 79, .5), (1.5, 76, 1.5)],
        [(0, 84, .5), (1, 81, .5), (2, 84, .5), (3, 86, .5)], [(0, 84, 1.5), (2.5, 81, 1)], [(0, 82, .5), (.5, 81, .5), (1.5, 77, .5), (2.5, 74, 1)], [(0, 76, 1), (1.5, 79, .5), (2, 72, 1.5)]]
music('music_play', 106, G, mel2, 2, 16)
