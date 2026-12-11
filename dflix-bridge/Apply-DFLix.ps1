param([Parameter(Mandatory=$true)][string]$DFlixRoot,[switch]$Compile,[switch]$VerifyOnly)
$ErrorActionPreference='Stop'
$root=(Resolve-Path -LiteralPath $DFlixRoot).Path
if (Test-Path -LiteralPath (Join-Path $root 'tv\app\src\main\AndroidManifest.xml')) { $root=Join-Path $root 'tv' }
$main=Join-Path $root 'app\src\main\java\es\local\netflix\tv\MainActivity.java'
$manifest=Join-Path $root 'app\src\main\AndroidManifest.xml'
$gradle=Join-Path $root 'app\build.gradle'
$provider=Join-Path (Split-Path $main) 'HackBraviaProvider.java'
$utf8=New-Object System.Text.UTF8Encoding($false)
foreach($path in @($main,$manifest,$gradle)){if(!(Test-Path -LiteralPath $path)){throw "No es el proyecto DFlix TV: falta $path"}}
function Replace-One([string]$text,[string]$old,[string]$new){$count=([regex]::Matches($text,[regex]::Escape($old))).Count;if($count -ne 1){throw "Codigo DFlix distinto de la referencia. No se ha editado nada. Marcador: $old"};return $text.Replace($old,$new)}
$m=[IO.File]::ReadAllText($main).Replace("`r`n","`n")
$x=[IO.File]::ReadAllText($manifest).Replace("`r`n","`n")
$g=[IO.File]::ReadAllText($gradle).Replace("`r`n","`n")
$applied=$m.Contains('private String pendingHackBraviaId')
if($Compile -and $VerifyOnly){throw 'Elige solo comprobar o compilar.'}
if($applied){if(!(Test-Path -LiteralPath $provider) -or (!$x.Contains('es.local.netflix.tv.hackbravia') -and !$x.Contains('${applicationId}.hackbravia'))){throw 'Parche incompleto: revisar copia antes de continuar'}}else{
 if(Test-Path -LiteralPath $provider){throw 'Ya existe un puente distinto. No se sobrescribe.'}
 $m=Replace-One $m '    private String playbackTitle = "";' ('    private String playbackTitle = "";'+"`n"+'    private String pendingHackBraviaId="";')
 $m=Replace-One $m '        addButton(moreActions, "Licencias", this::showLicenses);' ('        addButton(moreActions, "Licencias", this::showLicenses);'+"`n"+'        addButton(moreActions, "Compartir con HackBravia", this::showHackBraviaSharing);')
 $m=Replace-One $m '    private void consumeIntent(Intent intent) {' @'
    private void showHackBraviaSharing(){
        boolean enabled=preferences.getBoolean(HackBraviaProvider.SHARE,false);
        new AlertDialog.Builder(this).setTitle("Compartir con HackBravia")
            .setMessage(enabled?"HackBravia puede consultar tu catalogo y progreso. Puedes revocar el acceso.":"Permitir a HackBravia leer tu catalogo, titulos y progreso local. No se comparten claves ni archivos de video.")
            .setPositiveButton(enabled?"Desactivar":"Autorizar",(dialog,which)->{
                if(enabled)preferences.edit().putBoolean(HackBraviaProvider.SHARE,false).remove(HackBraviaProvider.SECRET).remove("hackbravia.history").apply();
                else preferences.edit().putBoolean(HackBraviaProvider.SHARE,true).putString(HackBraviaProvider.SECRET,java.util.UUID.randomUUID().toString()).apply();
            }).setNegativeButton("Cancelar",null).show();
    }
    private boolean dispatchHackBraviaPlay(){
        if(pendingHackBraviaId.isEmpty()||!active||player==null)return false;
        String id=pendingHackBraviaId;pendingHackBraviaId="";
        if(token.isEmpty()){Toast.makeText(this,"Conecta DFlix con el PC para reproducir.",Toast.LENGTH_LONG).show();return false;}
        if(suspended){suspended=false;playing=false;}
        requestPlayback(id,false,null,false);
        return true;
    }
    private void consumeIntent(Intent intent) {
        if(HackBraviaProvider.CONFIG.equals(intent.getAction())){ui.post(this::showHackBraviaSharing);return;}
        if(HackBraviaProvider.PLAY.equals(intent.getAction())){
            String secret=preferences.getString(HackBraviaProvider.SECRET,"");
            String id=intent.getStringExtra("hackbravia.mediaId");
            if(preferences.getBoolean(HackBraviaProvider.SHARE,false)&&!secret.isEmpty()&&secret.equals(intent.getStringExtra("hackbravia.secret"))&&id!=null&&!id.isEmpty()&&id.length()<=400){pendingHackBraviaId=id;ui.post(this::dispatchHackBraviaPlay);}
            // Avoid reusing the authorization on Activity recreation.
            setIntent(new Intent(this,MainActivity.class));return;
        }
'@
 $m=Replace-One $m '        if(suspended&&playing){' '        if(dispatchHackBraviaPlay()){}else if(suspended&&playing){'
 $m=Replace-One $m '        if(suspended&&playing&&active){' '        if(dispatchHackBraviaPlay()){}else if(suspended&&playing&&active){'
 $m=Replace-One $m '        progress.capture(progressServer,mediaId,position,length,progressVersion,completed);' ('        progress.capture(progressServer,mediaId,position,length,progressVersion,completed);'+"`n"+'        HackBraviaProvider.record(this,progressServer,mediaId,playbackTitle,position,length,completed);')
 $x=Replace-One $x '  <activity android:name=".MainActivity"' ('  <provider android:name=".HackBraviaProvider" android:authorities="${applicationId}.hackbravia" android:exported="true" android:grantUriPermissions="false" />'+"`n"+'  <activity android:name=".MainActivity"')
 if(([regex]::Matches($g,'(?m)^\s*versionCode\s+\d+\s*$')).Count -ne 1){throw 'No se reconoce versionCode. No se ha editado nada.'}
 $g=[regex]::Replace($g,'(?m)^(\s*versionCode\s+)(\d+)([ \t]*)$',{param($match) $match.Groups[1].Value+([int]$match.Groups[2].Value+1)+$match.Groups[3].Value})
 if($VerifyOnly){Write-Host 'Puente compatible con las firmas y puntos de integración de esta fuente. No se han editado archivos.';return}
 $backup=Join-Path $env:LOCALAPPDATA ('HackBravia\backups\DFlix\'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
 New-Item -ItemType Directory -Path $backup -Force | Out-Null
 foreach($path in @($main,$manifest,$gradle)){Copy-Item -LiteralPath $path -Destination $backup}
 try{
  [IO.File]::WriteAllText($main,$m,$utf8);[IO.File]::WriteAllText($manifest,$x,$utf8);[IO.File]::WriteAllText($gradle,$g,$utf8)
  Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'HackBraviaProvider.java') -Destination $provider
 }catch{
  foreach($path in @($main,$manifest,$gradle)){Copy-Item -LiteralPath (Join-Path $backup (Split-Path $path -Leaf)) -Destination $path -Force}
  if(Test-Path -LiteralPath $provider){Remove-Item -LiteralPath $provider};throw
 }
 Write-Host "Puente DFlix aplicado. Copia de seguridad: $backup"
}
if($Compile){
 $signing=@($env:DFLIX_SIGNING_DIRECTORY,'D:\Sony Streaming Local\signing',(Join-Path $root 'signing')) | Where-Object {$_ -and (Test-Path -LiteralPath (Join-Path $_ 'tv.jks')) -and (Test-Path -LiteralPath (Join-Path $_ 'keystore.properties'))} | Select-Object -First 1
 if(!$signing){throw 'No se localiza la firma original de DFlix. No se generara una nueva ni se desinstalara DFlix.'}
 $env:DFLIX_SIGNING_DIRECTORY=$signing
 $compilar=Join-Path $root 'Compilar.ps1'
 if(!(Test-Path -LiteralPath $compilar)){throw 'Falta el compilador original de DFlix.'}
 $savedEnv=@{}; foreach($name in @('ANDROID_HOME','ANDROID_SDK_ROOT','JAVA_HOME','GRADLE_USER_HOME','ANDROID_USER_HOME')){$savedEnv[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
 try { Remove-Item Env:ANDROID_SDK_ROOT -ErrorAction SilentlyContinue; & $compilar } finally { foreach($name in $savedEnv.Keys){[Environment]::SetEnvironmentVariable($name,$savedEnv[$name],'Process')} }
 $apk=@((Join-Path $root 'artifacts\DFlixTV.apk'),(Join-Path $root 'app\build\outputs\apk\release\app-release.apk')) | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Sort-Object { (Get-Item -LiteralPath $_).LastWriteTimeUtc } -Descending | Select-Object -First 1
 if(!$apk -or !(Test-Path -LiteralPath $apk)){throw 'No se ha encontrado el APK de DFlix.'}
 Copy-Item -LiteralPath $apk -Destination (Join-Path $PSScriptRoot 'DFlixTV.apk') -Force
 Write-Host 'DFlixTV.apk preparado. No se ha instalado en la television.'
}
