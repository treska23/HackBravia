param([string]$Tv='192.168.1.2:5555',[string]$Disk='D:\')
$ErrorActionPreference='Stop'
$adb=Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if(!$adb){$adb=(Get-Command adb.exe -ErrorAction SilentlyContinue).Source}
if(!$adb){$adb=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'}
if(!(Test-Path -LiteralPath $adb)){throw 'No se ha localizado ADB'}
& $adb connect $Tv
Write-Host '--- DFlix instalado (no Netflix) ---'
& $adb -s $Tv shell dumpsys package es.local.netflix.tv | Select-String 'versionName=|versionCode=|HackBraviaProvider|es.local.netflix.tv.hackbravia'
Write-Host '--- Candidatos de codigo DFlix en disco D (solo lectura) ---'
$directories=New-Object 'System.Collections.Generic.Stack[string]';$directories.Push($Disk)
$skip=@('.git','.gradle','.idea','build','obj','bin','toolchain','node_modules','Android','Windows','$RECYCLE.BIN','System Volume Information')
while($directories.Count -gt 0){
 $dir=$directories.Pop()
 try {
  $files=Get-ChildItem -LiteralPath $dir -File -Filter 'build.gradle*' -ErrorAction Stop
  foreach($file in $files){
    $text=Get-Content -LiteralPath $file.FullName -Raw -ErrorAction Stop
    if($text -match 'es\.local\.netflix\.tv' -and (Test-Path -LiteralPath (Join-Path $dir 'src\main\java\es\local\netflix\tv\MainActivity.java'))){
       Write-Host $file.FullName -ForegroundColor Cyan
       $text -split "`n" | Select-String 'versionCode|versionName'
    }
  }
  Get-ChildItem -LiteralPath $dir -Directory -ErrorAction Stop | Where-Object {$_.Name -notin $skip -and -not ($_.Attributes -band [IO.FileAttributes]::ReparsePoint)} | ForEach-Object {$directories.Push($_.FullName)}
 } catch { }
}
Write-Host 'Fin. No se ha modificado la TV ni el codigo de DFlix.'
