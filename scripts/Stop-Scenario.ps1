$ErrorActionPreference='Stop'
$taskRoot=Split-Path -Parent $PSScriptRoot
$taskFile=Join-Path $taskRoot '.local\scenario-view\processes.json'
if(!(Test-Path -LiteralPath $taskFile)){Write-Host 'No saved scenario processes.';exit 0}
$taskIds=Get-Content -LiteralPath $taskFile -Raw | ConvertFrom-Json
foreach($taskKind in @('frontend','backend')){
  $taskPid=$taskIds.$taskKind
  if(!$taskPid){continue}
  $taskProcess=Get-CimInstance Win32_Process -Filter "ProcessId=$taskPid" -ErrorAction SilentlyContinue
  if($taskProcess){if($taskProcess.CommandLine -notlike "*$taskRoot*"){throw "Process $taskPid does not belong to this workspace"};Stop-Process -Id $taskPid}
}
Write-Host 'Scenario services stopped. Database, snapshots and reports were retained.'

$taskListener=Get-NetTCPConnection -State Listen -LocalPort 13317 -ErrorAction SilentlyContinue
if($taskListener){
  $taskMysqlProcess=Get-CimInstance Win32_Process -Filter "ProcessId=$($taskListener.OwningProcess)"
  if($taskMysqlProcess.CommandLine -notlike "*$taskRoot*.local*regression*mysql-data*"){throw 'Port 13317 is not this workspace scenario database'}
  $taskManifest=Get-Content -LiteralPath (Join-Path $taskRoot '.local\scenario-view\scenario.json') -Raw | ConvertFrom-Json
  & "$($taskManifest.mysqlBin)\mysqladmin.exe" --no-defaults --protocol=TCP --host=127.0.0.1 --port=13317 --user=root shutdown
  if($LASTEXITCODE -ne 0){throw 'Scenario database shutdown failed'}
}
