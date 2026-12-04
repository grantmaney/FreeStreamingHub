@echo off
rem Builds Sports LIVE for Windows and adds Start menu / desktop shortcuts (see install_desktop.ps1).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install_desktop.ps1"
pause
