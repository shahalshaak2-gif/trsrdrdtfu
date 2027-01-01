@echo off
title Build WinController ETS2 (.exe)
echo ====================================================
echo   Building WinController_ETS2.exe (Standalone)
echo ====================================================
python --version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Python 3.9+ not found. Download from https://python.org
    pause
    exit /b 1
)

python -m pip install --upgrade pyinstaller
python -m PyInstaller --noconfirm --onefile --windowed --icon=app_icon.ico --name WinController_ETS2 win_controller_ets2.py

if exist "dist\WinController_ETS2.exe" (
    echo.
    echo [SUCCESS] Built: dist\WinController_ETS2.exe
    explorer dist
) else (
    echo [ERROR] Build failed.
)
pause
