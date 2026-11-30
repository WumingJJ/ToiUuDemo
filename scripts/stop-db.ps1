param([string]$PgBin = "C:\Program Files\PostgreSQL\14\bin")
$root = Split-Path -Parent $PSScriptRoot
if (Get-Command docker -ErrorAction SilentlyContinue) { docker compose -f "$root\docker-compose.yml" down; exit }
& "$PgBin\pg_ctl.exe" -D (Join-Path $root ".pgdata") -m fast stop
