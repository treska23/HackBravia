param([string]$Tv = '192.168.1.2:5555', [switch]$SoloCompilar)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platform-tools\adb.exe')) } | Select-Object -First 1
if (-not $sdk) { throw 'No se encuentra el SDK de Android con ADB. No se ha modificado la TV.' }
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$adb = Join-Path $sdk 'platform-tools\adb.exe'
Write-Host "SDK: $sdk"
# The curated pack is included; do not download unreviewed artwork at install time.
$artDir = Join-Path $PSScriptRoot 'app\src\main\assets\keyart'
Add-Type -AssemblyName System.Drawing
$catalog = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot 'portadas.json') | ConvertFrom-Json
if ($catalog.Count -lt 2) { throw 'Coleccion insuficiente' }
foreach ($art in $catalog) {
    if (-not $art.approvedFullscreen -or $art.file -ne [IO.Path]::GetFileName($art.file)) { throw 'Portada no aprobada' }
    $dest = Join-Path $artDir $art.file
    if (-not (Test-Path -LiteralPath $dest -PathType Leaf)) { throw "Falta portada: $($art.file)" }
    $img = [System.Drawing.Image]::FromFile($dest)
    try {
        if ($img.Width -lt 960 -or $img.Height -lt 540 -or $img.Width*9 -ne $img.Height*16) { throw "Portada no panoramica: $($art.file)" }
    } finally { $img.Dispose() }
    if ((Get-FileHash -LiteralPath $dest -Algorithm SHA256).Hash -ne $art.sha256) { throw "Portada modificada: $($art.file)" }
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'portadas.json') -Destination (Join-Path $artDir 'catalog.json') -Force
Write-Host "Portadas panoramicas verificadas: $($catalog.Count)"
Write-Host 'Compilando HackBravia...'
& .\gradlew.bat :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw 'Compilacion fallida. No se ha modificado la TV.' }
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $apk)) { throw 'No se ha encontrado el APK compilado.' }
if ($SoloCompilar) { Write-Host $apk; return }
& $adb connect $Tv
$state = & $adb -s $Tv get-state
if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw 'TV desconectada o sin autorizar.' }
$model = & $adb -s $Tv shell getprop ro.product.model
Write-Host "Destino: $Tv ($model)"
if ((Read-Host 'Pulsa S para instalar la actualizacion') -ne 'S') { return }
& $adb -s $Tv install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'Instalacion fallida; revisar firma y ADB.' }
Write-Host 'Actualizacion instalada. No se ha abierto HOME ni reiniciado la TV.'


