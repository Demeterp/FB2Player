param([string]$DeviceSerial = 'emulator-5554', [int]$Samples = 30)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$projectRoot = Split-Path -Parent $PSScriptRoot
$report = Join-Path $projectRoot '.setup\step4-resources.txt'
"Emulator sample, $(Get-Date -Format o); NOT Samsung M52. PSS sampled once per second, not a guaranteed peak." | Set-Content -Encoding UTF8 $report
$maxPss = 0
for ($i = 0; $i -lt $Samples; $i++) {
    $snapshot = & adb -s $DeviceSerial shell dumpsys meminfo org.fb2player.check
    $snapshot | Add-Content -Encoding UTF8 $report
    $match = [regex]::Match(($snapshot -join "`n"), 'TOTAL PSS:\s+(\d+)')
    if ($match.Success) { $maxPss = [Math]::Max($maxPss, [int]$match.Groups[1].Value) }
    Start-Sleep -Seconds 1
}
"Maximum sampled PSS: $maxPss KiB" | Add-Content -Encoding UTF8 $report
& adb -s $DeviceSerial shell run-as org.fb2player.check du -k -d 2 . | Add-Content -Encoding UTF8 $report
$apkPath = ((& adb -s $DeviceSerial shell pm path org.fb2player.check) -replace '^package:', '').Trim()
if ($apkPath -match '^/data/app/[^\r\n]+/base\.apk$') {
    $installDirectory = $apkPath.Substring(0, $apkPath.LastIndexOf('/'))
    & adb -s $DeviceSerial shell du -k -d 1 $installDirectory | Add-Content -Encoding UTF8 $report
}
# AVD userdebug only: include the entire existing Google engine/data (even RU data)
# conservatively, without changing voices or the device's network configuration.
& adb -s $DeviceSerial shell su 0 du -k -d 1 /product/app/GoogleTTS /data/user/0/com.google.android.tts /data/user_de/0/com.google.android.tts | Add-Content -Encoding UTF8 $report
Write-Output "Maximum sampled PSS: $maxPss KiB; $report"
