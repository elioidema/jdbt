@echo off
@rem JDBT Launch Script for Windows

setlocal

@rem Determine the script directory
set SCRIPT_DIR=%~dp0
set APP_HOME=%SCRIPT_DIR%..

@rem Set the JAR path
set JDBT_JAR=%APP_HOME%\lib\jdbt-1.0.0.jar

@rem Check if JAR exists
if not exist "%JDBT_JAR%" (
    echo Error: JDBT JAR not found at %JDBT_JAR%
    exit /b 1
)

@rem Set Java options
if "%JDBT_OPTS%"=="" set JDBT_OPTS=-Xmx512m

@rem Execute JDBT
java %JDBT_OPTS% -jar "%JDBT_JAR%" %*
