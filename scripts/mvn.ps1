$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$javaHomePath = Join-Path $projectRoot '.local/tools/jdk'
$mavenPath = Join-Path $projectRoot '.local/tools/maven/bin/mvn.cmd'
if (Test-Path -LiteralPath $javaHomePath) {
    $env:JAVA_HOME = $javaHomePath
    $env:PATH = "$javaHomePath/bin;$env:PATH"
}
if (-not (Test-Path -LiteralPath $mavenPath)) {
    $installedMaven = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if (-not $installedMaven) { throw '未找到 Maven。请先运行 python scripts/bootstrap_local_tools.py' }
    $mavenPath = $installedMaven.Source
}
Push-Location (Join-Path $projectRoot 'server')
try {
    & $mavenPath @args
    $mavenExit = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $mavenExit

