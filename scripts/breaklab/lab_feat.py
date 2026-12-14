"""Audio features for break detection, computed the way the app will (mono, decimated to ~16 kHz,
512-sample frames, then 1-second blocks). Saves C:\\Dev\\breaklab\\feat\\<sid>.npz with
block features (one row per second) and names.

usage: python lab_feat.py s00 [s01 ...]"""
import subprocess, sys
from pathlib import Path
import numpy as np

FFMPEG = r"C:\ffmpeg\ffmpeg-9.0.1-essentials_build\bin\ffmpeg.exe"
LAB = Path(r"C:\Dev\breaklab")
SR = 16000
N = 512
FPB = SR // N  # frames per 1-s block: 31 (0.992 s)


def pcm(sid):
    segs = sorted((LAB / "rec" / sid).glob("seg_*.ts"))
    lst = LAB / "rec" / sid / "concat.txt"
    lst.write_text("".join(f"file '{s.as_posix()}'\n" for s in segs))
    raw = subprocess.run([FFMPEG, "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", str(lst),
                          "-vn", "-af", "aresample=async=1:min_hard_comp=0.01:first_pts=0", "-ac", "1", "-ar", "48000", "-f", "s16le", "-"], capture_output=True).stdout
    # aresample=async fills the small timestamp gaps between recorded segments with silence, like
    # the picture side's fps filter fills them with repeated frames (2026-12-07: without it the
    # sound of the NFL recordings ran up to 2 min ahead of the pictures and the labels).
    x = np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0
    # decimate by 3 with a box filter (what the app does: average 3 samples)
    n = len(x) // 3 * 3
    return x[:n].reshape(-1, 3).mean(axis=1)


def frame_features(x):
    nf = len(x) // N
    fr = x[: nf * N].reshape(nf, N)
    win = np.hanning(N).astype(np.float32)
    spec = np.abs(np.fft.rfft(fr * win, axis=1)) ** 2 + 1e-12  # 257 bins, 31.25 Hz each
    f = np.arange(spec.shape[1]) * SR / N
    rms_db = 10 * np.log10(np.mean(fr ** 2, axis=1) + 1e-10)

    def band(lo, hi):
        m = (f >= lo) & (f < hi)
        return 10 * np.log10(spec[:, m].sum(axis=1) + 1e-12)

    m = (f >= 250) & (f < 6000)
    sp = spec[:, m]
    flat = np.exp(np.mean(np.log(sp), axis=1)) / np.mean(sp, axis=1)
    mc = (f >= 60) & (f < 7000)
    cent = (spec[:, mc] * f[mc]).sum(axis=1) / spec[:, mc].sum(axis=1)
    logs = np.log(sp)
    flux = np.r_[0, np.mean(np.maximum(np.diff(logs, axis=0), 0), axis=1)]
    # tonal persistence: fine structure (log spectrum minus its smoothed envelope), correlated frame to frame
    k = 9
    ker = np.ones(k) / k
    env = np.apply_along_axis(lambda r: np.convolve(r, ker, mode="same"), 1, logs)
    fine = logs - env
    fine = fine - fine.mean(axis=1, keepdims=True)
    nrm = np.linalg.norm(fine, axis=1) + 1e-9
    tonal = np.r_[0, np.sum(fine[1:] * fine[:-1], axis=1) / (nrm[1:] * nrm[:-1])]
    return dict(rms=rms_db, low=band(60, 250), mid=band(250, 1000), hmid=band(1000, 3000), high=band(3000, 7000),
                flat=flat, cent=cent, flux=flux, tonal=tonal)


def block_features(ff):
    nb = len(ff["rms"]) // FPB
    names, cols = [], []

    def add(name, v):
        names.append(name); cols.append(v)

    def blocks(v):
        return v[: nb * FPB].reshape(nb, FPB)

    r = blocks(ff["rms"])
    add("rms_mean", r.mean(1)); add("rms_p10", np.percentile(r, 10, axis=1)); add("rms_p90", np.percentile(r, 90, axis=1))
    add("rms_range", np.percentile(r, 90, axis=1) - np.percentile(r, 10, axis=1))
    add("silent_frac", (r < -50).mean(1))
    fl = blocks(ff["flat"])
    add("flat_med", np.median(fl, 1))
    # flatness in the quietest third of frames (the "floor": crowd noise in a game, silence or music in ads)
    idx = np.argsort(r, axis=1)[:, : FPB // 3]
    add("flat_floor", np.take_along_axis(fl, idx, 1).mean(1))
    for b in ("low", "mid", "hmid", "high"):
        add(f"{b}_rel", (blocks(ff[b]) - blocks(ff["rms"])).mean(1))
    add("cent_mean", blocks(ff["cent"]).mean(1) / 1000); add("cent_std", blocks(ff["cent"]).std(1) / 1000)
    add("flux_mean", blocks(ff["flux"]).mean(1)); add("flux_std", blocks(ff["flux"]).std(1))
    add("tonal_mean", blocks(ff["tonal"]).mean(1)); add("tonal_p90", np.percentile(blocks(ff["tonal"]), 90, axis=1))
    return names, np.stack(cols, 1).astype(np.float32)


def main():
    out = LAB / "feat"; out.mkdir(exist_ok=True)
    for sid in sys.argv[1:]:
        x = pcm(sid)
        names, X = block_features(frame_features(x))
        np.savez(out / f"{sid}.npz", X=X, names=np.array(names))
        print(sid, f"{len(x) / SR / 60:.1f} min audio,", X.shape[0], "blocks")


if __name__ == "__main__":
    main()
