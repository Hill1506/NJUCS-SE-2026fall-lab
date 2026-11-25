param([switch]$Demo)
. "$PSScriptRoot/common.ps1"
Import-HotelEnvironment
& "$PSScriptRoot/start-db.ps1"
$jar = Join-Path $projectRoot 'code/server/target/hotel-server-0.1.0.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw 'Run verify.ps1 to build the service first.' }
if ($Demo) { $env:HOTEL_DEMO = 'true' }
& java -jar $jar
Assert-NativeSuccess 'Hotel service'
