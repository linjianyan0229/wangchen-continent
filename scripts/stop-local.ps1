$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$toolchainConfig = Get-Content -Raw (Join-Path $projectRoot '.local/toolchain.json') | ConvertFrom-Json
$runtimeConfig = Get-Content -Raw (Join-Path $projectRoot '.local/runtime.json') | ConvertFrom-Json
$postgresCtl = Join-Path $toolchainConfig.postgres 'bin/pg_ctl.exe'
$dataPath = Join-Path $runtimeConfig.root 'postgres-data'
if (Test-Path (Join-Path $dataPath 'PG_VERSION')) {
    & $postgresCtl stop -D $dataPath -m fast -w
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL 未能正常停止，请检查日志。' }
}
