param([string]$Name = 'FB2Player_API_30', [switch]$Headless)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$available = & "$env:ANDROID_HOME\emulator\emulator.exe" -list-avds
if ($Name -notin $available) { throw "AVD not found: $Name" }
$argsForEmulator = @('-avd', $Name, '-port', '5554', '-no-snapshot-load', '-no-boot-anim')
if ($Headless) { $argsForEmulator += '-no-window' }
Start-Process -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList $argsForEmulator -WindowStyle Hidden
Write-Host 'Emulator started. Check readiness with: adb devices; adb -e shell getprop sys.boot_completed'
