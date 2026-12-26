"""Makes the 8-bit sounds of Snowy Village the way an old sound chip did: pulse waves, a stepped triangle, shift-register noise, 16 volume steps.
uv run --no-project --with numpy python tools/village-sounds.py A <folder>     (A, B or C)"""
import sys, wave, os, numpy as np
R, OVER = 44100, 8   # drawn 8 times finer and averaged, or the edges would hiss

def time(ms): return np.arange(int(R * OVER * ms / 1000)) / (R * OVER)
def fade(t, ms, low=0.): return np.round(15 * np.maximum(1 - t * 1000 / ms * (1 - low), 0)) / 15
def pulse(notes, ms, duty=.25, low=.35):
    """One note after the other, each `ms` long. The phase runs on, so nothing clicks in between."""
    each = ms if isinstance(ms, (list, tuple)) else [ms] * len(notes); f = np.concatenate([np.full(len(time(m)), float(n)) for n, m in zip(notes, each)]); v = np.concatenate([fade(time(m), m, low) for m in each])
    return np.where(np.cumsum(f) / (R * OVER) % 1 < duty, 1., -1.) * v
def triangle(f, ms): t = time(ms); return np.round(7.5 * (4 * np.abs(f * t % 1 - .5) - 1)) / 7.5 * fade(t, ms)
def noise(rate, ms):
    t = time(ms); bits, s = [], 1
    for _ in range(int(rate * ms / 1000) + 2): s = s >> 1 | ((s ^ s >> 1) & 1) << 14; bits.append(s & 1)
    return np.where(np.array(bits)[(t * rate).astype(int)], 1., -1.) * fade(t, ms)
def mix(*parts): out = np.zeros(max(map(len, parts))); [out.__setitem__(slice(len(p)), out[:len(p)] + p) for p in parts]; return out

C5, E5, G5, C6, D6, E6, G6 = 523.25, 659.26, 783.99, 1046.5, 1174.66, 1318.51, 1567.98
SETS = {
    'A': {'forward': lambda: pulse([C6, E6], 28), 'back': lambda: pulse([E6, C6], 28), 'open': lambda: pulse([C5, E5, G5, C6, E6, G6, C6 * 2], [55] * 6 + [260], low=.2)},                  # menu blips
    'B': {'forward': lambda: pulse([G6], 70, .125, 0), 'back': lambda: pulse([E6], 70, .125, 0), 'open': lambda: pulse([E6, E6, E6], [120, 120, 320], .125, 0)},                             # sleigh bells: the first notes of Jingle Bells (1857)
    'C': {'forward': lambda: mix(.7 * noise(9000, 45), triangle(220, 45)), 'back': lambda: mix(.7 * noise(6500, 45), triangle(165, 45)), 'open': lambda: np.concatenate([mix(.7 * noise(9000, 70), triangle(220, 70)), mix(.7 * noise(11000, 70), triangle(277, 70)), pulse([G5, C6], [70, 260], .5, .1)])},   # steps in the snow
}
def sound(s, peak=.5):
    s = s[:len(s) // OVER * OVER].reshape(-1, OVER).mean(1); s = s - s.mean(); s = s / np.abs(s).max() * peak; s[-90:] *= np.linspace(1, 0, 90); return s
def save(f, s):
    with wave.open(f, 'wb') as w: w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes((s * 32767).astype('<i2').tobytes())

if __name__ == '__main__':
    name, to = sys.argv[1:3]
    if name == 'demo':   # each set in one file: five apps on, two back, open
        for k, v in SETS.items():
            a = {n: sound(f()) for n, f in v.items()}; gap = np.zeros(int(R * .2)); save(os.path.join(to, k + '.wav'), np.concatenate([gap] + [x for n in ['forward'] * 5 + ['back'] * 2 for x in (a[n], gap)] + [gap, a['open'], gap]))
    else:
        for n, f in SETS[name].items(): save(os.path.join(to, n + '.wav'), sound(f()))
