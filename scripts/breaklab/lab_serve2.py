"""Serve replay clips (lab_clip.py) as fake-live HLS. PROGRAM-DATE-TIME = sid number x 1e6 s +
recording second, so the app's HubBreaks t= maps straight onto the labels. Each clip starts when
the server starts, HEAD segments already "aired". usage: python -I lab_serve2.py PORT s02_1950 s07_2150 ..."""
import datetime, http.server, socketserver, sys, time
from pathlib import Path

CLIPS = Path(r"C:\Dev\breaklab\clips")
WINDOW, HEAD = 15, 4


class Clip:
    def __init__(self, name):
        self.name = name
        self.sid, start = name.split("_")
        self.start = int(start)
        self.durs = [float(l[8:].split(",")[0]) for l in (CLIPS / name / "index.m3u8").read_text().splitlines() if l.startswith("#EXTINF:")]
        self.starts = [0.0]
        for d in self.durs:
            self.starts.append(self.starts[-1] + d)
        self.t0 = time.time()

    def edge(self):
        el = time.time() - self.t0
        i = HEAD
        while i + 1 < len(self.durs) and self.starts[i + 1] - self.starts[HEAD] <= el:
            i += 1
        return i

    def playlist(self):
        e = self.edge(); lo = max(0, e - WINDOW + 1)
        out = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:5", f"#EXT-X-MEDIA-SEQUENCE:{lo}"]
        for i in range(lo, e + 1):
            pdt = datetime.datetime(1970, 1, 1, tzinfo=datetime.timezone.utc) + datetime.timedelta(seconds=int(self.sid[1:]) * 1_000_000 + self.start + self.starts[i])
            out.append("#EXT-X-PROGRAM-DATE-TIME:" + pdt.strftime("%Y-%m-%dT%H:%M:%S.") + f"{pdt.microsecond // 1000:03d}Z")
            out.append(f"#EXTINF:{self.durs[i]:.3f},")
            out.append(f"seg_{i:05d}.ts")
        if e + 1 >= len(self.durs):
            out.append("#EXT-X-ENDLIST")
        return "\n".join(out) + "\n"


clips = {}


class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        parts = self.path.strip("/").split("/")
        c = clips.get(parts[0]) if len(parts) == 2 else None
        if not c:
            return self.send_error(404)
        if parts[1] == "live.m3u8":
            body, ctype = c.playlist().encode(), "application/vnd.apple.mpegurl"
        else:
            f = CLIPS / c.name / parts[1]
            if not f.exists():
                return self.send_error(404)
            body, ctype = f.read_bytes(), "video/mp2t"
        self.send_response(200)
        self.send_header("Content-Type", ctype); self.send_header("Content-Length", str(len(body))); self.send_header("Cache-Control", "no-cache")
        self.end_headers(); self.wfile.write(body)


class TS(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


for n in sys.argv[2:]:
    clips[n] = Clip(n)
print("serving", list(clips), flush=True)
TS(("0.0.0.0", int(sys.argv[1])), H).serve_forever()
