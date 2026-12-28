@echo off
setlocal EnableExtensions

set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="

set "JAVA_HOME=C:\Users\muhammada27\Documents\SM_TOOLS\java\jdk-21"
set "MAVEN_HOME=C:\Users\muhammada27\Documents\SM_TOOLS\apache-maven-3.9.11"

if not exist "%JAVA_HOME%\bin\javac.exe" (
    echo [ERROR] javac.exe tidak ditemukan di "%JAVA_HOME%\bin\".
    exit /b 1
)
if not exist "%JAVA_HOME%\bin\jlink.exe" (
    echo [ERROR] jlink.exe tidak ditemukan di "%JAVA_HOME%\bin\".
    exit /b 1
)
if not exist "%MAVEN_HOME%\bin\mvn.cmd" (
    echo [ERROR] mvn.cmd tidak ditemukan di "%MAVEN_HOME%\bin\".
    exit /b 1
)

set "PATH=%JAVA_HOME%\bin;%MAVEN_HOME%\bin;%PATH%"

echo === Verifikasi Java dan Maven (sesi terisolasi) ===
call "%MAVEN_HOME%\bin\mvn.cmd" -v
if errorlevel 1 exit /b 1

echo.
echo === Build app.jar + custom JRE + ZIP ===
call "%MAVEN_HOME%\bin\mvn.cmd" -Dtarget.jdk.home="%JAVA_HOME%" clean package
set "BUILD_EXIT=%ERRORLEVEL%"

if %BUILD_EXIT% equ 0 (
    echo [OK] Build selesai. File ZIP siap di folder target\.
) else (
    echo [ERROR] Build gagal (exit code %BUILD_EXIT%).
)

endlocal & exit /b %BUILD_EXIT%
