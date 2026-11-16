"""Image embeddings, one frame per audio block (fps = 16000/15872), 224x224 squashed like PixelCopy would.
Saves C:\\Dev\\breaklab\\feat\\<sid>_vis_<model>.npz (E: blocks x D).
usage: python -I lab_vis.py MODEL NORM s00 ...   (MODEL = mnv3s_embed | mnv3l_embed, NORM = 01 | 11)"""
import subprocess, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_sheet
from ai_edge_litert.interpreter import Interpreter

S = 224


def main():
    model, norm = sys.argv[1], sys.argv[2]
    it = Interpreter(model_path=rf"C:\Dev\breaklab\models\{model}.tflite", num_threads=4)
    it.allocate_tensors()
    i_in = it.get_input_details()[0]["index"]; i_out = it.get_output_details()[0]["index"]
    for sid in sys.argv[3:]:
        lst = lab_sheet.concat_input(sid)
        # One frame at a time from ffmpeg's output (a 2-h game read whole needed several GB of memory).
        proc = subprocess.Popen([lab_sheet.FFMPEG, "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", lst,
                                 "-vf", f"fps=16000/15872,scale={S}:{S}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                                stdout=subprocess.PIPE)
        out = []
        while True:
            buf = proc.stdout.read(S * S * 3)
            if len(buf) < S * S * 3:
                break
            x = np.frombuffer(buf, np.uint8).reshape(S, S, 3).astype(np.float32) / 255.0
            if norm == "11":
                x = x * 2 - 1
            it.set_tensor(i_in, x[None])
            it.invoke()
            out.append(it.get_tensor(i_out)[0].copy())
        np.savez(Path(r"C:\Dev\breaklab\feat") / f"{sid}_vis_{model}{norm}.npz", E=np.array(out, np.float32))
        proc.wait(); print(sid, len(out), "frames")


if __name__ == "__main__":
    main()
