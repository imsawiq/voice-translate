@echo off
rem Installs the speech engine. The window stays open at the end so the result can be read.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install.ps1"
pause
