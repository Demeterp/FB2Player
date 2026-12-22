param([string]$SourceDirectory = "$PSScriptRoot\..\prototypes\ruvoice-check\v56-pack")
$ErrorActionPreference = 'Stop'
$destination = [IO.Path]::GetFullPath("$PSScriptRoot\..\ru-runtime\src\main\assets\ru56")
New-Item -ItemType Directory -Force $destination | Out-Null
if (Test-Path -LiteralPath (Join-Path $destination 'backbone.pte')) {
    throw 'Destination contains diagnostic backbone.pte; remove that explicitly before creating a product pack.'
}
$pack = Get-Content -Raw -Encoding UTF8 (Join-Path $SourceDirectory 'pack.json') | ConvertFrom-Json
if ($pack.id -ne 'ru56') { throw 'Expected ru56 pack' }
foreach ($speaker in @{ aidar = 0; baya = 1; kseniya = 2; eugene = 3; xenia = 4 }.GetEnumerator()) {
    if ($pack.speakers.($speaker.Key) -ne $speaker.Value) { throw "Unexpected speaker ID: $($speaker.Key)" }
}
$pack.format = 3
$pack | Add-Member -Force NoteProperty runtime 'torchscript-lite'
$modules = [ordered]@{}
foreach ($name in @('tts_mel.ptl', 'backbone.ptl', 'head.ptl')) {
    $source = Get-Item -LiteralPath (Join-Path $SourceDirectory $name)
    Copy-Item -LiteralPath $source.FullName -Destination (Join-Path $destination $name) -Force
    $modules[$name] = @{ bytes = $source.Length; sha256 = (Get-FileHash -LiteralPath $source.FullName -Algorithm SHA256).Hash.ToLowerInvariant() }
}
$pack | Add-Member -Force NoteProperty modules $modules
$pack | Add-Member -Force NoteProperty licenseStatus 'Upstream README says CC BY-NC 4.0; LICENSE says CC BY-NC-SA 4.0. Distribution requires clarification; MIT not asserted.'
[IO.File]::WriteAllText((Join-Path $destination 'pack.json'), ($pack | ConvertTo-Json -Depth 6), (New-Object Text.UTF8Encoding($false)))
Write-Output "ru56 format 3: $destination (three Lite modules, no ExecuTorch)"
