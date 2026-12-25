"""Makes Keyora's own key sounds in app/src/main/assets/sounds.

Usage: python -I tools/build_sounds.py <assets dir>
One short WAV per sound; the app plays it lower for space, return and delete.
"""
import math
import random
import struct
import sys
import wave
from pathlib import Path

RATE = 44100
# name: (length ms, noise level, noise decay ms, noise smoothing 0..1, [(start Hz, end Hz, level, decay ms)])
SOUNDS = {
    "soft": (60, 0.5, 5, 0.85, [(240, 190, 0.8, 14)]),
    "mechanical": (70, 0.9, 2.5, 0.1, [(1900, 1850, 0.45, 6), (3300, 3250, 0.25, 4), (190, 160, 0.8, 16)]),
    "typewriter": (110, 1.0, 4, 0.25, [(2450, 2450, 0.35, 16), (3730, 3730, 0.22, 22), (5280, 5280, 0.12, 14), (140, 110, 0.9, 14)]),
    "drop": (100, 0.0, 1, 0.0, [(480, 1350, 1.0, 22)]),
}


def render(ms, noise, noise_decay, smooth, tones):
    rng = random.Random(7)
    count = int(RATE * ms / 1000)
    out, low, phases = [], 0.0, [0.0] * len(tones)
    for i in range(count):
        t = i * 1000 / RATE
        low = smooth * low + (1 - smooth) * rng.uniform(-1, 1)
        v = low * noise * math.exp(-t / noise_decay)
        for k, (start, end, level, decay) in enumerate(tones):
            phases[k] += 2 * math.pi * (start + (end - start) * i / count) / RATE
            v += math.sin(phases[k]) * level * math.exp(-t / decay)
        # A 0.5 ms fade in and an 8 ms fade out, so no sound starts or ends with a stray click
        out.append(v * min(1, t / 0.5) * min(1, (ms - t) / 8))
    peak = max(map(abs, out))
    return [int(v / peak * 0.8 * 32767) for v in out]


def main(assets):
    folder = Path(assets) / "sounds"
    folder.mkdir(exist_ok=True)
    for name, recipe in SOUNDS.items():
        samples = render(*recipe)
        with wave.open(str(folder / f"{name}.wav"), "wb") as f:
            f.setnchannels(1)
            f.setsampwidth(2)
            f.setframerate(RATE)
            f.writeframes(struct.pack(f"<{len(samples)}h", *samples))


main(sys.argv[1])
