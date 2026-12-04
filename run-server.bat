@echo off
chcp 65001 >nul
if not exist "%~dp0server\build\install\server\lib" (
  echo Dang build ban Server standalone lan dau...
  call "%~dp0gradlew.bat" :server:installDist
  if errorlevel 1 pause & exit /b 1
)
set "JAVA_EXE=C:\Program Files\Android\Android Studio\jbr\bin\javaw.exe"
if not exist "%JAVA_EXE%" set "JAVA_EXE=javaw.exe"
start "TCP Socket Server" "%JAVA_EXE%" -cp "%~dp0server\build\install\server\lib\*" vn.quanlythuctap.server.SocketServerMain
