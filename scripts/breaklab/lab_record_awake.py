"""Scheduled-task wrapper for lab_record.py: keeps the PC awake while recording (it sleeps after
20 idle minutes) and writes the recorder's output to C:\\Dev\\breaklab\\record_<label>.out.

usage: python -I lab_record_awake.py LABEL N MINUTES leagues
"""
import ctypes, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

ES_CONTINUOUS, ES_SYSTEM_REQUIRED = 0x80000000, 0x00000001


def main():
    label, rest = sys.argv[1], sys.argv[2:]
    out = open(Path(r"C:\Dev\breaklab") / f"record_{label}.out", "a", buffering=1, encoding="utf-8")
    sys.stdout = sys.stderr = out
    ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)
    try:
        import lab_record
        sys.argv = ["lab_record.py", *rest]
        lab_record.main()
    finally:
        ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS)


if __name__ == "__main__":
    main()
