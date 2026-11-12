"""YAMNet scores per block (hop 15872 samples = 31x512, the same blocks as lab_feat.py).
Saves C:\\Dev\\breaklab\\feat\\<sid>_yam.npz (Y: blocks x 521).  usage: python -I lab_yam.py s00 ..."""
import sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_feat
from ai_edge_litert.interpreter import Interpreter

HOP = 31 * 512
WIN = 15600


def main():
    it = Interpreter(model_path=r"C:\Dev\breaklab\models\yamnet_cls.tflite")
    it.allocate_tensors()
    i_in = it.get_input_details()[0]["index"]; i_out = it.get_output_details()[0]["index"]
    for sid in sys.argv[1:]:
        x = lab_feat.pcm(sid).astype(np.float32)
        nb = len(x) // HOP
        Y = np.zeros((nb, 521), np.float32)
        for b in range(nb):
            seg = x[b * HOP: b * HOP + WIN]
            if len(seg) < WIN:
                seg = np.pad(seg, (0, WIN - len(seg)))
            it.set_tensor(i_in, seg)
            it.invoke()
            Y[b] = it.get_tensor(i_out)[0]
        np.savez(lab_feat.LAB / "feat" / f"{sid}_yam.npz", Y=Y)
        print(sid, nb, "blocks")


if __name__ == "__main__":
    main()
