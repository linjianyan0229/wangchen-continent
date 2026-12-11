[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$runtimeConfigPath = Join-Path $projectRoot '.local/runtime.json'

# Fail before starting tools if a caller accidentally supplies the production URL.
function Assert-TestDatabaseUrl {
    param([Parameter(Mandatory)][string]$Url)
    if (-not $Url.StartsWith('jdbc:postgresql://', [StringComparison]::Ordinal)) {
        throw 'Refusing verification: TEST_DATABASE_URL must be an explicit PostgreSQL JDBC URL.'
    }
    $target = $null
    if (-not [Uri]::TryCreate($Url.Substring(5), [UriKind]::Absolute, [ref]$target)) {
        throw 'Refusing verification: malformed TEST_DATABASE_URL.'
    }
    if ([string]::IsNullOrWhiteSpace($target.Host) -or $target.UserInfo -or $target.Fragment -or
        $target.AbsolutePath -cnotmatch '^/[A-Za-z0-9_]+_test$') {
        throw 'Refusing verification: database name must end with _test; production databases are never reset.'
    }
}

$testDatabaseUrl = $env:TEST_DATABASE_URL
if ([string]::IsNullOrWhiteSpace($testDatabaseUrl)) {
    $testDatabaseUrl = 'jdbc:postgresql://127.0.0.1:55432/wangchen_test'
}
Assert-TestDatabaseUrl -Url $testDatabaseUrl

if (-not (Test-Path -LiteralPath $runtimeConfigPath -PathType Leaf)) {
    throw 'Missing .local/runtime.json. Run scripts/bootstrap_local_tools.py first.'
}

& (Join-Path $PSScriptRoot 'start-local.ps1') -DatabaseOnly
if (-not $?) { throw 'Starting the local test database failed.' }

$runtimeConfig = Get-Content -LiteralPath $runtimeConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
if ([string]::IsNullOrWhiteSpace($runtimeConfig.root)) {
    throw 'Missing root in .local/runtime.json.'
}
$passwordPath = Join-Path $runtimeConfig.root 'postgres-password.txt'
if (-not (Test-Path -LiteralPath $passwordPath -PathType Leaf)) {
    throw 'Missing PostgreSQL runtime password file.'
}
$testDatabasePassword = (Get-Content -LiteralPath $passwordPath -Raw -Encoding UTF8).Trim()
if ([string]::IsNullOrWhiteSpace($testDatabasePassword)) {
    throw 'The PostgreSQL runtime password is empty.'
}

$env:TEST_DATABASE_URL = $testDatabaseUrl
if ([string]::IsNullOrWhiteSpace($env:TEST_DATABASE_USERNAME)) {
    $env:TEST_DATABASE_USERNAME = 'wangchen'
}
$env:TEST_DATABASE_PASSWORD = $testDatabasePassword
Assert-TestDatabaseUrl -Url $env:TEST_DATABASE_URL
Write-Host 'Running backend unit and integration verification against the guarded _test database.'

# mvn.ps1 propagates Maven exit status, so CI also fails on test failures.
& (Join-Path $PSScriptRoot 'mvn.ps1') -B -ntp verify -Pintegration
if (-not $?) { throw 'Maven integration verification failed.' }
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
