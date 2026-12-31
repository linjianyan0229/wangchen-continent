param(
    [switch]$DatabaseOnly,
    [switch]$UseSystemPostgres,
    [ValidateRange(1024,65535)][int]$DatabasePort = 55432,
    [ValidateRange(1024,65535)][int]$ServerPort = 18080
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$localRoot = Join-Path $projectRoot '.local'
if ($UseSystemPostgres) {
    if ($DatabaseOnly -or $PSBoundParameters.ContainsKey('DatabasePort')) {
        throw 'DatabaseOnly and DatabasePort are only for the portable PostgreSQL instance.'
    }
    & (Join-Path $PSScriptRoot 'with-local-postgres.ps1') -Action {
        $env:SERVER_PORT = "$ServerPort"
        & (Join-Path $PSScriptRoot 'mvn.ps1') spring-boot:run
    }
    exit $LASTEXITCODE
}
$toolchainPath = Join-Path $localRoot 'toolchain.json'
$runtimeConfigPath = Join-Path $localRoot 'runtime.json'
if (-not (Test-Path $toolchainPath) -or -not (Test-Path $runtimeConfigPath)) {
    throw '缺少项目工具链。请先运行 python scripts/bootstrap_local_tools.py'
}
$toolchainConfig = Get-Content -Raw $toolchainPath | ConvertFrom-Json
$runtimeConfig = Get-Content -Raw $runtimeConfigPath | ConvertFrom-Json
$runtimePath = $runtimeConfig.root
$postgresBin = Join-Path $toolchainConfig.postgres 'bin'
$dataPath = Join-Path $runtimePath 'postgres-data'
$passwordPath = Join-Path $runtimePath 'postgres-password.txt'
[IO.Directory]::CreateDirectory($runtimePath) | Out-Null
if (-not (Test-Path (Join-Path $postgresBin 'pg_ctl.exe'))) {
    throw '缺少项目内 PostgreSQL。请先运行 python scripts/bootstrap_local_tools.py'
}
if (-not (Test-Path -LiteralPath $passwordPath)) {
    $databasePassword = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    [IO.File]::WriteAllText($passwordPath, $databasePassword, [Text.UTF8Encoding]::new($false))
}
$env:PGPASSWORD = (Get-Content -Raw -LiteralPath $passwordPath).Trim()
if (-not (Test-Path (Join-Path $dataPath 'PG_VERSION'))) {
    & (Join-Path $postgresBin 'initdb.exe') -D $dataPath -U wangchen --encoding=UTF8 --locale=C --auth=scram-sha-256 --pwfile=$passwordPath
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL initdb 失败' }
}
& (Join-Path $postgresBin 'pg_ctl.exe') status -D $dataPath *> $null
if ($LASTEXITCODE -ne 0) {
    & (Join-Path $postgresBin 'pg_ctl.exe') start -D $dataPath -l (Join-Path $runtimePath 'postgres.log') -o "-h 127.0.0.1 -p $DatabasePort" -w
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL 启动失败，请检查 $runtimePath/postgres.log" }
}
foreach ($database in @('wangchen','wangchen_test')) {
    $exists = & (Join-Path $postgresBin 'psql.exe') -h 127.0.0.1 -p $DatabasePort -U wangchen -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '$database'"
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL 连接失败' }
    if ("$exists".Trim() -ne '1') {
        & (Join-Path $postgresBin 'createdb.exe') -h 127.0.0.1 -p $DatabasePort -U wangchen -O wangchen $database
        if ($LASTEXITCODE -ne 0) { throw "创建数据库 $database 失败" }
    }
}
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://127.0.0.1:$DatabasePort/wangchen"
$env:SPRING_DATASOURCE_USERNAME = 'wangchen'
$env:SPRING_DATASOURCE_PASSWORD = $env:PGPASSWORD
$env:SERVER_PORT = "$ServerPort"
Write-Host "PostgreSQL 已启动于 127.0.0.1:$DatabasePort"
if (-not $DatabaseOnly) {
    & (Join-Path $PSScriptRoot 'mvn.ps1') spring-boot:run
    exit $LASTEXITCODE
}

