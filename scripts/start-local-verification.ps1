param([int]$BackendPort=8082,[int]$MerchantPort=8080,[int]$AdminPort=8081,[switch]$BackendOnly)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
$runtimeRoot=Join-Path $projectRoot '.runtime'
$jar=Join-Path $projectRoot 'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if(!(Test-Path -LiteralPath $jar)){throw 'Build the backend package first.'}
$ports=if($BackendOnly){@($BackendPort)}else{@($BackendPort,$MerchantPort,$AdminPort)}
foreach($port in $ports){
 if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Port $port is already in use; inspect the existing process."}
}
# Run a private copy so Windows does not lock Maven's output during the next build.
$launchRoot=Join-Path $runtimeRoot ('verification-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $launchRoot -Force | Out-Null
$runtimeJar=Join-Path $launchRoot 'cloudtea-backend.jar'
Copy-Item -LiteralPath $jar -Destination $runtimeJar
$env:DB_URL='jdbc:postgresql://127.0.0.1:55627/cloudtea_agent_test'
$env:DB_USERNAME='cloudtea';$env:DB_PASSWORD=''
$env:CLOUDTEA_DEV_AUTH_ENABLED='true';$env:CLOUDTEA_AI_ENABLED='false';$env:CLOUDTEA_EMBEDDING_ENABLED='false'
$env:SERVER_PORT="$BackendPort";$env:CLOUDTEA_BACKEND_URL="http://127.0.0.1:$BackendPort"
$env:MERCHANT_PORT="$MerchantPort";$env:ADMIN_PORT="$AdminPort"
$env:CLOUDTEA_FILE_DIRECTORY=Join-Path $runtimeRoot 'verification-uploads'
$java=Join-Path $env:JAVA_HOME 'bin/java.exe';$node=(Get-Command node -ErrorAction Stop).Source
$api=Start-Process -FilePath $java -ArgumentList @('-jar',('"'+$runtimeJar+'"'),'--server.address=127.0.0.1') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeRoot 'verification-api.log') -RedirectStandardError (Join-Path $runtimeRoot 'verification-api-error.log')
if($BackendOnly){
 $statePath=Join-Path $runtimeRoot 'verification-processes.json'
 $state=if(Test-Path -LiteralPath $statePath){Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json}else{[pscustomobject]@{backendPid=0;backendPort=$BackendPort;root=$projectRoot}}
 $state.backendPid=$api.Id;$state.backendPort=$BackendPort
 $state | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding utf8
 Write-Output "Started local verification backend PID=$($api.Id). Existing Web servers were not changed. Model disabled."
 exit
}
$merchant=Start-Process -FilePath $node -ArgumentList @('scripts/serve-merchant.mjs') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeRoot 'verification-merchant.log') -RedirectStandardError (Join-Path $runtimeRoot 'verification-merchant-error.log')
$admin=Start-Process -FilePath $node -ArgumentList @('scripts/serve-merchant.mjs','--admin') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeRoot 'verification-admin.log') -RedirectStandardError (Join-Path $runtimeRoot 'verification-admin-error.log')
@{backendPid=$api.Id;merchantPid=$merchant.Id;adminPid=$admin.Id;root=$projectRoot;backendPort=$BackendPort;merchantPort=$MerchantPort;adminPort=$AdminPort} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeRoot 'verification-processes.json') -Encoding utf8
Write-Output "Started local verification only. Backend PID=$($api.Id), merchant PID=$($merchant.Id), admin PID=$($admin.Id). Model disabled; database must already be running on 55627."
