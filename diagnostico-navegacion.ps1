param([string]$Tv='192.168.1.2:5555',[switch]$Probar)
$ErrorActionPreference='Stop'
$adb = Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path
if (!$adb) { $adb = @("$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",'D:\Sony Streaming Local\toolchain\android-sdk\platform-tools\adb.exe') | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1 }
if (!$adb) { $adb=(Get-Command adb.exe -ErrorAction SilentlyContinue).Source }
if (!$adb -or !(Test-Path -LiteralPath $adb)) { throw 'No se encuentra ADB.' }
& $adb connect $Tv
if ((& $adb -s $Tv get-state | Out-String).Trim() -ne 'device') { throw 'TV no disponible.' }
$report = Join-Path $PSScriptRoot 'diagnostico-navegacion.txt'
function Add-Report([string]$section,[object[]]$data) {
    "`r`n--- $section ---" | Add-Content -LiteralPath $report -Encoding UTF8
    $data | Add-Content -LiteralPath $report -Encoding UTF8
}
"HackBravia: diagnostico local $(Get-Date -Format o)" | Set-Content -LiteralPath $report -Encoding UTF8
Add-Report 'Version instalada' @(& $adb -s $Tv shell dumpsys package com.hackbravia.home | Select-String 'versionCode=|versionName=' | ForEach-Object {$_.Line})
function Resumed { @(& $adb -s $Tv shell dumpsys activity activities | Select-String 'mResumedActivity|topResumedActivity' | ForEach-Object {$_.Line}) }
Add-Report 'Actividad activa' @(Resumed)
Add-Report 'Errores Android anteriores (local; revisar datos personales antes de compartir)' @(& $adb -s $Tv logcat -b crash -d -t 300)
if ($Probar) {
    if ((Read-Host 'Solo cuando no estes viendo nada: pulsa S para abrir HackBravia y probar las flechas') -eq 'S') {
        & $adb -s $Tv shell am start -n com.hackbravia.home/.HomeActivity
        Start-Sleep -Seconds 2
        $initial = Resumed
        if (($initial | Out-String) -notmatch 'com\.hackbravia\.home/[^\s}]+') { throw "HackBravia no esta en primer plano. Consulta $report" }
        $ok = 0
        foreach ($key in (@(20)*32 + @(22)*10 + @(19)*32 + @(20)*32 + @(19)*32)) {
            & $adb -s $Tv shell input keyevent $key
            if ($LASTEXITCODE -ne 0) { throw 'No se pudo enviar la tecla.' }
            Start-Sleep -Milliseconds 250
            $resumed=Resumed
            Add-Report "DPAD $key" $resumed
            if (($resumed | Out-String) -notmatch 'com\.hackbravia\.home/[^\s}]+') { Add-Report 'Errores tras salida' @(& $adb -s $Tv logcat -b crash -d -t 300); throw "La navegacion salio de HackBravia. Informe: $report" }
            $ok++
        }
        Add-Report 'Resultado' @("$ok pulsaciones mantuvieron HackBravia en primer plano. No verifica el foco visual, ni clicks, ni un mando fisico.")
        Write-Host "$ok pulsaciones mantuvieron HackBravia en primer plano." -ForegroundColor Green
    }
}
Write-Host "Informe local: $report"
