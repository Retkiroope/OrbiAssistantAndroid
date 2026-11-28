@echo off
rem Orbi's automatic checks (no AI calls, no microphone, your files are not touched).
cd /d "%~dp0"
python -m unittest discover -s tests
pause
