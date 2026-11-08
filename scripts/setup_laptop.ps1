# Sets up the always-on stream sync on the laptop (run setup_laptop.cmd, from the kit folder
# that scripts/make_laptop_kit.py builds). Safe to run again: it replaces its own tasks.
#  1. checks the two secret files Grant copied in (only that they exist; never shows them)
#  2. installs Python 3.12 (winget) if needed, then Playwright and its Chromium browser
#  3. creates the tasks: 2-hour sync, 10-minute game-time sync, weekend pre-game syncs, phone trigger at sign-in
#  4. keeps the laptop awake while plugged in, also with the lid closed
#  5. runs one sync, connects to the TV (it asks once to allow this laptop) and runs a
#     game-time check, so you can see it all work
$ErrorActionPreference = "Stop"
$Kit = $PSScriptRoot
Write-Host "Hub Sports sync setup in $Kit`n"

foreach ($f in "local.properties", "phone_sync_topic.txt") {
    if (-not (Test-Path (Join-Path $Kit $f))) {
        Write-Host "Missing $f. Copy it from C:\Dev\projects\FreeStreamingHub on the PC into $Kit, then run this again." -ForegroundColor Red
        exit 1
    }
}

# --- Python ---
function Find-Python {
    foreach ($p in @("$env:LOCALAPPDATA\Programs\Python\Python312\python.exe",
                     "$env:LOCALAPPDATA\Programs\Python\Python313\python.exe",
                     "$env:LOCALAPPDATA\Python\bin\python.exe")) {
        if (Test-Path $p) { return $p }
    }
    return $null
}
$Python = Find-Python
if (-not $Python) {
    Write-Host "Installing Python 3.12..."
    winget install -e --id Python.Python.3.12 --scope user --silent --accept-package-agreements --accept-source-agreements
    $Python = Find-Python
    if (-not $Python) {
        Write-Host "Python didn't install. Install Python 3.12 from https://www.python.org/downloads/ (tick 'Add to PATH'), then run this again." -ForegroundColor Red
        exit 1
    }
}
$Pythonw = Join-Path (Split-Path $Python) "pythonw.exe"
Write-Host "Python: $Python"

Write-Host "Installing Playwright and its browser (a few minutes the first time)..."
& $Python -m pip install --quiet --upgrade pip playwright
if ($LASTEXITCODE -ne 0) { Write-Host "pip install failed (see above)." -ForegroundColor Red; exit 1 }
& $Python -m playwright install chromium
if ($LASTEXITCODE -ne 0) { Write-Host "Browser install failed (see above)." -ForegroundColor Red; exit 1 }

# --- Tasks ---
$Scripts = Join-Path $Kit "scripts"
$Me = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
function Add-Task($Name, $Script, $Trigger, $Limit, $Extra = "") {
    $action = New-ScheduledTaskAction -Execute $Pythonw -Argument ("`"$(Join-Path $Scripts $Script)`" " + $Extra).Trim() -WorkingDirectory $Kit
    $s = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable `
        -MultipleInstances IgnoreNew -ExecutionTimeLimit $Limit
    Register-ScheduledTask -TaskName $Name -Action $action -Trigger $Trigger -Settings $s -Principal $Me -Force | Out-Null
    Write-Host "Task ready: $Name"
}
$hour = New-TimeSpan -Hours 1
Add-Task "HubSync feed sync" "auto_sync_feed.py" (New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(30) -RepetitionInterval (New-TimeSpan -Hours 2)) $hour
Add-Task "HubSync game-time sync" "game_time_sync.py" (New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(5) -RepetitionInterval (New-TimeSpan -Minutes 10)) $hour
# Weekend pre-game syncs (in season only, see weekend_sync.py): Sunday 9:40 AM (NFL), Saturday 8:40 AM (college football).
Add-Task "HubSync Sunday NFL" "weekend_sync.py" (New-ScheduledTaskTrigger -Weekly -DaysOfWeek Sunday -At 9:40AM) $hour "nfl"
Add-Task "HubSync Saturday CFB" "weekend_sync.py" (New-ScheduledTaskTrigger -Weekly -DaysOfWeek Saturday -At 8:40AM) $hour "cfb"
# The phone trigger keeps a connection open all the time, so no time limit.
Add-Task "HubSync phone trigger" "phone_trigger.py" (New-ScheduledTaskTrigger -AtLogOn -User "$env:USERDOMAIN\$env:USERNAME") (New-TimeSpan -Seconds 0)
Start-ScheduledTask -TaskName "HubSync phone trigger"

# --- Power: never sleep on AC power, lid closed = do nothing ---
$ok = $true
foreach ($a in @("/change standby-timeout-ac 0", "/change hibernate-timeout-ac 0",
                 "/setacvalueindex SCHEME_CURRENT SUB_BUTTONS LIDACTION 0", "/setactive SCHEME_CURRENT")) {
    & powercfg $a.Split(" ")
    if ($LASTEXITCODE -ne 0) { $ok = $false }
}
if ($ok) {
    Write-Host "Power: stays awake while plugged in, also with the lid closed."
} else {
    Write-Host "Couldn't change power settings. Set Sleep (plugged in) to Never and 'When I close the lid' (plugged in) to Do nothing by hand." -ForegroundColor Yellow
}

# --- First run ---
Write-Host "`nRunning one sync now (about 5-15 minutes)..."
Push-Location $Kit
& $Python (Join-Path $Scripts "auto_sync_feed.py")
Write-Host "`nLast lines of feed_sync.log:"
Get-Content (Join-Path $Kit "feed_sync.log") -Tail 3
Write-Host "`nConnecting to the TV to read your followed teams. The TV may now ask 'Allow USB debugging?':" -ForegroundColor Yellow
Write-Host "tick 'Always allow from this computer' and choose Allow."
$env:ANDROID_USER_HOME = Join-Path $Kit "android-user"
$adb = Join-Path $Kit "platform-tools\adb.exe"
# adb can wait a long time on a TV that's off or asleep; give up after 20 s.
function Connect-Tv {
    $p = Start-Process $adb -ArgumentList "connect", "192.168.1.66:5555" -NoNewWindow -PassThru
    if (-not $p.WaitForExit(20000)) {
        $p.Kill()
        Write-Host "The TV didn't answer (off or asleep?). Game-time syncs use the saved team list until it does." -ForegroundColor Yellow
    }
}
Connect-Tv
Read-Host "Press Enter once you've answered on the TV (or if it didn't ask)"
Connect-Tv
Write-Host "`nGame-time check:"
& $Python (Join-Path $Scripts "game_time_sync.py") --check
Pop-Location
Write-Host "`nDone. Tell Claude what the lines above say." -ForegroundColor Green
