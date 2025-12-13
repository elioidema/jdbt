@echo off
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --visualize-dag --log-sql --list-macros"
