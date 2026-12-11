@echo off
cd /d "%~dp0"
python sincronizar-cuentas.py --refresh
pause
