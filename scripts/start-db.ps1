# Khoi dong PostgreSQL cho demo.
#  - Neu co Docker: docker compose up -d
#  - Neu khong: dung binary PostgreSQL da cai (mac dinh PG14) tao cluster rieng trong .pgdata, cong 55432
param([string]$PgBin = "C:\Program Files\PostgreSQL\14\bin", [int]$Port = 55432)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (Get-Command docker -ErrorAction SilentlyContinue) {
  docker compose -f "$root\docker-compose.yml" up -d
  exit $LASTEXITCODE
}
$data = Join-Path $root ".pgdata"
if (-not (Test-Path "$data\PG_VERSION")) {
  $pw = Join-Path $env:TEMP "toiuu_pw.txt"
  Set-Content -Path $pw -Value "demo" -NoNewline -Encoding ascii
  & "$PgBin\initdb.exe" -D $data -U demo --pwfile=$pw -A scram-sha-256 -E UTF8 --locale=C | Out-Host
  Remove-Item $pw
  Add-Content "$data\postgresql.conf" "`nport = $Port`nlisten_addresses = '127.0.0.1'`nmax_connections = 200`nshared_buffers = 256MB`n"
}
& "$PgBin\pg_ctl.exe" -D $data -l "$data\server.log" -w start
$env:PGPASSWORD = "demo"
$exists = & "$PgBin\psql.exe" -h 127.0.0.1 -p $Port -U demo -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='toiuu_demo'"
if ($exists -ne "1") { & "$PgBin\psql.exe" -h 127.0.0.1 -p $Port -U demo -d postgres -c "CREATE DATABASE toiuu_demo" }
Write-Host "PostgreSQL san sang: 127.0.0.1:$Port db=toiuu_demo user=demo"
