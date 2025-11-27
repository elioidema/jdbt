@echo off
call "%~dp0gradlew.bat" :app:run --args="test --project-dir \"%~dp0sample_project\""
