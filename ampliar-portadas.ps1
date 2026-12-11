$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
Add-Type -AssemblyName System.Drawing
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$dir = Join-Path $PSScriptRoot 'app\src\main\assets\keyart'
$catalogPath = Join-Path $PSScriptRoot 'portadas.json'
$catalog = @(Get-Content -Raw -Encoding UTF8 $catalogPath | ConvertFrom-Json)
$candidates = @(Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot 'portadas-candidatas.json') | ConvertFrom-Json)
$added = 0
foreach ($entry in $candidates) {
    if ($entry.id -notmatch '^[a-z0-9_]+$' -or ([uri]$entry.url).Scheme -ne 'https') { continue }
    $name = 'extra_' + $entry.id + '.jpg'
    if ($catalog.file -contains $name) { continue }
    $temp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString() + '.img')
    $dest = Join-Path $dir $name
    $pending = $dest + '.download'
    $img = $null; $bmp = $null; $g = $null
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $entry.url -OutFile $temp -TimeoutSec 20 -UserAgent 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) HackBravia personal artwork'
        if ((Get-Item -LiteralPath $temp).Length -gt 16MB) { throw 'Archivo demasiado grande' }
        $img = [Drawing.Image]::FromFile($temp)
        $ratio = $img.Width / $img.Height
        if ($ratio -lt 1.4 -or $ratio -gt 2.15 -or $img.Width -gt 10000 -or $img.Height -gt 10000) { throw "Formato no panoramico: $($img.Width)x$($img.Height)" }
        $k = [int][Math]::Floor([Math]::Min($img.Width/16.0,$img.Height/9.0))
        if ($k -lt 80) { throw "Resolucion insuficiente: $($img.Width)x$($img.Height)" }
        $cw = 16*$k; $ch = 9*$k
        $x = [int][Math]::Floor(($img.Width-$cw)/2); $y = [int][Math]::Floor(($img.Height-$ch)/2)
        $kOut = [Math]::Min(120,$k); $w = 16*$kOut; $h = 9*$kOut
        $bmp = New-Object Drawing.Bitmap($w,$h)
        $g = [Drawing.Graphics]::FromImage($bmp)
        $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $g.DrawImage($img, (New-Object Drawing.Rectangle(0,0,$w,$h)), (New-Object Drawing.Rectangle($x,$y,$cw,$ch)), [Drawing.GraphicsUnit]::Pixel)
        $codec = [Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object MimeType -eq 'image/jpeg' | Select-Object -First 1
        $ep = New-Object Drawing.Imaging.EncoderParameters(1)
        try { $ep.Param[0] = New-Object Drawing.Imaging.EncoderParameter([Drawing.Imaging.Encoder]::Quality, [long]88); $bmp.Save($pending,$codec,$ep) } finally { $ep.Dispose() }
        $hash = (Get-FileHash -LiteralPath $pending -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($catalog.sha256 -contains $hash) { throw 'Duplicada' }
        Move-Item -LiteralPath $pending -Destination $dest -Force
        $catalog += [pscustomobject]@{file=$name;title=$entry.title;url=$entry.url;source=$entry.source;page=$entry.page;width=$w;height=$h;approvedFullscreen=$true;sha256=$hash;framing='Recorte centrado sin deformar ni ampliar'}
        $added++
        Write-Host "OK $($entry.title): ${w}x${h}" -ForegroundColor Green
    } catch { Write-Warning "No incluida: $($entry.title): $($_.Exception.Message)" }
    finally { if($g){$g.Dispose()};if($bmp){$bmp.Dispose()};if($img){$img.Dispose()}; Remove-Item -LiteralPath $temp,$pending -Force -ErrorAction SilentlyContinue }
}
$json = ConvertTo-Json -InputObject @($catalog) -Depth 6
# Android's JSON reader expects UTF-8 without a BOM.
$utf8 = New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText($catalogPath,$json,$utf8)
[IO.File]::WriteAllText((Join-Path $dir 'catalog.json'),$json,$utf8)
Write-Host "Nuevas: $added. Total: $($catalog.Count). Ningun cambio en la TV."
