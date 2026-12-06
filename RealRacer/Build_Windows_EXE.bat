@echo off
REM ==== Real Racer : Windows EXE build ====
REM Usage: Build_Windows_EXE.bat "C:\Program Files\Epic Games\UE_5.6"
setlocal
set UE_ROOT=C:\Program Files\Epic Games\UE_5.6
if not "%~1"=="" set UE_ROOT=%~1
set PROJECT=%~dp0RealRacer.uproject
set OUT=%~dp0Dist\Windows

call "%UE_ROOT%\Engine\Build\BatchFiles\RunUAT.bat" BuildCookRun ^
  -project="%PROJECT%" -noP4 -utf8output ^
  -platform=Win64 -clientconfig=Shipping ^
  -build -cook -stage -pak -iostore -prereqs -archive -archivedirectory="%OUT%"
if errorlevel 1 (echo BUILD FAILED & exit /b 1)
echo.
echo Done: %OUT%\Windows\RealRacer.exe
endlocal
