. "$PSScriptRoot/common.ps1"
if (-not (Test-Path -LiteralPath "$pgData/PG_VERSION")) { throw 'Run setup-db.ps1 first.' }
& "$pgBin/pg_ctl.exe" status -D $pgData *> $null
if ($LASTEXITCODE -ne 0) {
    & "$pgBin/pg_ctl.exe" start -D $pgData -l "$localRoot/postgresql.log" -w -t 30
    Assert-NativeSuccess 'Start project database'
}
Write-Output 'Project PostgreSQL is running.'
