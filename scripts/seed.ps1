# Tao lai (reset) toan bo du lieu demo + anh. Chay lai bat cu luc nao de quay ve trang thai ban dau.
$root = Split-Path -Parent $PSScriptRoot
Set-Location "$root\backend"
uv run python -m app.seed
