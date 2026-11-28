param([Parameter(Mandatory=$true)][string]$FrontendRoot)
$taskDependencyPath=[IO.Path]::GetFullPath((Join-Path $FrontendRoot 'node_modules')) + '\'
$taskActive=@(Get-CimInstance Win32_Process -ErrorAction Stop | Where-Object {
  $_.Name -in @('node.exe','esbuild.exe') -and $_.CommandLine -and
  $_.CommandLine.IndexOf($taskDependencyPath,[StringComparison]::OrdinalIgnoreCase) -ge 0
})
if($taskActive.Count){
  throw "Frontend dependencies are in use (PID: $($taskActive.ProcessId -join ', ')). Stop this workspace's Vite/test processes before npm ci; dependencies have not been changed."
}
