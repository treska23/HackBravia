param([string]$Tv='192.168.1.2:5555',[switch]$Revocar)
$ErrorActionPreference='Stop'
$adb=Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if(!$adb -or !(Test-Path -LiteralPath $adb)){$adb=(Get-Command adb.exe -ErrorAction SilentlyContinue).Source}
if(!$adb -or !(Test-Path -LiteralPath $adb)){$adb="$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"}
if(!(Test-Path -LiteralPath $adb)){throw 'ADB no localizado.'}
if(!$Revocar){Write-Host 'Este acceso permite a HackBravia leer notificaciones y sesiones multimedia. Solo registra datos de reproduccion compatibles; no envia datos a un servidor.';if((Read-Host 'Autorizas el acceso? Pulsa S') -ne 'S'){return}}
& $adb connect $Tv
if((& $adb -s $Tv get-state | Out-String).Trim() -ne 'device'){throw 'TV desconectada.'}
$verb=if($Revocar){'disallow_listener'}else{'allow_listener'}
& $adb -s $Tv shell cmd notification $verb 'com.hackbravia.home/.PlaybackHistory' 0
if($LASTEXITCODE -ne 0){throw 'Android no ha aceptado el cambio.'}
$result=(& $adb -s $Tv shell settings --user 0 get secure enabled_notification_listeners | Out-String)
$enabled=($result -match 'com\.hackbravia\.home/(?:com\.hackbravia\.home)?\.PlaybackHistory')
if($enabled -eq [bool]$Revocar){throw 'No se ha verificado el cambio de permiso.'}
Write-Host "Acceso a sesiones autorizado: $enabled. No se ha abierto HOME ni reiniciado la TV."
