. "$PSScriptRoot/common.ps1"
Import-HotelEnvironment
& "$PSScriptRoot/start-db.ps1"
Push-Location "$projectRoot/code/server"
try {
    & .\mvnw.cmd --batch-mode --no-transfer-progress "-Dmaven.repo.local=$localRoot/m2" verify
    Assert-NativeSuccess 'Java build, integration tests and style checks'
} finally { Pop-Location }
Push-Location "$projectRoot/code/desktop"
try {
    & npm.cmd run lint
    Assert-NativeSuccess 'Frontend lint'
    & npm.cmd run build
    Assert-NativeSuccess 'Frontend type check and build'
} finally { Pop-Location }
