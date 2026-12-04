@echo off
chcp 65001 >nul
if not exist "%~dp0client\build\install\client\lib" (
  echo Dang build ban Client standalone lan dau...
  call "%~dp0gradlew.bat" :client:installDist
  if errorlevel 1 pause & exit /b 1
)
set "JAVA_EXE=C:\Program Files\Android\Android Studio\jbr\bin\javaw.exe"
if not exist "%JAVA_EXE%" set "JAVA_EXE=javaw.exe"
start "TCP Socket Client" "%JAVA_EXE%" -cp "%~dp0client\build\install\client\lib\*" vn.quanlythuctap.client.ClientMain
