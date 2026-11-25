$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$localRoot = Join-Path $projectRoot '.local'
$pgBin = Join-Path $localRoot 'pgsql/bin'
$pgData = Join-Path $localRoot 'pgdata'
$settingsFile = Join-Path $localRoot 'connection.json'

function Import-HotelEnvironment {
    if (-not (Test-Path -LiteralPath $settingsFile)) { throw 'Run setup-db.ps1 first.' }
    $settings = Get-Content -LiteralPath $settingsFile -Raw | ConvertFrom-Json
    $env:HOTEL_DB_USER = $settings.username
    $env:HOTEL_DB_PASSWORD = $settings.password
    $env:HOTEL_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/hotel'
    $env:HOTEL_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/hotel_test'
    $env:MAVEN_USER_HOME = Join-Path $localRoot 'maven'
    $env:npm_config_cache = Join-Path $localRoot 'npm-cache'
}

function Assert-NativeSuccess([string]$Operation) {
    if ($LASTEXITCODE -ne 0) { throw "$Operation failed (exit $LASTEXITCODE)." }
}
