param(
    [string]$Keystore = 'C:\Dev\fb2-play-release-key.jks',
    [string]$KeyAlias = 'fb2-play-alias',
    [switch]$SkipBuild,
    [switch]$BuildOnly
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\android-env.ps1"
$projectRoot = Split-Path -Parent $PSScriptRoot
$env:ANDROID_USER_HOME = Join-Path $projectRoot '.setup\android-user'
$env:GRADLE_USER_HOME = Join-Path $projectRoot 'prototypes\ruvoice-check\gradle-cache'
$version = [regex]::Match([IO.File]::ReadAllText("$projectRoot\app\build.gradle.kts"), 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
if (-not $version) { throw 'Application versionName not found' }
$out = Join-Path $projectRoot "artifacts\release\$version"
$staging = Join-Path $projectRoot '.setup'
$signer = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\apksigner.bat'
$aligner = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\zipalign.exe'
$debugKey = Join-Path $env:ANDROID_USER_HOME 'debug.keystore'
New-Item -ItemType Directory -Force -Path $out | Out-Null
if (-not $BuildOnly) {
    if (-not (Test-Path -LiteralPath $Keystore)) { throw "Release keystore not found: $Keystore (no key is generated)" }
    if (-not (Test-Path -LiteralPath $debugKey)) { throw 'Existing debug keystore is required for the compatible APK; no replacement is generated.' }
    if (-not $env:FB2_RELEASE_STORE_PASSWORD -or -not $env:FB2_RELEASE_KEY_PASSWORD) {
        throw 'Set FB2_RELEASE_STORE_PASSWORD and FB2_RELEASE_KEY_PASSWORD in this process environment. Do not put secrets in project files.'
    }
}

if (-not $SkipBuild) {
    & "$projectRoot\gradlew.bat" -p $projectRoot :app:assembleRelease :app:testReleaseUnitTest :library:testReleaseUnitTest :app:lintRelease :library:lintRelease :ru-runtime:lintRelease --offline --no-daemon
    if ($LASTEXITCODE -ne 0) { throw 'Universal release build/checks failed' }
    Copy-Item -LiteralPath "$projectRoot\app\build\outputs\apk\release\app-release-unsigned.apk" -Destination "$staging\release-universal-unsigned.apk"
    & "$projectRoot\gradlew.bat" -p $projectRoot :app:assembleRelease '-Pfb2ReleaseAbis=arm64-v8a' --offline --no-daemon
    if ($LASTEXITCODE -ne 0) { throw 'ARM64 release build failed' }
    Copy-Item -LiteralPath "$projectRoot\app\build\outputs\apk\release\app-release-unsigned.apk" -Destination "$staging\release-arm64-unsigned.apk"
}
if ($BuildOnly) { return }

function Sign-Apk([string]$Source, [string]$Target, [string]$Store, [string]$Alias, [string]$StoreEnv, [string]$KeyEnv) {
    & $aligner -c 4 $Source | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Unsigned APK alignment failed: $Source" }
    & $signer sign --ks $Store --ks-key-alias $Alias --ks-pass "env:$StoreEnv" --key-pass "env:$KeyEnv" --v4-signing-enabled false --out $Target $Source | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "APK signing failed: $Target" }
    $cert = & $signer verify --verbose --print-certs $Target
    if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed: $Target" }
    $cert | Set-Content -Encoding UTF8 "$Target.signature.txt"
    & $aligner -c 4 $Target | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Signed APK alignment failed: $Target" }
    return ($cert | Select-String '^Signer #1 certificate SHA-256 digest:').ToString().Split(':')[-1].Trim()
}

$universal = Join-Path $out "FB2Player-$version-release-universal.apk"
$arm64 = Join-Path $out "FB2Player-$version-release-arm64.apk"
$compatible = Join-Path $out "FB2Player-$version-release-debug-compatible.apk"
$releaseCert = Sign-Apk "$staging\release-universal-unsigned.apk" $universal $Keystore $KeyAlias 'FB2_RELEASE_STORE_PASSWORD' 'FB2_RELEASE_KEY_PASSWORD'
$armCert = Sign-Apk "$staging\release-arm64-unsigned.apk" $arm64 $Keystore $KeyAlias 'FB2_RELEASE_STORE_PASSWORD' 'FB2_RELEASE_KEY_PASSWORD'
if ($releaseCert -ne $armCert) { throw 'Release APK certificates differ' }
try {
    # Standard Android debug credentials; the key file must already exist.
    $env:FB2_DEBUG_SIGN_PASSWORD = 'android'
    $debugCert = Sign-Apk "$staging\release-universal-unsigned.apk" $compatible $debugKey 'androiddebugkey' 'FB2_DEBUG_SIGN_PASSWORD' 'FB2_DEBUG_SIGN_PASSWORD'
} finally { Remove-Item Env:FB2_DEBUG_SIGN_PASSWORD -ErrorAction SilentlyContinue }
$oldApk = Join-Path $projectRoot 'app\build\outputs\apk\debug\app-debug.apk'
if (Test-Path -LiteralPath $oldApk) {
    $oldCert = & $signer verify --print-certs $oldApk
    if ($LASTEXITCODE -ne 0) { throw 'Could not verify previous debug APK' }
    $oldDigest = ($oldCert | Select-String '^Signer #1 certificate SHA-256 digest:').ToString().Split(':')[-1].Trim()
    if ($oldDigest -ne $debugCert) { throw 'Compatible APK does not match the previous debug APK certificate. Do not install.' }
}
@($universal, $arm64, $compatible) | ForEach-Object {
    $hash = (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $([IO.Path]::GetFileName($_))"
} | Set-Content -Encoding ASCII (Join-Path $out 'SHA256SUMS.txt')
& python "$PSScriptRoot\check-release-artifacts.py" | Out-Host
if ($LASTEXITCODE -ne 0) { throw 'APK payload verification failed' }
Copy-Item -LiteralPath "$projectRoot\INSTALL.md" -Destination (Join-Path $out 'INSTALL.md')
Copy-Item -LiteralPath "$projectRoot\step_7_validation.md" -Destination (Join-Path $out 'step_7_validation.md')
if (Test-Path -LiteralPath "$projectRoot\russian_voices_validation.md") {
    Copy-Item -LiteralPath "$projectRoot\russian_voices_validation.md" -Destination (Join-Path $out 'russian_voices_validation.md')
}
if (Test-Path -LiteralPath "$projectRoot\system_tts_validation.md") {
    Copy-Item -LiteralPath "$projectRoot\system_tts_validation.md" -Destination (Join-Path $out 'system_tts_validation.md')
}
Write-Host "Release artifacts verified: $out"
Write-Host "Release certificate SHA-256: $releaseCert"
Write-Host "Debug-compatible certificate SHA-256: $debugCert"
Write-Host 'No installation, data deletion, new keys or publishing performed.'
