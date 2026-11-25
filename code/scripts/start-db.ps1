. "$PSScriptRoot/common.ps1"
if (-not (Test-Path -LiteralPath "$pgData/PG_VERSION")) { throw 'Run setup-db.ps1 first.' }
Import-HotelEnvironment
& "$pgBin/pg_ctl.exe" status -D $pgData *> $null
if ($LASTEXITCODE -ne 0) {
    # Keep the daemon out of PowerShell's output pipeline. In particular, do not use
    # Start-Process -Wait: on Windows it may wait for the entire descendant tree.
    $stdout = Join-Path $localRoot 'pgctl-start.stdout.log'
    $stderr = Join-Path $localRoot 'pgctl-start.stderr.log'
    $stdinFile = Join-Path $localRoot 'pgctl-start.stdin'
    Set-Content -LiteralPath $stdinFile -Value '' -Encoding ASCII
    $arguments = @('start', '-D', ('"' + $pgData + '"'), '-l',
        ('"' + "$localRoot/postgresql.log" + '"'), '-w', '-t', '30')
    $launcher = Start-Process -FilePath "$pgBin/pg_ctl.exe" -ArgumentList $arguments `
        -WindowStyle Hidden -PassThru -RedirectStandardInput $stdinFile `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    try {
        if (-not $launcher.WaitForExit(35000)) {
            throw "pg_ctl did not return within 35 seconds. Inspect $stderr and postgresql.log."
        }
        if ($launcher.ExitCode -ne 0) {
            throw "PostgreSQL startup failed (exit $($launcher.ExitCode)). Inspect $stderr and postgresql.log."
        }
    } finally { $launcher.Dispose() }
}
# A live PID is insufficient: require an authenticated SQL connection before Maven runs.
$previousPassword = $env:PGPASSWORD
$previousTimeout = $env:PGCONNECT_TIMEOUT
try {
    $env:PGPASSWORD = $env:HOTEL_DB_PASSWORD
    $env:PGCONNECT_TIMEOUT = '3'
    $ready = & "$pgBin/psql.exe" -X -h 127.0.0.1 -p 55432 -U $env:HOTEL_DB_USER `
        -d postgres -v ON_ERROR_STOP=1 -tAc 'SELECT 1'
    if ($LASTEXITCODE -ne 0 -or $ready -ne '1') {
        throw "PostgreSQL is not SQL-ready on 127.0.0.1:55432. Inspect $localRoot/postgresql.log."
    }
} finally {
    $env:PGPASSWORD = $previousPassword
    $env:PGCONNECT_TIMEOUT = $previousTimeout
}
Write-Output 'Project PostgreSQL is SQL-ready on 127.0.0.1:55432.'
