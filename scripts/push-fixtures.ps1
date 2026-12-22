param([string]$Serial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$fixtures = Join-Path (Split-Path $PSScriptRoot -Parent) 'test-data\books'
if (-not (Test-Path -LiteralPath $fixtures)) { throw 'Generate fixtures first: python scripts/generate-fixtures.py' }
& adb -s $Serial shell mkdir -p /sdcard/Download/Telegram
if ($LASTEXITCODE -ne 0) { throw 'Cannot access emulator' }
& adb -s $Serial push "$fixtures/." /sdcard/Download/Telegram/
if ($LASTEXITCODE -ne 0) { throw 'Fixture upload failed' }
& adb -s $Serial push "$fixtures\short-utf8.fb2" /sdcard/Download/
if ($LASTEXITCODE -ne 0) { throw 'Fixture upload failed' }
