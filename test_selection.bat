@echo off
echo Testing model selection: --select model_a
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select model_a"
echo.
echo.
echo Testing model selection: --select model_*
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select model_*"
echo.
echo.
echo Testing model selection: --select +model_b
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select +model_b"
echo.
echo.
echo Testing model selection: --select tag:nightly
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select tag:nightly"
echo.
echo.
echo Testing model selection: --select model_* --exclude model_a
call "%~dp0gradlew.bat" :app:run --args="run --project-dir \"%~dp0sample_project\" --select model_* --exclude model_a"
