@echo off
rem Installs the last built debug app on the TV and logs the result to install_tv.log.
rem Double-click to run now; the one-time task "HubSports install on TV" also runs it.
rem Uses the project's ADB keys (C:\Dev\android-user), so the TV doesn't ask to allow a new computer.
set ANDROID_USER_HOME=C:\Dev\android-user
set ADB=C:\Dev\Android\Sdk\platform-tools\adb.exe
set TV=192.168.1.66:5555
cd /d "%~dp0.."
echo %date% %time%  installing on the TV >> install_tv.log
"%ADB%" connect %TV% >> install_tv.log 2>&1
"%ADB%" -s %TV% install -r -t app\build\outputs\apk\debug\app-debug.apk >> install_tv.log 2>&1
if errorlevel 1 (echo %date% %time%  install failed, the TV may be off or asleep >> install_tv.log) else (echo %date% %time%  installed >> install_tv.log)
