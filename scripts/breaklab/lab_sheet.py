"""Contact sheets for labelling: one frame every STEP seconds from a recorded stream, tiled with
timestamps (seconds from the start of the recording).

usage: python lab_sheet.py s00 STEP [start_s] [end_s] [cols] [rows]
Writes C:\\Dev\\breaklab\\sheets\\s00_<start>.png (one per COLSxROWS frames)."""
import subprocess, sys
from pathlib import Path
from PIL import Image, ImageDraw

FFMPEG = r"C:\ffmpeg\ffmpeg-9.0.1-essentials_build\bin\ffmpeg.exe"
LAB = Path(r"C:\Dev\breaklab")
TW, TH = 160, 90


def concat_input(sid: str, upto: int | None = None) -> str:
    segs = sorted((LAB / "rec" / sid).glob("seg_*.ts"))
    if upto:
        segs = segs[:upto]
    lst = LAB / "rec" / sid / "concat.txt"
    lst.write_text("".join(f"file '{s.as_posix()}'\n" for s in segs))
    return str(lst)


def frames(sid, step, start, end):
    lst = concat_input(sid)
    cmd = [FFMPEG, "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", lst,
           "-ss", str(start)] + (["-to", str(end)] if end else []) + [
           "-vf", f"fps=1/{step},scale={TW}:{TH}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"]
    raw = subprocess.run(cmd, capture_output=True).stdout
    n = len(raw) // (TW * TH * 3)
    return [Image.frombytes("RGB", (TW, TH), raw[i * TW * TH * 3:(i + 1) * TW * TH * 3]) for i in range(n)]


def main():
    sid = sys.argv[1]; step = float(sys.argv[2])
    start = float(sys.argv[3]) if len(sys.argv) > 3 else 0
    end = float(sys.argv[4]) if len(sys.argv) > 4 and float(sys.argv[4]) > 0 else None
    cols = int(sys.argv[5]) if len(sys.argv) > 5 else 8
    rows = int(sys.argv[6]) if len(sys.argv) > 6 else 6
    imgs = frames(sid, step, start, end)
    out = LAB / "sheets"; out.mkdir(exist_ok=True)
    per = cols * rows
    for p in range(0, len(imgs), per):
        sheet = Image.new("RGB", (cols * TW, rows * (TH + 14)), "black")
        d = ImageDraw.Draw(sheet)
        for j, im in enumerate(imgs[p:p + per]):
            x, y = (j % cols) * TW, (j // cols) * (TH + 14)
            sheet.paste(im, (x, y + 14))
            t = start + (p + j) * step
            d.text((x + 3, y + 1), f"{int(t // 60)}:{int(t % 60):02d} ({int(t)})", fill="yellow")
        name = out / f"{sid}_{int(start + p * step):05d}.png"
        sheet.save(name)
        print(name)


if __name__ == "__main__":
    main()
