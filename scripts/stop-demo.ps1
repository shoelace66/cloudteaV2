$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
$stateFile=Join-Path $projectRoot '.runtime/processes.json'
if(!(Test-Path -LiteralPath $stateFile)){Write-Host 'No demo process record.';exit}
$state=Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json
foreach($processId in @($state.backendPid,$state.merchantPid,$state.adminPid) | Where-Object { $_ }){
 $process=Get-CimInstance Win32_Process -Filter "ProcessId=$processId" -ErrorAction SilentlyContinue
 if($process -and ($process.CommandLine -like '*cloudtea-backend*' -or $process.CommandLine -like '*scripts/serve-merchant.mjs*')){Stop-Process -Id $processId}
}
Write-Host 'Demo app processes stopped. Database data is retained.'
