@echo off
rem Runs the stream-list sync once, right now (same as the 2-hour task), then shows the result.
rem Double-click it in File Explorer. Takes about 2 minutes; no browser window appears.
cd /d "%~dp0.."
echo Syncing the stream list... (about 2 minutes)
"C:\Users\maney\AppData\Local\Python\bin\python.exe" scripts\auto_sync_feed.py
echo.
echo Last log lines:
powershell -NoProfile -Command "Get-Content feed_sync.log -Tail 3"
echo.
echo The app picks up the new list within about 10 minutes.
pause
