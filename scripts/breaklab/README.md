# Break lab: how the commercial-break detector was trained and tested

The app's detector (`app/.../data/BreakDetector.kt`) uses two small Google models (in
`app/src/main/assets/breaks/`) plus a few hundred trained numbers (`model.json`). These scripts
made those numbers and test them. Recordings and features live in `C:\Dev\breaklab` (outside the repo).
Nothing here prints stream links or titles.

1. **Record** live games: `python lab_record.py N MINUTES [leagues]` (copy-protected/DRM streams are skipped).
2. **Label**: `python lab_sheet.py s07 5 0 960 12 8` makes contact sheets (a frame every 5 s); the
   break times go in `labels.json` (B = commercial, I = studio show, X = unsure). `labels_test.json` is
   held out and never trained on.
3. **Features**: `lab_feat.py` (sound, 16 kHz), `lab_yam.py` (YAMNet scores, one per ~1 s),
   `lab_vis.py mnv3s_embed 01 ...` (MobileNet V3 small embeddings, one picture per second).
4. **Train**: `python -I lab_final2.py s02,s03,... model.json`: logistic models for sound and picture, a
   per-stream memory of earlier frames, weights and filter tuned leave-one-stream-out, then scored on
   the held-out test. Copy the output to `app/src/main/assets/breaks/model.json`.
5. **Check the app matches**: `python -I lab_sim.py model.json s06 2500 3400 C:\Dev\breaklab\golden.bin`, then
   `./gradlew testDebugUnitTest` (BreakDetectorTest compares the app with this Python twin).
6. **Replay in the app**: `lab_clip.py` cuts clips on the labels' timeline, `lab_serve2.py` serves them as
   fake-live streams to the emulator (debug builds read `files/test_streams.txt`, see HubApp), and
   `lab_watch.py` + `lab_eval_app.py` score the app's own decisions (debug builds log `HubBreaks`).

Results 2026-11-11 (v2, 3.5 h of labelled NHL/college broadcasts): wrongly muted 0.6% of game seconds,
sound back 0-4 s after the game returns, the first ~4-9 s of a break still heard.
