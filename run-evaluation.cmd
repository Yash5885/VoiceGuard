@echo off
setlocal
cd /d "%~dp0"
if "%~1"=="--rebuild" goto rebuild
if not "%~1"=="" goto usage
docker compose -f compose.release.yaml up --build -d app
if errorlevel 1 exit /b %errorlevel%
goto evaluate
:rebuild
docker compose -f compose.release.yaml build --no-cache app
if errorlevel 1 exit /b %errorlevel%
docker compose -f compose.release.yaml up --no-build -d app
if errorlevel 1 exit /b %errorlevel%
:evaluate
docker compose -f compose.release.yaml run --rm evaluation
exit /b %errorlevel%
:usage
echo Usage: run-evaluation.cmd [--rebuild] 1>&2
exit /b 2
