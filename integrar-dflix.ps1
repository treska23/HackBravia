param([string]$DFlixRoot='', [string]$Tv='192.168.1.2:5555',[switch]$Instalar)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
function Is-Project([string]$path){if(!$path){return $false};return ((Test-Path -LiteralPath (Join-Path $path 'tv\app\src\main\java\es\local\netflix\tv\MainActivity.java')) -or (Test-Path -LiteralPath (Join-Path $path 'app\src\main\java\es\local\netflix\tv\MainActivity.java')))}
if(!$DFlixRoot){
 $candidates=@('D:\Sony Streaming Local','D:\OneDrive\Documentos\ChatGPT\Netflix-Torrent-Local','D:\OneDrive\Documentos\ChatGPT\NetFlix Local',"$env:USERPROFILE\source\repos\Netflix-Torrent-Local","$env:USERPROFILE\Documents\GitHub\Netflix-Torrent-Local") | Where-Object {Is-Project $_} | Select-Object -Unique
 if(@($candidates).Count -eq 1){$DFlixRoot=@($candidates)[0]}
 else {
  Write-Host 'Selecciona la carpeta del codigo ACTUAL de DFlix (no el APK ni el catalogo).'
  Add-Type -AssemblyName System.Windows.Forms
  $dialog=New-Object System.Windows.Forms.FolderBrowserDialog
  $dialog.Description='Selecciona el proyecto actual de DFlix TV (contiene tv/app o app)'
  if(Test-Path 'D:\Sony Streaming Local'){$dialog.SelectedPath='D:\Sony Streaming Local'}
  if($dialog.ShowDialog() -ne [System.Windows.Forms.DialogResult]::OK){throw 'Cancelado. No se ha tocado la TV.'}
  $DFlixRoot=$dialog.SelectedPath
 }
}
if(!(Is-Project $DFlixRoot)){throw 'La carpeta elegida no contiene el codigo fuente de DFlix TV.'}
Write-Host "Proyecto DFlix: $DFlixRoot"
# Verify the installed DFlix and source versions BEFORE writing or compiling any DFlix files.
$dfGradle=Join-Path $DFlixRoot 'app\build.gradle'
if(Test-Path -LiteralPath (Join-Path $DFlixRoot 'tv\app\build.gradle')){$dfGradle=Join-Path $DFlixRoot 'tv\app\build.gradle'}
$dfText=[IO.File]::ReadAllText($dfGradle)
if($dfText -notmatch 'versionCode\s+(\d+)'){throw 'No se reconoce la version fuente de DFlix. No se ha editado nada.'}
$sourceVersion=[long]$Matches[1]
$adbCheck=Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if(!$adbCheck){$adbCheck=(Get-Command adb.exe -ErrorAction SilentlyContinue).Source}
if(!$adbCheck){$adbCheck=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'}
if(!(Test-Path -LiteralPath $adbCheck)){throw 'No se puede comprobar la version instalada: falta ADB. No se ha editado DFlix.'}
& $adbCheck connect $Tv
if((& $adbCheck -s $Tv get-state | Out-String).Trim() -ne 'device'){throw 'TV sin conexion: no se ha editado DFlix.'}
$installedDump=(& $adbCheck -s $Tv shell dumpsys package es.local.netflix.tv | Out-String)
if($installedDump -notmatch 'versionCode=(\d+)'){throw 'No se ha podido confirmar la version de DFlix instalada. No se ha editado nada.'}
$installedVersion=[long]$Matches[1]
Write-Host "DFlix instalado: $installedVersion / fuente elegida: $sourceVersion"
if($sourceVersion -lt $installedVersion){throw 'La fuente de DFlix es anterior a la TV. Ejecuta COMPROBAR-DFLIX.cmd y selecciona el codigo actualizado. No se ha editado ni compilado nada.'}

# Compile both apps before any attempt to update the television.
& (Join-Path $PSScriptRoot 'instalar-tv.ps1') -SoloCompilar
& (Join-Path $PSScriptRoot 'dflix-bridge\Apply-DFLix.ps1') -DFlixRoot $DFlixRoot -Compile
$hb=Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
$df=Join-Path $PSScriptRoot 'dflix-bridge\DFlixTV.apk'
if(!(Test-Path -LiteralPath $hb) -or !(Test-Path -LiteralPath $df)){throw 'Faltan APK. No se ha tocado la TV.'}
Write-Host 'Los dos APK estan preparados.' -ForegroundColor Green
if(!$Instalar){return}
if((Read-Host 'Cuando hayas terminado de ver la TV, pulsa S para actualizar HackBravia y DFlix (sin reiniciar ni abrir HOME)') -ne 'S'){return}
$adb=Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if(!$adb -or !(Test-Path -LiteralPath $adb)){$adb=Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'}
if(!(Test-Path -LiteralPath $adb)){throw 'ADB no localizado.'}
& $adb connect $Tv
if((& $adb -s $Tv get-state | Out-String).Trim() -ne 'device'){throw 'TV desconectada.'}
# Do not install a second QA app or downgrade the existing DFlix release.
if((& $adb -s $Tv shell pm path es.local.netflix.tv | Out-String) -notmatch 'package:'){throw 'DFlix de produccion no instalado. No se ha actualizado nada.'}
# Check the package and version of the new APKs with Android SDK's aapt.
$aapt=Get-ChildItem (Join-Path $env:ANDROID_HOME 'build-tools') -Filter aapt.exe -Recurse -File -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
if(!$aapt){throw 'No se encuentra aapt para verificar los APK.'}
function Check-Apk([string]$apk,[string]$package){
 $badging=(& $aapt dump badging $apk | Out-String)
 if($LASTEXITCODE -ne 0 -or $badging -notmatch "package: name='$([regex]::Escape($package))' versionCode='(\d+)'"){throw "APK incorrecto: $package"}
 $new=[long]$Matches[1];$installed=(& $adb -s $Tv shell dumpsys package $package | Out-String)
 if($installed -match 'versionCode=(\d+)' -and $new -lt [long]$Matches[1]){throw "El APK de $package es anterior al instalado. No se hara downgrade."}
}
Check-Apk $df 'es.local.netflix.tv';Check-Apk $hb 'com.hackbravia.home'
& $adb -s $Tv install -r $df
if($LASTEXITCODE -ne 0){throw 'DFlix no se ha actualizado. No se desinstalara ni cambiara su firma.'}
& $adb -s $Tv install -r $hb
if($LASTEXITCODE -ne 0){throw 'DFlix actualizado, HackBravia no. Revisa el error; no se ha reiniciado la TV.'}
Write-Host 'Ambas aplicaciones actualizadas. Abre HackBravia cuando quieras y elige Compartir catalogo DFlix en Ajustes.' -ForegroundColor Green
