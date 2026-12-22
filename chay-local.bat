@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\chay-local.ps1" %*
pause
