. "$PSScriptRoot/common.ps1"
& "$pgBin/pg_ctl.exe" status -D $pgData *> $null
if ($LASTEXITCODE -eq 0) {
    & "$pgBin/pg_ctl.exe" stop -D $pgData -m fast -w -t 30
    Assert-NativeSuccess 'Stop project database'
}
