@echo off
REM Between The Lines - Windows wrapper.
REM Usage: run.bat <command> [options]     e.g.  run.bat check-config
REM Builds target\btl.jar the first time (or after "run.bat rebuild"), then runs it.

setlocal
cd /d "%~dp0"

REM Find Java 17 or newer, even when an older Java (often Java 8) comes first on PATH.
call :findjava
if errorlevel 1 exit /b 1

if /I "%~1"=="rebuild" (
    call mvnw.cmd -q -B package
    if errorlevel 1 exit /b 1
    echo Rebuilt target\btl.jar
    exit /b 0
)

if not exist "target\btl.jar" (
    echo Building target\btl.jar for the first time. This downloads Maven and takes a few minutes...
    call mvnw.cmd -q -B package
    if errorlevel 1 exit /b 1
)

REM -Dfile.encoding=UTF-8 makes Java treat all text as UTF-8, never the Windows code page.
java -Dfile.encoding=UTF-8 -jar "target\btl.jar" %*
exit /b %errorlevel%


REM ---------------------------------------------------------------------------
REM Sets PATH and JAVA_HOME to a Java 17+ install. Looks at, in order: the java
REM on PATH, JAVA_HOME, then the usual install folders. Changes nothing outside
REM this window.
:findjava
call :javamajor java
if %JMAJOR% GEQ 17 exit /b 0
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" (
    call :javamajor "%JAVA_HOME%\bin\java.exe"
    call :usejava "%JAVA_HOME%"
    if not errorlevel 1 exit /b 0
)
for %%R in ("%LOCALAPPDATA%\Programs\Eclipse Adoptium" "%ProgramFiles%\Eclipse Adoptium" "%ProgramFiles%\Java" "%ProgramFiles%\Microsoft" "%ProgramFiles%\Zulu" "%ProgramFiles%\Amazon Corretto" "%ProgramFiles%\BellSoft") do (
    for /d %%D in ("%%~R\jdk*") do (
        if exist "%%~D\bin\java.exe" (
            call :javamajor "%%~D\bin\java.exe"
            call :usejava "%%~D"
            if not errorlevel 1 exit /b 0
        )
    )
)
echo.
echo Java 17 or newer was not found. Install Eclipse Temurin 21 from https://adoptium.net/
echo (tick "Set JAVA_HOME" and "Add to PATH"), then open a new Command Prompt and try again.
exit /b 1

REM Uses the Java folder in %1 if the last :javamajor call found 17 or newer.
:usejava
if %JMAJOR% LSS 17 exit /b 1
set "JAVA_HOME=%~1"
set "PATH=%~1\bin;%PATH%"
echo Using Java %JMAJOR% from %~1
exit /b 0

REM Puts the major version of the java at %1 into JMAJOR (0 if it does not run).
:javamajor
set "JMAJOR=0"
set "JV="
for /f "tokens=3" %%V in ('call "%~1" -version 2^>^&1 ^| findstr /i /c:" version "') do if not defined JV set "JV=%%~V"
if not defined JV exit /b 0
for /f "tokens=1,2 delims=.-+_" %%A in ("%JV%") do (
    if "%%A"=="1" (set "JMAJOR=%%B") else (set "JMAJOR=%%A")
)
exit /b 0
