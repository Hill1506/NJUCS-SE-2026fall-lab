. "$PSScriptRoot/common.ps1"
New-Item -ItemType Directory -Force -Path $localRoot | Out-Null
if (-not (Test-Path -LiteralPath (Join-Path $pgBin 'initdb.exe'))) {
    $archive = Join-Path $localRoot 'postgresql.zip'
    if (-not (Test-Path -LiteralPath $archive)) {
        Invoke-WebRequest 'https://get.enterprisedb.com/postgresql/postgresql-18.6-5-windows-x64-binaries.zip' -OutFile $archive
    }
    # Pinned digest of the official EDB archive used for M0 reproducibility.
    $expected = 'E2246BA91D22345BC3D017586C09EDE52D9DF180B1EEB480F050445F1CAD84E2'
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $expected) {
        throw 'PostgreSQL archive digest differs from the M0 artifact.'
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try {
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -match '^pgsql/(bin|lib|share)/' -and $entry.Name) {
                $target = [IO.Path]::GetFullPath((Join-Path $localRoot $entry.FullName))
                if (-not $target.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar)) {
                    throw 'Archive path escapes the project runtime directory.'
                }
                New-Item -ItemType Directory -Force -Path (Split-Path $target) | Out-Null
                [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
            }
        }
    } finally { $zip.Dispose() }
}
if (-not (Test-Path -LiteralPath $settingsFile)) {
    if (Test-Path -LiteralPath (Join-Path $pgData 'PG_VERSION')) {
        throw 'Existing cluster has no settings file; restore its credentials instead of reinitializing.'
    }
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    @{username='hotel'; password=[Convert]::ToBase64String($bytes)} |
        ConvertTo-Json | Set-Content -LiteralPath $settingsFile -Encoding UTF8
}
Import-HotelEnvironment
if (-not (Test-Path -LiteralPath (Join-Path $pgData 'PG_VERSION'))) {
    $passwordFile = Join-Path $localRoot 'init-password.txt'
    try {
        Set-Content -LiteralPath $passwordFile -Value $env:HOTEL_DB_PASSWORD -Encoding ASCII
        & "$pgBin/initdb.exe" -D $pgData -U hotel -E UTF8 --locale=C --auth=scram-sha-256 "--pwfile=$passwordFile"
        Assert-NativeSuccess 'Database initialization'
    } finally {
        if (Test-Path -LiteralPath $passwordFile) { Remove-Item -LiteralPath $passwordFile }
    }
    Add-Content -LiteralPath "$pgData/postgresql.conf" -Value "`nlisten_addresses = '127.0.0.1'`nport = 55432`n"
}
& "$PSScriptRoot/start-db.ps1"
$previousPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $env:HOTEL_DB_PASSWORD
    foreach ($database in @('hotel', 'hotel_test')) {
        $exists = & "$pgBin/psql.exe" -h 127.0.0.1 -p 55432 -U hotel -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$database'"
        Assert-NativeSuccess 'Database inspection'
        if ($exists -ne '1') {
            & "$pgBin/createdb.exe" -h 127.0.0.1 -p 55432 -U hotel $database
            Assert-NativeSuccess "Create $database"
        }
    }
} finally { $env:PGPASSWORD = $previousPassword }
Write-Output 'Local development and isolated test databases are ready on 127.0.0.1:55432.'
