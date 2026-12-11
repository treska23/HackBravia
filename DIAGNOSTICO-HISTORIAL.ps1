param([string]$Tv = '192.168.1.2:5555')
$ErrorActionPreference = 'Stop'
$adb = Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if (-not $adb) { $adb = (Get-Command adb.exe -ErrorAction SilentlyContinue).Source }
if (-not $adb) { throw 'ADB no localizado; no se ha tocado la TV.' }
if ((& $adb -s $Tv get-state | Out-String).Trim() -ne 'device') { throw 'TV no conectada; no se ha cambiado nada.' }
Write-Host '--- Version instalada ---'
& $adb -s $Tv shell dumpsys package com.hackbravia.home | Select-String 'versionName=|versionCode='
Write-Host '--- Autorizacion del servicio (solo lectura) ---'
$list = (& $adb -s $Tv shell settings --user current get secure enabled_notification_listeners | Out-String)
Write-Host ('HackBravia autorizado: ' + ($list -match 'com\.hackbravia\.home/(?:com\.hackbravia\.home)?\.PlaybackHistory'))
Write-Host '--- Servicio ---'
& $adb -s $Tv shell dumpsys activity services com.hackbravia.home | Select-String 'PlaybackHistory|ServiceRecord|ConnectionRecord'
Write-Host '--- Sesiones: solo paquetes y estado, sin titulos ---'
& $adb -s $Tv shell dumpsys media_session | Select-String '^\s*(package=|state=PlaybackState|active=)'
Write-Host '--- Logcat: eventos de diagnostico de HackBravia ---'
& $adb -s $Tv logcat -d -s HackBraviaPlayback:I | Select-String 'Notification listener|Video session packages|without a usable video title|Media sessions unavailable|Watch Next unavailable'
Write-Host 'Fin. No se han concedido permisos, reiniciado, instalado ni abierto aplicaciones.'
