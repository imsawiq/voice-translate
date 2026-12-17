@echo off
rem Installs voice copying, about 450 MB more. The window stays open at the end so the result can be read.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install.ps1" -Voice
pause
