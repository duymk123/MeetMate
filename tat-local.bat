@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\tat-local.ps1" %*
pause
