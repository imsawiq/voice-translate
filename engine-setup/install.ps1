# Installs the Voice Translate speech engine into %LOCALAPPDATA%\VoiceTranslateEngine.
# -Voice installs voice copying instead, -Gpu adds NVIDIA's libraries for Whisper.
# Nothing is installed system-wide: deleting that folder removes everything.
# The versions below are filled in from the mod's source when the setup is packed.
param(
    [switch] $Voice,
    [switch] $Gpu
)

$ErrorActionPreference = "Stop"
# Invoke-WebRequest is many times slower while it draws its progress bar.
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$UvVersion = "@UV_VERSION@"
$UvSha256 = "@UV_SHA_WINDOWS_X64@"
$PythonVersion = "@PYTHON_VERSION@"

$Root = Join-Path $env:LOCALAPPDATA "VoiceTranslateEngine"
$Engine = Join-Path $Root "engine"
$Uv = Join-Path $Root "uv\uv.exe"

function Read-Marker($Name, $Key) {
    $Path = Join-Path $Root $Name
    if (-not (Test-Path $Path)) {
        return $null
    }
    $Line = Get-Content $Path | Where-Object { $_ -like "$Key=*" } | Select-Object -First 1
    if ($Line) { return $Line.Substring($Key.Length + 1) }
    return $null
}

if ($Voice) {
    $Environment = ".venv-voice"
    $Requirements = "requirements-voice.txt"
    # Partly from PyTorch's own index, which has no upload dates: pinned to exact versions instead.
    $Pins = @("--index-strategy", "unsafe-best-match")
    $Marker = "installed-voice.properties"
    $Version = "@VOICE_VERSION@"
    $Packages = "CPU"
    # Voice copying used to be Chatterbox, gigabytes the new engine does not use.
    $Installed = Read-Marker $Marker "version"
    if ($Installed -and $Installed.StartsWith("1.")) {
        Write-Host "Removing the old Chatterbox voice engine..."
        Remove-Item -Recurse -Force -ErrorAction SilentlyContinue (Join-Path $Engine $Environment), (Join-Path $Root "voice-models")
    }
} else {
    $Environment = ".venv"
    $Marker = "installed.properties"
    $Version = "@SPEECH_VERSION@"
    $Packages = Read-Marker $Marker "packages"
    if ($Gpu) { $Packages = "CUDA" }
    if ($Packages -ne "CUDA") { $Packages = "CPU" }
    $Requirements = if ($Packages -eq "CUDA") { "requirements-cuda.txt" } else { "requirements-cpu.txt" }
    $Pins = @("--exclude-newer", "@PACKAGES_PUBLISHED_BEFORE@")
}

New-Item -ItemType Directory -Force $Root, $Engine, (Split-Path $Uv) | Out-Null

if (-not (Test-Path $Uv)) {
    Write-Host "Downloading uv $UvVersion, the program that fetches Python and the engine..."
    $Archive = Join-Path $Root "uv-download.zip"
    $Unpacked = Join-Path $Root "uv-unpacked"
    Invoke-WebRequest -UseBasicParsing -OutFile $Archive `
        "https://github.com/astral-sh/uv/releases/download/$UvVersion/uv-x86_64-pc-windows-msvc.zip"
    if ((Get-FileHash $Archive -Algorithm SHA256).Hash -ne $UvSha256) {
        Remove-Item $Archive
        throw "The uv download does not match the expected hash. Nothing was installed."
    }
    Expand-Archive $Archive -DestinationPath $Unpacked -Force
    Copy-Item (Get-ChildItem $Unpacked -Recurse -Filter "uv.exe" | Select-Object -First 1).FullName $Uv
    Remove-Item -Recurse -Force $Archive, $Unpacked
}

Copy-Item (Join-Path $PSScriptRoot "engine\*") $Engine -Recurse -Force

$env:UV_CACHE_DIR = Join-Path $Root "cache"
$env:UV_PYTHON_INSTALL_DIR = Join-Path $Root "python"
# Never a Python installed on the computer: the engine would break the day it is updated or removed.
$env:UV_MANAGED_PYTHON = "1"
# PyTorch's wheels are over two gigabytes; uv's default 30 s read timeout is too short on slow links.
$env:UV_HTTP_TIMEOUT = "300"

Push-Location $Engine
try {
    Write-Host "Setting up Python $PythonVersion..."
    & $Uv venv --python $PythonVersion --allow-existing $Environment
    if ($LASTEXITCODE -ne 0) { throw "Setting up Python failed (uv exit $LASTEXITCODE)." }

    Write-Host "Downloading the engine packages..."
    & $Uv pip install --python (Join-Path $Environment "Scripts\python.exe") @Pins -r $Requirements
    if ($LASTEXITCODE -ne 0) { throw "Installing the packages failed (uv exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}

Set-Content -Encoding ASCII (Join-Path $Root $Marker) "version=$Version", "packages=$Packages"

Write-Host ""
Write-Host "Done. Voice Translate finds the engine by itself; in the game its status line turns green."
