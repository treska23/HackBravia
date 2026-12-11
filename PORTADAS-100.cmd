@echo off
cd /d "%~dp0"
setlocal
where py >nul 2>nul
if errorlevel 1 (set "PY=python") else (set "PY=py -3")
%PY% -c "import PIL" >nul 2>nul
if errorlevel 1 (
  echo Se necesita Pillow en el PC para comprobar y recortar las imagenes. No se instalara nada en la TV.
  choice /C SN /N /M "Instalar Pillow en el Python del PC? [S/N] "
  if errorlevel 2 exit /b 2
  %PY% -m pip install --user Pillow
  if errorlevel 1 exit /b 2
)
%PY% portadas100.py
if errorlevel 1 echo No se ha completado el objetivo. Consulta el registro de la consola.
pause
