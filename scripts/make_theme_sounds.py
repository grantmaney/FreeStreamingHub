"""
Synthesizes the app's UI sounds. Every sound is original, made here from waveforms and noise.
Writes 16-bit mono WAVs to app/src/main/res/raw/. Run once:  python scripts/make_theme_sounds.py

One quiet set for every theme (2026-12-03: the old sets were loud and busy; Grant had turned
sounds off). Four sounds, all short and soft, with no sharp attack:
  sfx_move    focus moves: a tiny, muted tick
  sfx_select  OK: a soft rounded "tock" with a fifth above it
  sfx_back    back: the same tock, gently falling
  sfx_tick    small confirmations: a faint glassy glint
Levels are low on purpose (peaks -19 to -29 dBFS, 5-10 dB under the old set) so they sit well under a game's sound.
"""
import math
import random
import struct
import wave
from pathlib import Path

RATE = 44100
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"
rnd = random.Random(7)


# ---------------------------------------------------------------- building blocks
def n(seconds):
    return int(seconds * RATE)


def silence(seconds):
    return [0.0] * n(seconds)


def env(i, total, attack, decay):
    """Quick attack, exponential decay, and a 3 ms fade at the end (no clicks)."""
    t = i / RATE
    a = min(1.0, t / attack) if attack > 0 else 1.0
    tail = min(1.0, (total - i) / (0.003 * RATE))
    return a * math.exp(-t / decay) * tail


def sweep(f0, f1, i, total, curve="exp"):
    x = i / max(1, total)
    return f0 * (f1 / f0) ** x if curve == "exp" else f0 + (f1 - f0) * x


def tone(seconds, f0, f1=None, kind="sine", attack=0.002, decay=0.05, vol=0.5, vib=0.0, vib_rate=0.0, partials=None):
    total = n(seconds)
    out, phase = [], 0.0
    f1 = f1 or f0
    for i in range(total):
        f = sweep(f0, f1, i, total)
        if vib:
            f *= 1 + vib * math.sin(math.tau * vib_rate * i / RATE)
        phase += f / RATE
        p = phase % 1.0
        if kind == "sine":
            v = math.sin(math.tau * p)
            if partials:
                v += sum(a * math.sin(math.tau * p * m) for m, a in partials)
        elif kind == "square":
            v = 1.0 if p < 0.5 else -1.0
        elif kind == "saw":
            v = 2 * p - 1
        elif kind == "tri":
            v = 4 * abs(p - 0.5) - 1
        else:
            raise ValueError(kind)
        out.append(vol * v * env(i, total, attack, decay))
    return out


def noise(seconds, attack=0.001, decay=0.03, vol=0.3):
    total = n(seconds)
    return [vol * rnd.uniform(-1, 1) * env(i, total, attack, decay) for i in range(total)]


def lowpass(x, cutoff):
    a = 1 - math.exp(-math.tau * cutoff / RATE)
    y, out = 0.0, []
    for v in x:
        y += a * (v - y)
        out.append(y)
    return out


def highpass(x, cutoff):
    lp = lowpass(x, cutoff)
    return [v - l for v, l in zip(x, lp)]


def bandpass(x, lo, hi):
    return lowpass(highpass(x, lo), hi)


def mix(*tracks):
    total = max(len(t) for t in tracks)
    return [sum(t[i] for t in tracks if i < len(t)) for i in range(total)]


def seq(*parts):
    out = []
    for p in parts:
        out += p
    return out


def delay(x, seconds):
    return silence(seconds) + x


def room(x, amount=0.25, ms=(23, 31, 41)):
    """A small room: a few decaying echoes, so sounds feel placed rather than dry."""
    out = x + silence(0.12)
    for k, d in enumerate(ms):
        lag = n(d / 1000)
        g = amount * (0.7 ** k)
        for i in range(len(x)):
            out[i + lag] += x[i] * g
    return out


def save(name, samples, peak=0.42):
    m = max(1e-9, max(abs(s) for s in samples))
    scale = peak / m
    path = OUT / f"{name}.wav"
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s * scale)) * 32767)) for s in samples))
    print(f"{path.name:32s} {len(samples) / RATE * 1000:5.0f} ms")



def soft(seconds, f0, f1=None, decay=0.03, vol=0.5, partials=None, attack=0.0025):
    return tone(seconds, f0, f1, attack=attack, decay=decay, vol=vol, partials=partials)


# move: a muted tick, mostly a soft sine with a whisper of filtered air on the front.
move = mix(soft(0.035, 2200, 1900, decay=0.006, vol=0.5, attack=0.0015),
           bandpass(noise(0.008, decay=0.002, vol=0.12), 2500, 7000))
save("sfx_move", lowpass(move, 6000), peak=0.035)

# select: a rounded tock (low body plus a fifth), slightly falling, with a short, small room.
tock = mix(soft(0.11, 660, 620, decay=0.03, vol=0.6, partials=[(2, 0.10)]),
           soft(0.09, 990, 940, decay=0.022, vol=0.28))
save("sfx_select", room(lowpass(tock, 5000), 0.10, (19, 29)), peak=0.11)

# back: the same voice, a fourth lower and falling a bit more.
back = mix(soft(0.11, 520, 430, decay=0.03, vol=0.6, partials=[(2, 0.08)]),
           soft(0.08, 780, 650, decay=0.02, vol=0.22))
save("sfx_back", room(lowpass(back, 4500), 0.10, (19, 29)), peak=0.09)

# tick: a faint glint (two high partials that ring briefly).
glint = mix(soft(0.12, 1568, decay=0.035, vol=0.4), soft(0.12, 2349, decay=0.025, vol=0.2))
save("sfx_tick", lowpass(glint, 7000), peak=0.06)
