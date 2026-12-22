param(
    [string]$SdkPath = 'D:\Dev\AndroidSDK',
    [string]$JdkPath = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.7.6-hotspot'
)
$ErrorActionPreference = 'Stop'
foreach ($required in @("$SdkPath\platform-tools\adb.exe", "$JdkPath\bin\java.exe")) {
    if (-not (Test-Path -LiteralPath $required)) { throw "Not found: $required" }
}
$env:ANDROID_HOME = $SdkPath
$env:ANDROID_SDK_ROOT = $SdkPath
$env:JAVA_HOME = $JdkPath
$entries = @("$JdkPath\bin", "$SdkPath\platform-tools", "$SdkPath\emulator", "$SdkPath\cmdline-tools\latest\bin")
$env:Path = (($entries + ($env:Path -split ';') | Select-Object -Unique) -join ';')
Write-Host "Android SDK: $SdkPath"
Write-Host "Java: $JdkPath"
