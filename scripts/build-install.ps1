# Build APK debug va cai len emulator dang chay (mac dinh emulator-5554)
param([string]$Device = "emulator-5554")
$root = Split-Path -Parent $PSScriptRoot
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
Set-Location "$root\android"
.\gradlew.bat assembleDebug
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $adb -s $Device install -r "app\build\outputs\apk\debug\app-debug.apk"
& $adb -s $Device shell am start -n vn.edu.kma.nhom5.toiuu/.MainActivity
