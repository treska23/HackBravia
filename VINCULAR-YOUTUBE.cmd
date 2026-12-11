@echo off
cd /d "%~dp0"
python -B sincronizar-cuentas.py --link --service youtube
pause
