# Kiem thu backend dang chay: health, seed, du lieu hai che do khop nhau
$root = Split-Path -Parent $PSScriptRoot
Set-Location "$root\backend"
$env:PYTHONIOENCODING = "utf-8"
uv run python tests/smoke_test.py
