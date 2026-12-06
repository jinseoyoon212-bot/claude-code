@echo off
REM ==== Real Racer : Android APK build ====
REM Needs Android Studio + SDK/NDK set up for Unreal (see README.md).
REM Usage: Build_Android_APK.bat "C:\Program Files\Epic Games\UE_5.6"
setlocal
set UE_ROOT=C:\Program Files\Epic Games\UE_5.6
if not "%~1"=="" set UE_ROOT=%~1
set PROJECT=%~dp0RealRacer.uproject
set OUT=%~dp0Dist\Android

call "%UE_ROOT%\Engine\Build\BatchFiles\RunUAT.bat" BuildCookRun ^
  -project="%PROJECT%" -noP4 -utf8output ^
  -platform=Android -cookflavor=ASTC -clientconfig=Shipping ^
  -build -cook -stage -pak -package -archive -archivedirectory="%OUT%"
if errorlevel 1 (echo BUILD FAILED & exit /b 1)
echo.
echo Done: look for the .apk in %OUT%\Android_ASTC
endlocal
