$ErrorActionPreference='Stop'
$python=(Get-Command python.exe -ErrorAction Stop).Source
$script=Join-Path $PSScriptRoot 'sincronizar-cuentas.py'
$dir=Join-Path $env:LOCALAPPDATA 'HackBravia\accounts'
Write-Host 'Actualizacion automatica cuando el PC este encendido y tu sesion iniciada. YouTube cada hora; Spotify una vez al dia.'
Write-Host 'No se inicia la TV, no se abre HOME y no se cambia ningun permiso.'
if((Read-Host 'Pulsa S para crear las tareas de las cuentas ya autorizadas') -ne 'S'){return}
$principal=New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
$settings=New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 50) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
foreach($kind in @('youtube','spotify')){
 if(!(Test-Path -LiteralPath (Join-Path $dir "$kind.dpapi"))){Write-Host "$kind: vincular primero";continue}
 $action=New-ScheduledTaskAction -Execute $python -Argument ('"'+$script+'" --refresh --service '+$kind) -WorkingDirectory $PSScriptRoot
 if($kind -eq 'youtube'){$trigger=New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(5) -RepetitionInterval (New-TimeSpan -Hours 1) -RepetitionDuration (New-TimeSpan -Days 365)}
 else {$trigger=New-ScheduledTaskTrigger -Daily -At '10:00'}
 Register-ScheduledTask -TaskName "HackBravia-Feed-$kind" -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
 Write-Host "Tarea creada: HackBravia-Feed-$kind"
}
