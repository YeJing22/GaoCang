@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\package-desktop.ps1"
if errorlevel 1 pause
