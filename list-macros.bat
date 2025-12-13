@echo off
call "%~dp0gradlew.bat" :app:run --args="list-macros --project-dir \"%~dp0sample_project\""
