@echo off
rem Builds the debug APK, installs it on the USB-connected phone and starts the app.
setlocal
set "JAVA_HOME=%LOCALAPPDATA%\Programs\Temurin-21"
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
cd /d "%~dp0"

"%ADB%" get-state >nul 2>&1 || (echo No device connected - plug in the phone and allow USB debugging. & pause & exit /b 1)

call gradlew.bat :app:installDebug || (echo Build/install failed. & pause & exit /b 1)
"%ADB%" shell am start -n com.subspace.stickercreator/.MainActivity
