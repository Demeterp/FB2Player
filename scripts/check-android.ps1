$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
& java -version
& adb version
& "$env:ANDROID_HOME\emulator\emulator.exe" -accel-check
& "$env:ANDROID_HOME\emulator\emulator.exe" -list-avds
& adb devices -l
foreach ($required in @('platforms\android-30\android.jar', 'build-tools\36.0.0\aapt2.exe', 'cmdline-tools\latest\bin\android.exe')) {
    if (-not (Test-Path -LiteralPath "$env:ANDROID_HOME\$required")) { throw "Missing SDK component: $required" }
}
Write-Host 'Android preparation checks passed. Application build is not checked: no Gradle project yet.'
