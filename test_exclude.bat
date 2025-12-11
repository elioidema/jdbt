@echo off
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select model_* --exclude model_a"
