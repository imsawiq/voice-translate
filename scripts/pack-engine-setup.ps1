# Packs engine-setup/ and the engine scripts into dist/voice-translate-engine-setup.zip,
# the file attached to each GitHub release for the CurseForge build. The pinned
# versions and uv hashes are taken from the Java source, so the setup always
# installs exactly what the in-game installer would.

$ErrorActionPreference = "Stop"

$Root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$EnginePackage = Join-Path $Root "src\main\java\org\sawiq\voicetranslate\engine"
$Component = Get-Content -Raw (Join-Path $EnginePackage "EngineComponent.java")
$Downloader = Get-Content -Raw (Join-Path $EnginePackage "EngineDownloader.java")

function Find-Value($Text, $Pattern, $Name) {
    $Match = [regex]::Match($Text, $Pattern)
    if (-not $Match.Success) {
        throw "Could not find $Name in the Java source; the pattern needs updating."
    }
    return $Match.Groups[1].Value
}

function Find-UvHash($Archive) {
    return Find-Value $Downloader ([regex]::Escape($Archive) + '",\s*"([0-9a-f]{64})"') "the uv hash for $Archive"
}

$Values = [ordered]@{
    "SPEECH_VERSION" = Find-Value $Component 'SPEECH\("speech", "[^"]*", "[^"]*", "([^"]+)"' "the speech engine version"
    "VOICE_VERSION" = Find-Value $Component 'VOICE\("voice", "[^"]*", "[^"]*", "([^"]+)"' "the voice engine version"
    "PYTHON_VERSION" = Find-Value $Downloader 'PYTHON_VERSION = "([^"]+)"' "the Python version"
    "PACKAGES_PUBLISHED_BEFORE" = Find-Value $Downloader 'PACKAGES_PUBLISHED_BEFORE = "([^"]+)"' "the package date cut-off"
    "UV_VERSION" = Find-Value $Downloader 'UV_VERSION = "([^"]+)"' "the uv version"
    "UV_SHA_WINDOWS_X64" = Find-UvHash "x86_64-pc-windows-msvc.zip"
    "UV_SHA_LINUX_X64" = Find-UvHash "x86_64-unknown-linux-gnu.tar.gz"
    "UV_SHA_LINUX_ARM64" = Find-UvHash "aarch64-unknown-linux-gnu.tar.gz"
    "UV_SHA_MAC_ARM64" = Find-UvHash "aarch64-apple-darwin.tar.gz"
    "UV_SHA_MAC_X64" = Find-UvHash "x86_64-apple-darwin.tar.gz"
}

$Staging = Join-Path $Root "build\engine-setup"
if (Test-Path $Staging) {
    Remove-Item -Recurse -Force $Staging
}
New-Item -ItemType Directory -Force $Staging | Out-Null

foreach ($File in Get-ChildItem (Join-Path $Root "engine-setup") -File) {
    $Text = [IO.File]::ReadAllText($File.FullName)
    foreach ($Key in $Values.Keys) {
        $Text = $Text.Replace("@$Key@", $Values[$Key])
    }
    if ($Text -match "@[A-Z0-9_]+@") {
        throw "$($File.Name) still has a placeholder: $($Matches[0])"
    }
    # bash refuses Windows line endings, and Notepad shows the readme fine either way.
    $Text = $Text -replace "`r`n", "`n"
    if ($File.Extension -in ".bat", ".ps1", ".txt") {
        $Text = $Text -replace "`n", "`r`n"
    }
    [IO.File]::WriteAllText((Join-Path $Staging $File.Name), $Text, (New-Object Text.UTF8Encoding $false))
}

$EngineFiles = Join-Path $Root "src\main\resources\voice-translate-engine"
Copy-Item $EngineFiles (Join-Path $Staging "engine") -Recurse
Get-ChildItem (Join-Path $Staging "engine") -Recurse -Directory -Filter "__pycache__" | Remove-Item -Recurse -Force

$Zip = Join-Path $Root "dist\voice-translate-engine-setup.zip"
New-Item -ItemType Directory -Force (Split-Path $Zip) | Out-Null
if (Test-Path $Zip) {
    Remove-Item $Zip
}
Compress-Archive -Path (Join-Path $Staging "*") -DestinationPath $Zip

Write-Host "Packed $Zip"
foreach ($Key in $Values.Keys) {
    Write-Host "  $Key = $($Values[$Key])"
}
