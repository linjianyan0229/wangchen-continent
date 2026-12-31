[CmdletBinding()]
param(
    [Parameter(Mandatory)][scriptblock]$Action,
    [switch]$TestDatabase
)

$ErrorActionPreference = 'Stop'
$configPath = Join-Path (Split-Path -Parent $PSScriptRoot) '.local/local-db.env'
if (-not (Test-Path -LiteralPath $configPath -PathType Leaf)) {
    throw 'Missing .local/local-db.env. See the Windows setup in README.md.'
}

# Read only the expected fields as data. Never execute the file or log its values.
$config = @{}
foreach ($line in Get-Content -LiteralPath $configPath -Encoding UTF8) {
    if ($line -match '^\s*(SPRING_DATASOURCE_(?:URL|USERNAME|PASSWORD)|TEST_DATABASE_URL)\s*=\s*(.*)$') {
        $key = $Matches[1]
        $value = $Matches[2].Trim()
        if ($value -match '^([''"])(.*)\1$') { $value = $Matches[2] }
        $config[$key] = $value
    }
}
if ([string]::IsNullOrWhiteSpace($config.SPRING_DATASOURCE_USERNAME) -or
    [string]::IsNullOrWhiteSpace($config.SPRING_DATASOURCE_PASSWORD)) {
    throw 'Missing local PostgreSQL username or password in .local/local-db.env.'
}

$baseUrl = 'jdbc:postgresql://127.0.0.1:5432/wangchen'
$variables = @{
    SPRING_DATASOURCE_URL = $baseUrl
    SPRING_DATASOURCE_USERNAME = $config.SPRING_DATASOURCE_USERNAME
    SPRING_DATASOURCE_PASSWORD = $config.SPRING_DATASOURCE_PASSWORD
}
if ($TestDatabase) {
    # Integration tests reset tables. Reject other hosts, databases and JDBC options.
    $testUrl = $baseUrl + '_test'
    if ($config.TEST_DATABASE_URL -cne $testUrl -or ($env:TEST_DATABASE_URL -and $env:TEST_DATABASE_URL -cne $testUrl)) {
        throw 'Verification requires TEST_DATABASE_URL to target 127.0.0.1:5432/wangchen_test.'
    }
    $variables.SPRING_DATASOURCE_URL = $testUrl
    $variables.TEST_DATABASE_URL = $testUrl
    $variables.TEST_DATABASE_USERNAME = $config.SPRING_DATASOURCE_USERNAME
    $variables.TEST_DATABASE_PASSWORD = $config.SPRING_DATASOURCE_PASSWORD
} elseif ($config.SPRING_DATASOURCE_URL -cne $baseUrl) {
    throw 'Local development requires SPRING_DATASOURCE_URL to target 127.0.0.1:5432/wangchen.'
}

$previous = @{}
try {
    foreach ($key in $variables.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, $variables[$key])
    }
    & $Action
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key])
    }
}
