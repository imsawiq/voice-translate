@echo off
rem Adds NVIDIA's libraries to the speech engine, about 1.2 GB, so Whisper models run on the graphics card.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install.ps1" -Gpu
pause
