@echo off
title WitcherTV - Install on Mi TV 4A
set "ANDROID_SDK_ROOT=C:\Android\Sdk"
set "PATH=%ANDROID_SDK_ROOT%\platform-tools;%PATH%"

set "APK_PATH=%~dp0WitcherTV.apk"
if not exist "%APK_PATH%" (
    set "APK_PATH=%~dp0app\build\outputs\apk\release\WitcherTV.apk"
)
if not exist "%APK_PATH%" (
    set "APK_PATH=%~dp0app\build\outputs\apk\debug\app-debug.apk"
)
if not exist "%APK_PATH%" (
    echo ERROR: WitcherTV.apk not found!
    echo Please build the app first.
    pause
    exit /b 1
)

echo ==============================================
echo   WitcherTV - Install on Real Mi TV 4A
echo ==============================================
echo.
echo Make sure on your Mi TV 4A:
echo   1. Settings -^> Device Preferences -^> About -^> click Build 7 times
echo   2. Settings -^> Device Preferences -^> Developer Options -^> enable ADB Debugging
echo   3. TV and this PC are on the SAME Wi-Fi network
echo.
set /p TV_IP=Enter your Mi TV 4A IP address (e.g. 192.168.1.45): 

echo Connecting to %TV_IP%:5555...
adb connect %TV_IP%:5555
echo.
echo Installing WitcherTV APK...
adb -s %TV_IP%:5555 install -r "%APK_PATH%"
echo.
echo Done! Look for "WitcherTV" in your Mi TV Apps row.
pause
