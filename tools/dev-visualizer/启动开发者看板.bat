@echo off
setlocal
cd /d "%~dp0..\.."
echo [TPRT Developer Atlas] Starting local modpack visualizer server...
set PYTHON_CMD=
python -c "import sys" >nul 2>nul && set PYTHON_CMD=python
if not defined PYTHON_CMD (py -3 -c "import sys" >nul 2>nul && set PYTHON_CMD=py -3)
if not defined PYTHON_CMD (
    echo [WARN] Python was not found. Opening offline index.html in browser mode...
    start "" "%~dp0index.html"
    pause
    exit /b 0
)
%PYTHON_CMD% -u tools\dev-visualizer\server.py %*
if errorlevel 1 (
    echo [ERROR] Server exited unexpectedly.
    pause
)
