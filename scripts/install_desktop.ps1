# Installs Sports LIVE for Windows (the desktop app in desktop/) for this user:
#   1. builds it into one .jar (./gradlew :desktop:packageUberJarForCurrentOS)
#   2. copies it and its icon to %LOCALAPPDATA%\HubSports
#   3. adds "Sports LIVE" shortcuts to the Start menu and the desktop
# It runs on Android Studio's bundled Java and plays video through the installed VLC.
# Run it again after changes to update the installed copy. Run: scripts\install_desktop.cmd
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$java = "C:\Program Files\Android\Android Studio\jbr"
$env:JAVA_HOME = $java
$env:GRADLE_USER_HOME = "C:\Dev\gradle"

Push-Location $root
try {
    & .\gradlew.bat :desktop:packageUberJarForCurrentOS -q
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
} finally { Pop-Location }

$dest = Join-Path $env:LOCALAPPDATA "HubSports"
New-Item -ItemType Directory -Force $dest | Out-Null
Copy-Item (Join-Path $root "desktop\build\compose\jars\Sports LIVE-windows-x64-1.0.0.jar") (Join-Path $dest "HubSports.jar") -Force

# Windows shortcuts want an .ico; make one from the TV app's launcher icon.
$ico = Join-Path $dest "HubSports.ico"
Add-Type -AssemblyName System.Drawing
$png = [System.Drawing.Image]::FromFile((Join-Path $root "app\src\main\res\mipmap-xxxhdpi\ic_launcher.png"))
$bmp = New-Object System.Drawing.Bitmap $png, 256, 256
$ms = New-Object System.IO.MemoryStream
$bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
$bytes = $ms.ToArray()
$fs = [System.IO.File]::Create($ico)
$w = New-Object System.IO.BinaryWriter $fs
# ICO header with one 256x256 PNG image.
$w.Write([UInt16]0); $w.Write([UInt16]1); $w.Write([UInt16]1)
$w.Write([Byte]0); $w.Write([Byte]0); $w.Write([Byte]0); $w.Write([Byte]0)
$w.Write([UInt16]1); $w.Write([UInt16]32); $w.Write([UInt32]$bytes.Length); $w.Write([UInt32]22)
$w.Write($bytes)
$w.Close(); $png.Dispose(); $bmp.Dispose()

$shell = New-Object -ComObject WScript.Shell
$places = @(
    (Join-Path ([Environment]::GetFolderPath("Programs")) "Sports LIVE.lnk"),
    (Join-Path ([Environment]::GetFolderPath("Desktop")) "Sports LIVE.lnk")
)
foreach ($lnk in $places) {
    $s = $shell.CreateShortcut($lnk)
    # javaw = no console window. Native access lets the VLC bridge (JNA) load without warnings.
    $s.TargetPath = Join-Path $java "bin\javaw.exe"
    $s.Arguments = "--enable-native-access=ALL-UNNAMED -jar `"$dest\HubSports.jar`""
    $s.WorkingDirectory = $dest
    $s.IconLocation = $ico
    $s.Description = "Sports LIVE: live scores, picks and streams"
    $s.Save()
}
"Installed to $dest; shortcuts in the Start menu and on the desktop."
