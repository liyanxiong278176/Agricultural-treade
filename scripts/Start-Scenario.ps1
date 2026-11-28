param([string]$Manifest='')
$ErrorActionPreference='Stop'
$taskRoot=Split-Path -Parent $PSScriptRoot
if(!$Manifest){$Manifest=Join-Path $taskRoot '.local\scenario-view\scenario.json'}
$taskScene=Get-Content -LiteralPath $Manifest -Raw | ConvertFrom-Json
if($taskScene.database -notmatch '^harvest_scenario_[a-z0-9_]+$'){throw 'Invalid retained scenario schema'}
function Test-Port([int]$Port){$taskClient=[Net.Sockets.TcpClient]::new();try{$taskClient.Connect('127.0.0.1',$Port);return $true}catch{return $false}finally{$taskClient.Dispose()}}
foreach($taskPort in @(13317,8082,4183)){if(Test-Port $taskPort){throw "Scenario port $taskPort is occupied. Stop the existing scenario service first."}}
$taskExpected=[IO.Path]::GetFullPath((Join-Path $taskRoot '.local\regression\mysql-data'))
if([IO.Path]::GetFullPath($taskScene.dataDirectory) -ne $taskExpected){throw 'Unexpected data directory'}
$taskLog=Join-Path $taskRoot '.local\scenario-view'
New-Item -ItemType Directory -Path $taskLog -Force | Out-Null
$taskIds=@{}
$taskEnv=@{};foreach($taskKey in @('DB_URL','DB_USER','DB_PASSWORD','PORT','FARM_DEMO','SCENARIO_BACKEND_PORT','FARM_HTTPS')){$taskEnv[$taskKey]=[Environment]::GetEnvironmentVariable($taskKey,'Process')}
try{
  $taskMysql=Start-Process -FilePath "$($taskScene.mysqlBin)\mysqld.exe" -ArgumentList @('--no-defaults',"--basedir=`"$(Split-Path -Parent $taskScene.mysqlBin)`"","--datadir=`"$taskExpected`"",'--port=13317','--bind-address=127.0.0.1','--mysqlx=OFF','--console') -WindowStyle Hidden -PassThru -RedirectStandardOutput "$taskLog\mysql.log" -RedirectStandardError "$taskLog\mysql-error.log"
  $taskIds.mysql=$taskMysql.Id
  for($taskTry=0;$taskTry -lt 60;$taskTry++){if(Test-Port 13317){break};if($taskMysql.HasExited){throw 'Scenario MySQL failed'};Start-Sleep -Milliseconds 500}
  if(!(Test-Port 13317)){throw 'Scenario database did not start'}
  $env:DB_URL="jdbc:mysql://127.0.0.1:13317/$($taskScene.database)?serverTimezone=Asia/Shanghai";$env:DB_USER='root';$env:DB_PASSWORD='';$env:PORT='8082';$env:FARM_DEMO='false';$env:FARM_HTTPS='false';$env:SCENARIO_BACKEND_PORT='8082'
  $taskBackend=Start-Process -FilePath "$($taskScene.javaHome)\bin\java.exe" -ArgumentList '-jar',"`"$($taskScene.jar)`"",'--server.address=127.0.0.1','--spring.datasource.password=' -WorkingDirectory $taskRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput "$taskLog\backend.log" -RedirectStandardError "$taskLog\backend-error.log"
  $taskIds.backend=$taskBackend.Id
  for($taskTry=0;$taskTry -lt 90;$taskTry++){if(Test-Port 8082){break};if($taskBackend.HasExited){throw 'Scenario backend failed'};Start-Sleep -Milliseconds 500}
  if(!(Test-Port 8082)){throw 'Scenario backend did not start'}
  $taskFrontend=Start-Process -FilePath (Get-Command node.exe).Source -ArgumentList "`"$taskRoot\frontend\node_modules\vite\bin\vite.js`"",'preview','--config','vite.scenario.config.ts','--host','127.0.0.1','--port','4183' -WorkingDirectory "$taskRoot\frontend" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$taskLog\frontend.log" -RedirectStandardError "$taskLog\frontend-error.log"
  $taskIds.frontend=$taskFrontend.Id
  $taskIds | ConvertTo-Json | Set-Content -LiteralPath "$taskLog\processes.json" -Encoding utf8
  Write-Host 'Retained scenario: http://localhost:4183'
  Write-Host 'Accounts: admin / recorder / recorder2; password: Farm@2026'
  Write-Host "Data is retained in $($taskScene.database); report: $($taskScene.report)"
}catch{
  foreach($taskPid in $taskIds.Values){$taskProcess=Get-CimInstance Win32_Process -Filter "ProcessId=$taskPid" -ErrorAction SilentlyContinue;if($taskProcess -and $taskProcess.CommandLine -like "*$taskRoot*"){Stop-Process -Id $taskPid -ErrorAction SilentlyContinue}}
  throw
}finally{foreach($taskKey in $taskEnv.Keys){[Environment]::SetEnvironmentVariable($taskKey,$taskEnv[$taskKey],'Process')}}
