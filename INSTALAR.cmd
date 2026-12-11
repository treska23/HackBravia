@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -Command "Unblock-File -LiteralPath '.\instalar-tv.ps1'; Set-ExecutionPolicy -Scope Process RemoteSigned -Force; & '.\instalar-tv.ps1' -Tv '192.168.1.2:5555'"
pause
