"""
Synthesizes the UI sounds for the Stardew Valley and Star Wars themes (original sounds, made
from plain waveforms; nothing is sampled from the games or films). Writes 16-bit mono WAVs to
app/src/main/res/raw/. Run once:  python scripts/make_theme_sounds.py
"""
import math
import random
import struct
import wave
from pathlib import Path

RATE = 44100
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"
random.seed(7)


def note(freq_hz):
    return freq_hz


def osc(kind, phase):
    """One sample of a waveform at phase (cycles)."""
    p = phase % 1.0
    if kind == "sine":
        return math.sin(2 * math.pi * p)
    if kind == "square":
        return 1.0 if p < 0.5 else -1.0
    if kind == "pulse":  # 25% duty: thinner, softer than a square
        return 1.0 if p < 0.25 else -0.6
    if kind == "triangle":
        return 4 * abs(p - 0.5) - 1
    if kind == "saw":
        return 2 * p - 1
    raise ValueError(kind)


def tone(dur, freq, kind="sine", attack=0.004, decay=None, vol=0.5, vibrato=0.0, vib_rate=0.0, sweep_to=None):
    """A note with a quick attack and an exponential decay; optional pitch sweep and vibrato."""
    n = int(dur * RATE)
    out = []
    phase = 0.0
    decay = decay or dur / 4
    for i in range(n):
        t = i / RATE
        f = freq if sweep_to is None else freq * (sweep_to / freq) ** (t / dur)
        if vibrato:
            f *= 1 + vibrato * math.sin(2 * math.pi * vib_rate * t)
        phase += f / RATE
        env = min(1.0, t / attack) * math.exp(-t / decay)
        # Fade the last 3 ms so there's no click at the end.
        env *= min(1.0, (dur - t) / 0.003)
        out.append(vol * env * osc(kind, phase))
    return out


def noise(dur, vol=0.2, decay=None, lowpass=0.2):
    n = int(dur * RATE)
    decay = decay or dur / 3
    out, prev = [], 0.0
    for i in range(n):
        t = i / RATE
        prev += lowpass * (random.uniform(-1, 1) - prev)  # simple one-pole low-pass
        out.append(vol * prev * math.exp(-t / decay) * min(1.0, (dur - t) / 0.003))
    return out


def mix(*tracks):
    n = max(len(t) for t in tracks)
    return [sum(t[i] for t in tracks if i < len(t)) for i in range(n)]


def seq(*parts, gap=0.0):
    out = []
    for p in parts:
        out += p + [0.0] * int(gap * RATE)
    return out


def save(name, samples, peak=0.45):
    m = max(1e-9, max(abs(s) for s in samples))
    scale = peak / m
    path = OUT / f"{name}.wav"
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s * scale)) * 32767)) for s in samples))
    print(f"{path.name}: {len(samples) / RATE * 1000:.0f} ms")


# ---- Stardew Valley theme: cozy chiptune (soft pulse waves and a little bell) ----
C6, E5, G5, A5, C5, E6, B5 = 1046.5, 659.3, 784.0, 880.0, 523.3, 1318.5, 987.8
save("sfx_stardew_move", mix(tone(0.05, C6, "pulse", decay=0.018, vol=0.4), tone(0.05, C6 * 2, "sine", decay=0.012, vol=0.08)), peak=0.30)
save("sfx_stardew_select", seq(
    mix(tone(0.07, E5, "pulse", decay=0.05, vol=0.4), tone(0.07, E5 * 2, "sine", decay=0.04, vol=0.12)),
    mix(tone(0.16, A5, "pulse", decay=0.09, vol=0.4), tone(0.16, A5 * 2, "sine", decay=0.07, vol=0.14), tone(0.16, E6, "sine", decay=0.05, vol=0.05)),
), peak=0.40)
save("sfx_stardew_back", seq(
    tone(0.06, A5, "pulse", decay=0.04, vol=0.4),
    tone(0.12, E5, "pulse", decay=0.07, vol=0.4),
), peak=0.36)
# A wooden "tok".
save("sfx_stardew_tick", mix(tone(0.035, 1700, "sine", decay=0.008, vol=0.5), noise(0.02, vol=0.15, decay=0.004, lowpass=0.5)), peak=0.28)

# ---- Star Wars theme: sci-fi synth (chirps, a power-up hum, a down-sweep) ----
save("sfx_starwars_move", mix(tone(0.06, 1500, "sine", decay=0.03, vol=0.45, sweep_to=950), noise(0.03, vol=0.05, decay=0.01, lowpass=0.6)), peak=0.30)
# A short "ignition" hum: low saw + octave with a fast swell, slight wobble, rising tail.
save("sfx_starwars_select", mix(
    tone(0.26, 92, "saw", attack=0.03, decay=0.14, vol=0.35, vibrato=0.012, vib_rate=11),
    tone(0.26, 184, "saw", attack=0.03, decay=0.12, vol=0.22, vibrato=0.012, vib_rate=11),
    tone(0.20, 600, "sine", attack=0.01, decay=0.06, vol=0.18, sweep_to=1400),
    noise(0.12, vol=0.10, decay=0.04, lowpass=0.15),
), peak=0.42)
save("sfx_starwars_back", mix(tone(0.16, 900, "triangle", decay=0.07, vol=0.45, sweep_to=260), noise(0.10, vol=0.06, decay=0.04, lowpass=0.2)), peak=0.36)
# A droid-like double blip.
save("sfx_starwars_tick", seq(tone(0.018, 2100, "square", decay=0.008, vol=0.3), tone(0.018, 2600, "square", decay=0.008, vol=0.3), gap=0.012), peak=0.24)
