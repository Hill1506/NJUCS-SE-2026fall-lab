param([switch]$Smoke)
. "$PSScriptRoot/common.ps1"
Push-Location "$projectRoot/code/desktop"
try {
    if ($Smoke) { & npm.cmd run smoke } else { & npm.cmd run desktop }
    Assert-NativeSuccess 'Desktop application'
} finally { Pop-Location }
