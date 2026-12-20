@echo off
REM Between The Lines - Windows wrapper.
REM Usage: run.bat <command> [options]     e.g.  run.bat check-config
REM Builds target\btl.jar the first time (or after "run.bat rebuild"), then runs it.

setlocal
cd /d "%~dp0"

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
