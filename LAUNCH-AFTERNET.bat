@echo off
title AFTERNET Local Emergency Station
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\launch-station.ps1" %*
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [AFTERNET] Launcher exited with error code %ERRORLEVEL%.
    pause
)
