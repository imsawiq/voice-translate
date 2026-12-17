#!/usr/bin/env bash
# Installs the Voice Translate speech engine on Linux or macOS into one folder.
# --voice installs voice copying instead, --gpu adds NVIDIA's libraries for Whisper (Linux only).
# Nothing is installed system-wide: deleting the folder removes everything.
# The versions below are filled in from the mod's source when the setup is packed.
set -euo pipefail

uv_version="@UV_VERSION@"
python_version="@PYTHON_VERSION@"

voice=false
gpu=false
for argument in "$@"; do
    case "$argument" in
        --voice) voice=true ;;
        --gpu) gpu=true ;;
        *) echo "Unknown option: $argument (use --voice or --gpu)" >&2; exit 2 ;;
    esac
done

case "$(uname -s)" in
    Darwin) root="$HOME/Library/Application Support/VoiceTranslateEngine" ;;
    Linux) root="${XDG_DATA_HOME:-$HOME/.local/share}/voice-translate-engine" ;;
    *) echo "This script is for Linux and macOS. On Windows run install-windows.bat." >&2; exit 1 ;;
esac

case "$(uname -s)-$(uname -m)" in
    Linux-x86_64) target=x86_64-unknown-linux-gnu; uv_sha256=@UV_SHA_LINUX_X64@ ;;
    Linux-aarch64 | Linux-arm64) target=aarch64-unknown-linux-gnu; uv_sha256=@UV_SHA_LINUX_ARM64@ ;;
    Darwin-arm64) target=aarch64-apple-darwin; uv_sha256=@UV_SHA_MAC_ARM64@ ;;
    Darwin-x86_64) target=x86_64-apple-darwin; uv_sha256=@UV_SHA_MAC_X64@ ;;
    *) echo "There is no engine build for $(uname -s) on $(uname -m)." >&2; exit 1 ;;
esac

if $gpu && [ "$(uname -s)" = Darwin ]; then
    echo "NVIDIA's libraries do not run on macOS; the engine works on the processor there." >&2
    exit 1
fi

engine="$root/engine"
uv="$root/uv/uv"
mkdir -p "$engine" "$root/uv"

read_marker() {
    [ -f "$root/$1" ] && sed -n "s/^$2=//p" "$root/$1" | head -n 1
}

if $voice; then
    environment=.venv-voice
    requirements=requirements-voice.txt
    # Partly from PyTorch's own index, which has no upload dates: pinned to exact versions instead.
    pins=(--index-strategy unsafe-best-match)
    marker=installed-voice.properties
    version=@VOICE_VERSION@
    packages=CPU
    # Voice copying used to be Chatterbox, gigabytes the new engine does not use.
    case "$(read_marker "$marker" version || true)" in
        1.*) echo "Removing the old Chatterbox voice engine..."; rm -rf "$engine/$environment" "$root/voice-models" ;;
    esac
else
    environment=.venv
    marker=installed.properties
    version=@SPEECH_VERSION@
    packages=$(read_marker "$marker" packages || true)
    if $gpu; then packages=CUDA; fi
    if [ "$packages" != CUDA ]; then packages=CPU; fi
    if [ "$packages" = CUDA ]; then requirements=requirements-cuda.txt; else requirements=requirements-cpu.txt; fi
    pins=(--exclude-newer "@PACKAGES_PUBLISHED_BEFORE@")
fi

if [ ! -x "$uv" ]; then
    echo "Downloading uv $uv_version, the program that fetches Python and the engine..."
    archive="$root/uv-download.tar.gz"
    curl -fL "https://github.com/astral-sh/uv/releases/download/$uv_version/uv-$target.tar.gz" -o "$archive"
    if command -v sha256sum > /dev/null; then
        actual=$(sha256sum "$archive" | cut -d ' ' -f 1)
    else
        actual=$(shasum -a 256 "$archive" | cut -d ' ' -f 1)
    fi
    if [ "$actual" != "$uv_sha256" ]; then
        rm -f "$archive"
        echo "The uv download does not match the expected hash. Nothing was installed." >&2
        exit 1
    fi
    tar -xzf "$archive" -C "$root/uv" --strip-components=1 "uv-$target/uv"
    rm -f "$archive"
fi

cp -R "$(cd "$(dirname "$0")" && pwd)/engine/." "$engine/"

export UV_CACHE_DIR="$root/cache"
export UV_PYTHON_INSTALL_DIR="$root/python"
# Never a Python installed on the computer: the engine would break the day it is updated or removed.
export UV_MANAGED_PYTHON=1
# PyTorch's wheels are over two gigabytes; uv's default 30 s read timeout is too short on slow links.
export UV_HTTP_TIMEOUT=300

cd "$engine"
echo "Setting up Python $python_version..."
"$uv" venv --python "$python_version" --allow-existing "$environment"
echo "Downloading the engine packages..."
"$uv" pip install --python "$environment/bin/python" "${pins[@]}" -r "$requirements"

printf 'version=%s\npackages=%s\n' "$version" "$packages" > "$root/$marker"

echo
echo "Done. Voice Translate finds the engine by itself; in the game its status line turns green."
