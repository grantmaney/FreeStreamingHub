"""
Synthesizes the UI sounds for the themes. Every sound is original, made here from waveforms and
noise; nothing is sampled from any game, film or broadcast. Writes 16-bit mono WAVs to
app/src/main/res/raw/. Run once:  python scripts/make_theme_sounds.py

Each set has four sounds: move (focus moves), select (OK), back, tick (small confirmations).
  stardew     soft organic pops and a coin "ching" (the game's menus sound wooden and bubbly)
  starwars    droid chirp, lightsaber-style ignition, blaster "pew", console beep
  football    helmet tap, short referee whistle, turf thud, clipboard click
  basketball  sneaker squeak, ball bounce, net swish, shot-clock beep
  hockey      stick tap, short goal horn, skate stop, puck clack
  baseball    glove pop, bat crack, two organ notes, wood tick
  soccer      ball tap, short whistle, soft thud, net swish
The Default set (sfx_move/select/back/tick) is older and not made here.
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


def pop(f0, f1, seconds=0.06, decay=0.025, vol=0.6):
    """A bubbly pop: a sine sliding in pitch with a tiny click on the front."""
    return mix(tone(seconds, f0, f1, attack=0.0015, decay=decay, vol=vol, partials=[(2, 0.12)]),
               bandpass(noise(0.006, decay=0.002, vol=0.25), 1500, 6000))


# ---------------------------------------------------------------- Stardew Valley: soft, organic
save("sfx_stardew_move", room(mix(tone(0.03, 1500, 1050, decay=0.009, vol=0.5), bandpass(noise(0.01, decay=0.003, vol=0.3), 1800, 5000)), 0.12), peak=0.26)
save("sfx_stardew_select", room(seq(pop(320, 980, 0.05, 0.022), silence(0.012), pop(620, 1500, 0.06, 0.026, 0.45)), 0.18), peak=0.40)
save("sfx_stardew_back", room(pop(950, 300, 0.08, 0.03), 0.15), peak=0.34)
coin = mix(
    tone(0.05, 1975.5, decay=0.03, vol=0.35, partials=[(2.76, 0.25)]),
    delay(tone(0.32, 2637.0, decay=0.11, vol=0.5, partials=[(2.76, 0.22), (5.4, 0.08)]), 0.045),
)
save("sfx_stardew_tick", room(coin, 0.2), peak=0.30)

# ---------------------------------------------------------------- Star Wars
chirp = seq(tone(0.05, 1900, 3100, decay=0.04, vol=0.5, vib=0.12, vib_rate=55), tone(0.04, 2600, 2100, decay=0.03, vol=0.4, vib=0.1, vib_rate=70))
save("sfx_starwars_move", chirp, peak=0.24)
hum_len = 0.42
ignite = mix(
    bandpass(noise(0.08, attack=0.002, decay=0.035, vol=0.6), 600, 5000),                       # snap-hiss
    lowpass(mix(tone(hum_len, 70, 98, kind="saw", attack=0.03, decay=0.22, vol=0.4, vib=0.015, vib_rate=7),
                tone(hum_len, 71.5, 99.5, kind="saw", attack=0.03, decay=0.22, vol=0.35),
                tone(hum_len, 140, 196, kind="sine", attack=0.03, decay=0.18, vol=0.25)), 1400),
)
save("sfx_starwars_select", room(ignite, 0.15), peak=0.42)
pew = mix(tone(0.17, 1800, 170, attack=0.001, decay=0.07, vol=0.55, partials=[(1.5, 0.2)]), bandpass(noise(0.05, decay=0.015, vol=0.15), 1500, 6000))
save("sfx_starwars_back", room(pew, 0.3, (11, 17, 29)), peak=0.36)
save("sfx_starwars_tick", seq(lowpass(tone(0.035, 1320, kind="square", decay=0.03, vol=0.3), 4000), silence(0.025), lowpass(tone(0.035, 1760, kind="square", decay=0.03, vol=0.3), 4000)), peak=0.20)


# ---------------------------------------------------------------- league sets
def thump(f0, f1, seconds=0.09, decay=0.035, vol=0.7):
    return mix(tone(seconds, f0, f1, attack=0.001, decay=decay, vol=vol), lowpass(noise(0.02, decay=0.006, vol=0.3), 900))


def whistle(seconds=0.16, f=2900, trill=28, vol=0.4):
    return lowpass(mix(tone(seconds, f, attack=0.008, decay=0.12, vol=vol, vib=0.025, vib_rate=trill),
                       tone(seconds, f * 1.05, attack=0.008, decay=0.12, vol=vol * 0.5, vib=0.025, vib_rate=trill),
                       highpass(noise(seconds, attack=0.008, decay=0.1, vol=0.05), 2000)), 6500)


def click(f=2500, vol=0.5):
    return mix(bandpass(noise(0.012, decay=0.003, vol=vol), f * 0.6, f * 1.6), tone(0.02, f * 0.5, decay=0.005, vol=vol * 0.4))


def swish(seconds=0.16, vol=0.3):
    total = n(seconds)
    raw = [vol * rnd.uniform(-1, 1) * math.sin(math.pi * i / total) for i in range(total)]
    return bandpass(raw, 2500, 9000)


# Football
save("sfx_football_move", thump(260, 160, 0.05, 0.015, 0.6), peak=0.24)
save("sfx_football_select", room(whistle(0.15), 0.12), peak=0.24)
save("sfx_football_back", thump(140, 70, 0.12, 0.045), peak=0.38)
save("sfx_football_tick", click(2200), peak=0.22)
# Basketball
squeak = lowpass(tone(0.07, 2300, 2900, attack=0.004, decay=0.05, vol=0.45, vib=0.12, vib_rate=48), 7000)
save("sfx_basketball_move", squeak, peak=0.18)
bounce = room(mix(thump(110, 62, 0.13, 0.05), tone(0.1, 190, 150, decay=0.03, vol=0.25), bandpass(noise(0.015, decay=0.004, vol=0.35), 800, 3500)), 0.3, (17, 29, 43))
save("sfx_basketball_select", bounce, peak=0.42)
save("sfx_basketball_back", swish(0.18), peak=0.26)
save("sfx_basketball_tick", lowpass(tone(0.07, 880, kind="square", decay=0.06, vol=0.3), 3000), peak=0.18)
# Hockey
stick = mix(bandpass(noise(0.02, decay=0.005, vol=0.6), 1200, 4500), tone(0.03, 720, 560, decay=0.01, vol=0.35))
save("sfx_hockey_move", room(stick, 0.25, (9, 15, 23)), peak=0.24)
horn = lowpass(mix(tone(0.36, 155, kind="saw", attack=0.04, decay=0.28, vol=0.45, vib=0.006, vib_rate=5),
                   tone(0.36, 232.5, kind="saw", attack=0.04, decay=0.28, vol=0.35, vib=0.006, vib_rate=5.5),
                   tone(0.36, 310, kind="saw", attack=0.04, decay=0.28, vol=0.18)), 1600)
save("sfx_hockey_select", room(horn, 0.35, (37, 53, 71)), peak=0.30)
total = n(0.18)
skate = highpass([0.35 * rnd.uniform(-1, 1) * (1 - i / total) ** 1.5 for i in range(total)], 3000)
save("sfx_hockey_back", skate, peak=0.22)
save("sfx_hockey_tick", click(3200, 0.6), peak=0.22)
# Baseball
save("sfx_baseball_move", room(thump(320, 200, 0.05, 0.012, 0.6), 0.1), peak=0.22)
crack = room(mix(highpass(noise(0.012, decay=0.003, vol=0.9), 1500), tone(0.09, 1150, 1050, decay=0.03, vol=0.35), tone(0.09, 1620, decay=0.025, vol=0.25)), 0.35, (31, 47, 67))
save("sfx_baseball_select", crack, peak=0.36)
organ = lambda f, s: tone(s, f, attack=0.006, decay=0.2, vol=0.35, partials=[(2, 0.5), (3, 0.25), (4, 0.15)])
save("sfx_baseball_back", room(seq(organ(784, 0.11), organ(659.3, 0.16)), 0.25), peak=0.26)
save("sfx_baseball_tick", click(1800, 0.5), peak=0.2)
# Soccer
save("sfx_soccer_move", thump(210, 150, 0.05, 0.014, 0.6), peak=0.22)
save("sfx_soccer_select", room(whistle(0.12, f=3100, trill=32), 0.12), peak=0.22)
save("sfx_soccer_back", thump(120, 80, 0.1, 0.04), peak=0.34)
save("sfx_soccer_tick", swish(0.1, 0.25), peak=0.18)
