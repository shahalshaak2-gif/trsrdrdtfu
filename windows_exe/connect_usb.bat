@echo off
title ETS2 USB Cable Bridge (ADB Reverse)
echo Connecting Android phone over USB Cable (Zero-Lag)...
set ADB=adb
where adb >nul 2>&1
if errorlevel 1 (
    if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" (
        set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
    ) else (
        echo [ERROR] adb.exe not found! Install Android Platform-Tools or Android Studio.
        pause
        exit /b 1
    )
)
"%ADB%" devices
"%ADB%" reverse tcp:8767 tcp:8767
"%ADB%" reverse tcp:8765 tcp:8765
echo.
echo [READY] Now tap "Connect -> USB Cable (Zero-Lag)" in your ETS2 Android app!
pause
