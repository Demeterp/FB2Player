param([switch]$Connected, [switch]$Offline, [string]$DeviceSerial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$projectRoot = Split-Path -Parent $PSScriptRoot
$env:ANDROID_USER_HOME = Join-Path $projectRoot '.setup\android-user'
$env:GRADLE_USER_HOME = Join-Path $projectRoot 'prototypes\ruvoice-check\gradle-cache'
$tasks = @(':library:testDebugUnitTest', ':app:testDebugUnitTest', ':library:assembleDebug', ':app:assembleDebug', ':library:lintDebug', ':app:lintDebug', ':ru-runtime:lintDebug', '--no-daemon')
if ($Connected) { $tasks += @(':library:assembleDebugAndroidTest', ':app:assembleDebugAndroidTest') }
if ($Offline) { $tasks += '--offline' }
& "$projectRoot\gradlew.bat" -p $projectRoot @tasks
if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
if ($Connected) {
    & adb -s $DeviceSerial install -r "$projectRoot\library\build\outputs\apk\androidTest\debug\library-debug-androidTest.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Test APK installation failed' }
    $result = & adb -s $DeviceSerial shell am instrument -w org.fb2player.library.test/androidx.test.runner.AndroidJUnitRunner
    $result | Tee-Object -FilePath "$projectRoot\library\build\reports\android-smoke.txt"
    if ($LASTEXITCODE -ne 0 -or ($result -join "`n") -notmatch 'OK \(\d+ tests?\)') { throw 'Android instrumentation failed' }
    & adb -s $DeviceSerial install -r "$projectRoot\app\build\outputs\apk\debug\app-debug.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Player APK installation failed' }
    & adb -s $DeviceSerial install -r "$projectRoot\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Player test APK installation failed' }
    $audioResult = & adb -s $DeviceSerial shell am instrument -w org.fb2player.check.test/androidx.test.runner.AndroidJUnitRunner
    $audioResult | Tee-Object -FilePath "$projectRoot\app\build\reports\android-audio.txt"
    if ($LASTEXITCODE -ne 0 -or ($audioResult -join "`n") -notmatch 'OK \(\d+ tests?\)') { throw 'Audio instrumentation failed (requires installed offline EN voice)' }
}
