[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'with-local-postgres.ps1') -TestDatabase -Action {
    Write-Host 'Running backend verification against local PostgreSQL on 127.0.0.1:5432/wangchen_test.'
    & (Join-Path $PSScriptRoot 'mvn.ps1') -B -ntp verify -Pintegration
}
exit $LASTEXITCODE
