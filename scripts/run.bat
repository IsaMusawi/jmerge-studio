@echo off
setlocal EnableExtensions
cd /d "%~dp0"

set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="

if not exist "%~dp0app.jar" (
    echo [ERROR] app.jar tidak ditemukan di "%~dp0".
    pause
    exit /b 1
)

set "JAVA_BIN=javaw"
set "JAVA_CLI=java"

if exist "%~dp0jre\bin\javaw.exe" (
    set "JAVA_BIN=%~dp0jre\bin\javaw.exe"
    set "JAVA_CLI=%~dp0jre\bin\java.exe"
) else (
    where javaw >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Java 21 LTS tidak ditemukan. Pastikan folder jre\ ada di samping run.bat.
        pause
        exit /b 1
    )
)

for /f "tokens=3" %%g in ('"%JAVA_CLI%" -version 2^>^&1 ^| findstr /i version') do set "JVER=%%~g"
for /f "delims=." %%m in ("%JVER%") do set "JMAJOR=%%m"
if not defined JMAJOR (
    echo [ERROR] Gagal membaca versi Java dari "%JAVA_CLI%".
    pause
    exit /b 1
)
if %JMAJOR% LSS 21 (
    echo [ERROR] Terdeteksi Java %JVER%. Dibutuhkan Java 21 LTS atau lebih baru.
    pause
    exit /b 1
)

set "JVM_OPTS=-Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8"
start "" "%JAVA_BIN%" %JVM_OPTS% -jar "%~dp0app.jar" %*
exit /b 0
