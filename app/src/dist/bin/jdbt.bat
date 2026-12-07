@echo off
setlocal

set SCRIPT_DIR=%~dp0
set APP_HOME=%SCRIPT_DIR%..
set JDBT_JAR=%APP_HOME%\lib\jdbt-2.0.0.jar

if not exist "%JDBT_JAR%" (
    echo Error: JDBT JAR not found at %JDBT_JAR%
    exit /b 1
)

if "%JDBT_OPTS%"=="" set JDBT_OPTS=-Xmx512m
java %JDBT_OPTS% -jar "%JDBT_JAR%" %*
