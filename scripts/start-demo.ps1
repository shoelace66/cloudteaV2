param([int]$BackendPort=8082,[int]$MerchantPort=8080,[int]$AdminPort=8081,[int]$DatabasePort=55432,[string]$ComposeProject='cloudtea-local',[switch]$DisableMerchantWorkflow)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
Set-Location -LiteralPath $projectRoot
$env:POSTGRES_PORT="$DatabasePort"
$env:BACKEND_PORT="$BackendPort"
$env:MERCHANT_PORT="$MerchantPort"
$env:ADMIN_PORT="$AdminPort"
docker compose -p $ComposeProject -f deploy/compose.dev.yml up -d postgres
if($LASTEXITCODE -ne 0){throw 'PostgreSQL could not start. Start Docker Desktop and retry.'}
$jar=Join-Path $projectRoot 'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if(!(Test-Path -LiteralPath $jar)){$jar=Join-Path $projectRoot 'runtime/cloudtea-backend.jar'}
if(!(Test-Path -LiteralPath $jar)){throw 'Build backend first: backend\mvnw.cmd -f backend\pom.xml verify'}
$java=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{(Get-Command java -ErrorAction Stop).Source}
$node=(Get-Command node -ErrorAction Stop).Source
$logDir=Join-Path $projectRoot '.runtime';New-Item -ItemType Directory -Path $logDir -Force | Out-Null
$launchRoot=Join-Path $logDir ('demo-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $launchRoot -Force | Out-Null
$runtimeJar=Join-Path $launchRoot 'cloudtea-backend.jar'
Copy-Item -LiteralPath $jar -Destination $runtimeJar
$env:DB_URL="jdbc:postgresql://127.0.0.1:$DatabasePort/cloudtea"
$env:DB_USERNAME='cloudtea';$env:DB_PASSWORD='cloudtea_dev_only'
$env:SERVER_PORT="$BackendPort";$env:DEBUG='false';$env:CLOUDTEA_DEV_AUTH_ENABLED='true';$env:CLOUDTEA_AI_ENABLED='false'
$env:CLOUDTEA_FILE_DIRECTORY=Join-Path $logDir 'uploads'
$env:CLOUDTEA_MERCHANT_WORKFLOW_ENABLED=if($DisableMerchantWorkflow){'false'}else{'true'}
$env:CLOUDTEA_MERCHANT_WORKFLOW_WORKER_ENABLED=$env:CLOUDTEA_MERCHANT_WORKFLOW_ENABLED
$env:CLOUDTEA_MARKETING_PUBLIC_ENABLED=$env:CLOUDTEA_MERCHANT_WORKFLOW_ENABLED
$env:CLOUDTEA_MARKETING_COPY_ENABLED='false'
$env:CLOUDTEA_MARKETING_FONT_PATH=Join-Path $projectRoot 'backend/fonts/NotoSansCJKsc-Regular.otf'
$env:CLOUDTEA_MARKETING_ASSET_DIRECTORY=Join-Path $logDir 'marketing'
if(!$env:CLOUDTEA_MARKETING_EVENT_SIGNING_KEY){$env:CLOUDTEA_MARKETING_EVENT_SIGNING_KEY=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')}
$env:CLOUDTEA_BACKEND_URL="http://127.0.0.1:$BackendPort"
foreach($port in @($BackendPort,$MerchantPort,$AdminPort)){if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Port $port already in use; choose different ports or stop the previous demo."}}
$api=Start-Process -FilePath $java -ArgumentList @('-jar',('"'+$runtimeJar+'"'),'--debug=false','--server.address=127.0.0.1') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $logDir 'backend.log') -RedirectStandardError (Join-Path $logDir 'backend-error.log')
$ready=$false
for($attempt=0;$attempt -lt 45;$attempt++){
 try{if((Invoke-RestMethod "http://127.0.0.1:$BackendPort/actuator/health").status -eq 'UP'){$ready=$true;break}}catch{}
 Start-Sleep -Seconds 1
}
if(!$ready){Stop-Process -Id $api.Id -ErrorAction SilentlyContinue;throw 'Backend did not become healthy. Check .runtime logs and Java 21.'}
$ui=Start-Process -FilePath $node -ArgumentList @('scripts/serve-merchant.mjs') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $logDir 'merchant.log') -RedirectStandardError (Join-Path $logDir 'merchant-error.log')
$adminUi=Start-Process -FilePath $node -ArgumentList @('scripts/serve-merchant.mjs','--admin') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $logDir 'admin.log') -RedirectStandardError (Join-Path $logDir 'admin-error.log')
@{backendPid=$api.Id;merchantPid=$ui.Id;adminPid=$adminUi.Id;backendPort=$BackendPort;merchantPort=$MerchantPort;adminPort=$AdminPort;root=$projectRoot} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $logDir 'processes.json') -Encoding UTF8
Write-Host "Merchant: http://127.0.0.1:$MerchantPort"
Write-Host "Administration: http://127.0.0.1:$AdminPort"
Write-Host "API: http://127.0.0.1:$BackendPort"
Write-Host 'Import project.config.json in WeChat DevTools. See docs/demo-walkthrough.md.'
