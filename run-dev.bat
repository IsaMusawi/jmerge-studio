@echo off
setlocal
cd /d "%~dp0"
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="

if not exist "target\app.jar" (
    echo [ERROR] target\app.jar belum ada. Jalankan build.bat dulu.
    pause
    exit /b 1
)

target\jre\bin\java.exe -Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8 -jar target\app.jar %*
if errorlevel 1 pause
endlocal
