# Keo cac file CSV da xuat tu app ve thu muc ket_qua\
param([string]$Device = "emulator-5554")
$root = Split-Path -Parent $PSScriptRoot
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
New-Item -ItemType Directory -Force "$root\ket_qua" | Out-Null
& $adb -s $Device pull /sdcard/Android/data/vn.edu.kma.nhom5.toiuu/files/exports/ "$root\ket_qua\"
