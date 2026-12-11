$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$repo = 'https://github.com/treska23/HackBravia.git'
$branch = 'v085-banner'
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { throw 'Git no esta instalado.' }
$dest = Join-Path ([IO.Path]::GetTempPath()) ('HackBraviaGit-' + [guid]::NewGuid().ToString())
function Git-Checked { & git @args; if ($LASTEXITCODE -ne 0) { throw ('Git ha fallado: ' + ($args -join ' ')) } }
Git-Checked clone --branch $branch --single-branch $repo $dest
# Explicit source allowlist. Never copy account config, images, local.properties,
# build output, logs, keys or tokens from the installation directory.
$roots = @('.gitignore','AGENTS.md','README.md','build.gradle.kts','settings.gradle.kts','gradle.properties','gradlew','gradlew.bat','app/build.gradle.kts','app/src/main/AndroidManifest.xml','app/src/main/assets/keyart/catalog.json','portadas.json','portadas-candidatas.json','docs/REVISION-V085.md')
$paths = @($roots)
$paths += @(Get-ChildItem -LiteralPath $PSScriptRoot -File | Where-Object { $_.Extension -in '.ps1','.cmd','.py' } | ForEach-Object Name)
foreach($folder in @('app/src/main/java','app/src/main/res','gradle/wrapper','dflix-bridge','tests')) {
    $paths += @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot $folder) -Recurse -File | Where-Object { $_.Extension -in '.kt','.java','.xml','.properties','.jar','.ps1','.py' -and $_.FullName -notmatch '__pycache__' } | ForEach-Object { $_.FullName.Substring($PSScriptRoot.Length+1) })
}
foreach($rel in ($paths | Sort-Object -Unique)) {
    $source = Join-Path $PSScriptRoot $rel
    if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw "Falta archivo fuente: $rel" }
    $target = Join-Path $dest $rel
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $source -Destination $target -Force
}
Push-Location $dest
try {
    Git-Checked add --all
    Git-Checked status --short
    & git diff --cached --quiet
    if ($LASTEXITCODE -eq 1) { Git-Checked commit -m 'HackBravia v0.8.5 from verified v0.8.4 source' }
    elseif ($LASTEXITCODE -ne 0) { throw 'No se pudo comprobar el diff.' }
    Git-Checked push origin $branch
    Write-Host "Codigo publicado en https://github.com/treska23/HackBravia/tree/$branch" -ForegroundColor Green
} finally { Pop-Location }
Write-Host "Copia Git local: $dest"
