"""Cut a replay clip on the labels' own timeline (the concat timeline): re-encoded to 720p30 with a
keyframe every 4 s, as 4-s HLS segments. Clip time 0 = recording second START.
usage: python -I lab_clip.py sid START DURATION     -> C:\\Dev\\breaklab\\clips\\<sid>_<START>\\"""
import subprocess, sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import lab_sheet

sid, start, dur = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
out = Path(r"C:\Dev\breaklab\clips") / f"{sid}_{start}"
out.mkdir(parents=True, exist_ok=True)
lst = lab_sheet.concat_input(sid)
cmd = [lab_sheet.FFMPEG, "-hide_banner", "-loglevel", "error", "-y", "-ss", str(start), "-f", "concat", "-safe", "0", "-i", lst,
       "-t", str(dur), "-vf", "scale=1280:720", "-r", "30", "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
       "-g", "120", "-keyint_min", "120", "-sc_threshold", "0", "-c:a", "aac", "-b:a", "128k", "-ar", "48000", "-ac", "2",
       "-f", "hls", "-hls_time", "4", "-hls_list_size", "0", "-hls_segment_filename", str(out / "seg_%05d.ts"), str(out / "index.m3u8")]
subprocess.run(cmd, check=True)
print(out, len(list(out.glob("seg_*.ts"))), "segments")
