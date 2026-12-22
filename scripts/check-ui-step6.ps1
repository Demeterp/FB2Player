param([string]$DeviceSerial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$projectRoot = Split-Path -Parent $PSScriptRoot
$artifacts = Join-Path $projectRoot '.setup'
function Read-Ui {
    & adb -s $DeviceSerial shell uiautomator dump /sdcard/step6-ui.xml | Out-Null
    $raw = & adb -s $DeviceSerial shell cat /sdcard/step6-ui.xml
    [xml]($raw -join "`n")
}
function Find-Node([string]$Label, [switch]$Prefix) {
    $ui = Read-Ui
    $ui.SelectNodes('//node') | Where-Object {
        $_.bounds -ne '[0,0][0,0]' -and ($_.text -eq $Label -or $_.'content-desc' -eq $Label -or $_.'resource-id' -eq $Label -or
        ($Prefix -and $_.text.StartsWith($Label)))
    } | Select-Object -First 1
}
function Tap([string]$Label, [switch]$Prefix) {
    $node = Find-Node $Label -Prefix:$Prefix
    for ($attempt = 0; $null -eq $node -and $attempt -lt 12; $attempt++) {
        $display = (& adb -s $DeviceSerial shell wm size) -join ' '
        $size = [regex]::Matches($display, '(\d+)x(\d+)') | Select-Object -Last 1
        $x = [int]([int]$size.Groups[1].Value / 2)
        $height = [int]$size.Groups[2].Value
        & adb -s $DeviceSerial shell input swipe $x ([int]($height * 0.82)) $x ([int]($height * 0.35)) 300
        $node = Find-Node $Label -Prefix:$Prefix
    }
    if ($null -eq $node) { throw "UI control not found: $Label" }
    $points = [regex]::Matches($node.bounds, '\d+') | ForEach-Object { [int]$_.Value }
    & adb -s $DeviceSerial shell input tap ([int](($points[0]+$points[2])/2)) ([int](($points[1]+$points[3])/2))
    Start-Sleep -Milliseconds 350
}
function Capture([string]$Name) {
    & adb -s $DeviceSerial shell screencap -p /sdcard/step6.png
    # adb writes successful transfer statistics to stderr on Windows PowerShell.
    $ErrorActionPreference = 'Continue'
    & adb -s $DeviceSerial pull /sdcard/step6.png "$artifacts/step6-$Name.png" 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Screenshot transfer failed' }
    $ErrorActionPreference = 'Stop'
    (Read-Ui).Save("$artifacts/step6-$Name.xml")
    Write-Output "Captured $Name"
}
function Require-Text([string]$Text, [switch]$Prefix) {
    if ($null -eq (Find-Node $Text -Prefix:$Prefix)) { throw "Expected UI text: $Text" }
}
function Back-ToReader {
    for ($attempt = 0; $attempt -lt 6; $attempt++) {
        $resumed = (& adb -s $DeviceSerial shell dumpsys activity activities | Select-String 'mResumedActivity') -join ''
        if ($resumed.Contains('org.fb2player.check')) { return }
        & adb -s $DeviceSerial shell input keyevent 4
        Start-Sleep -Milliseconds 350
    }
    throw 'Could not leave the system file picker'
}
& adb -s $DeviceSerial shell am start -n org.fb2player.check/.MainActivity | Out-Null
Start-Sleep -Seconds 2
Tap 'Меню'
Tap 'Home'
Tap 'Audio integration'
Start-Sleep -Seconds 2
Require-Text 'Resume'
Capture 'player'
Tap 'Сон' -Prefix
foreach ($value in @(5,10,15,20,30)) { Require-Text "$value мин" }
Tap '5 мин'
Capture 'timer'
Tap 'Готово'
Require-Text "Сон`n5:00"
Tap 'Resume'
Start-Sleep -Seconds 2
Tap 'Пауза'
Require-Text 'Resume'
Capture 'paused'
Tap 'Скорость' -Prefix
Tap '0,5×' -Prefix
Require-Text "Скорость`n0,5×"
Tap 'Скорость' -Prefix
Tap '1,0×' -Prefix
Tap 'Меню'
Tap 'Закладки'
Require-Text 'Закладки'
Capture 'bookmarks'
& adb -s $DeviceSerial shell input keyevent 4
Tap 'Меню'
Tap 'История переходов'
Require-Text 'История переходов'
Capture 'history'
& adb -s $DeviceSerial shell input keyevent 4
Tap 'Меню'
Tap 'Home'
Capture 'library'
Tap 'Downloads'
Capture 'downloads'
Back-ToReader
Tap 'Downloads / Telegram'
Capture 'telegram'
Back-ToReader
Tap 'Audio integration'
Start-Sleep -Seconds 1
$oldFont = (& adb -s $DeviceSerial shell settings get system font_scale).Trim()
$oldAuto = (& adb -s $DeviceSerial shell settings get system accelerometer_rotation).Trim()
$oldRotation = (& adb -s $DeviceSerial shell settings get system user_rotation).Trim()
try {
    & adb -s $DeviceSerial shell settings put system font_scale 1.5
    Start-Sleep -Seconds 2
    Capture 'large-font-top'
    & adb -s $DeviceSerial shell input swipe 500 1900 500 600 500
    Capture 'large-font-controls'
    Require-Text 'Resume'
    & adb -s $DeviceSerial shell settings put system accelerometer_rotation 0
    & adb -s $DeviceSerial shell settings put system user_rotation 1
    Start-Sleep -Seconds 2
    & adb -s $DeviceSerial shell input swipe 1800 750 500 200 500
    for ($attempt = 0; $attempt -lt 3 -and $null -eq (Find-Node 'Resume'); $attempt++) {
        & adb -s $DeviceSerial shell input swipe 1200 850 1200 200 500
    }
    Capture 'landscape'
    Require-Text 'Resume'
} finally {
    foreach ($pair in @(@('font_scale',$oldFont), @('accelerometer_rotation',$oldAuto), @('user_rotation',$oldRotation))) {
        if ($pair[1] -eq 'null') { & adb -s $DeviceSerial shell settings delete system $pair[0] | Out-Null }
        else { & adb -s $DeviceSerial shell settings put system $pair[0] $pair[1] }
    }
}
& adb -s $DeviceSerial shell am force-stop org.fb2player.check
& adb -s $DeviceSerial shell am start -n org.fb2player.check/.MainActivity | Out-Null
Start-Sleep -Seconds 2
Require-Text 'reader-source'
Require-Text 'Resume'
Require-Text "Сон`n5:00"
Capture 'restarted'
Tap 'Сон' -Prefix
Tap '15 мин'
Tap 'Готово'
Write-Output 'Step 6 UI smoke passed; font/orientation restored; timer returned to 15 minutes; playback paused.'
