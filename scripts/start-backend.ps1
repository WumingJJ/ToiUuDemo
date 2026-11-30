# Chay backend FastAPI tren 0.0.0.0:8000 (emulator truy cap qua http://10.0.2.2:8000)
$root = Split-Path -Parent $PSScriptRoot
Set-Location "$root\backend"
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000 --log-level warning
