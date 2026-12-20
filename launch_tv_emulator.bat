@echo off
title WitcherTV - Launch Android TV Emulator
set "ANDROID_SDK_ROOT=C:\Android\Sdk"
set "ANDROID_HOME=C:\Android\Sdk"
set "PATH=%ANDROID_SDK_ROOT%\emulator;%ANDROID_SDK_ROOT%\platform-tools;%PATH%"

echo Starting Android TV Emulator (GharTV_Emulator) for WitcherTV...
echo Controls:
echo   Arrow Keys = Remote D-Pad (Up/Down/Left/Right)
echo   Enter      = Remote OK / Select
echo   Escape     = Remote Back
echo   0-9        = Direct Channel Number
echo   + / -      = Volume Up / Down (emulator starts at 20%% by default!)
echo.
emulator -avd GharTV_Emulator -gpu auto -no-snapshot-load
pause
