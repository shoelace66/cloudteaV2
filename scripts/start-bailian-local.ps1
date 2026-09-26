param([string]$ConfigFile='', [int]$Port=8082, [switch]$AllowCloudRequests)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
if(!$ConfigFile){$ConfigFile=Join-Path $projectRoot 'deploy/customer-agent.local.env'}
if(!(Test-Path -LiteralPath $ConfigFile)){throw 'Copy deploy/customer-agent.local.env.example to deploy/customer-agent.local.env and configure it locally first.'}
# Parse data only. Never evaluate shell expressions from a configuration file.
$allowed=@('DB_URL','DB_USERNAME','DB_PASSWORD','DASHSCOPE_COMPATIBLE_BASE_URL','DASHSCOPE_API_KEY','DASHSCOPE_CHAT_MODEL','CLOUDTEA_EMBEDDING_ENABLED','CLOUDTEA_EMBEDDING_BASE_URL','CLOUDTEA_EMBEDDING_API_KEY','CLOUDTEA_EMBEDDING_MODEL')
$settings=@{}
foreach($line in Get-Content -LiteralPath $ConfigFile){
 $trimmed=$line.Trim()
 if(!$trimmed -or $trimmed.StartsWith('#')){continue}
 $pair=$trimmed.Split('=',2)
 if($pair.Count -ne 2 -or $pair[0].Trim() -notin $allowed){throw 'Unsupported configuration entry. Only the supplied template keys are accepted.'}
 $settings[$pair[0].Trim()]=$pair[1].Trim()
}
foreach($name in @('DB_URL','DB_USERNAME','DASHSCOPE_COMPATIBLE_BASE_URL','DASHSCOPE_API_KEY','DASHSCOPE_CHAT_MODEL')){
 if(!$settings[$name]){throw "Missing required setting: $name (values are never printed)."}
}
foreach($name in @('DASHSCOPE_COMPATIBLE_BASE_URL','CLOUDTEA_EMBEDDING_BASE_URL')){
 if(!$settings[$name]){continue}
 $endpoint=$null
 if(![Uri]::TryCreate($settings[$name],[UriKind]::Absolute,[ref]$endpoint) -or $endpoint.Scheme -ne 'https' -or !$endpoint.Host.EndsWith('.aliyuncs.com') -or $endpoint.UserInfo -or $endpoint.Query -or $endpoint.Fragment -or $endpoint.Host.Contains('YOUR_WORKSPACE'.ToLowerInvariant()) -or $endpoint.AbsolutePath.TrimEnd('/') -ne '/compatible-mode/v1'){
  throw "Invalid Aliyun compatible endpoint: $name. Copy it from your own workspace; do not include /chat/completions."
 }
}
if($settings['CLOUDTEA_EMBEDDING_ENABLED'] -eq 'true' -and (!$settings['CLOUDTEA_EMBEDDING_API_KEY'] -or !$settings['CLOUDTEA_EMBEDDING_BASE_URL'] -or !$settings['CLOUDTEA_EMBEDDING_MODEL'])){throw 'Embedding is enabled but its endpoint, key or model is missing.'}
if(!$AllowCloudRequests){Write-Output 'Local configuration format is valid. No cloud requests made. This does not verify key permissions. Use -AllowCloudRequests explicitly to start.';exit 0}
if(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue){throw "Port $Port is occupied. Stop only the backend you intend to replace, or choose another port."}
$jar=Join-Path $projectRoot 'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if(!(Test-Path -LiteralPath $jar)){throw 'Build the backend package first.'}
$java=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{(Get-Command java -ErrorAction Stop).Source}
$launchRoot=Join-Path $projectRoot ('.runtime/bailian-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $launchRoot -Force | Out-Null
$runtimeJar=Join-Path $launchRoot 'cloudtea-backend.jar'
Copy-Item -LiteralPath $jar -Destination $runtimeJar
$settings['CLOUDTEA_DEV_AUTH_ENABLED']='true';$settings['CLOUDTEA_AI_ENABLED']='true'
$settings['SERVER_PORT']="$Port";$settings['CLOUDTEA_CUSTOMER_AGENT_WORKER_ENABLED']='true'
$settings['CLOUDTEA_FILE_DIRECTORY']=Join-Path $projectRoot '.runtime/verification-uploads'
if(!$settings.ContainsKey('CLOUDTEA_EMBEDDING_ENABLED')){$settings['CLOUDTEA_EMBEDDING_ENABLED']='false'}
$saved=@{}
try{
 foreach($name in $settings.Keys){$saved[$name]=[Environment]::GetEnvironmentVariable($name,'Process');[Environment]::SetEnvironmentVariable($name,$settings[$name],'Process')}
 $api=Start-Process -FilePath $java -ArgumentList @('-jar',('"'+$runtimeJar+'"'),'--server.address=127.0.0.1') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $launchRoot 'api.log') -RedirectStandardError (Join-Path $launchRoot 'api-error.log')
 @{backendPid=$api.Id;root=$projectRoot;port=$Port;logs=$launchRoot} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $launchRoot 'process.json') -Encoding utf8
 Write-Output "Started local-only cloud-model backend PID=$($api.Id), port=$Port. Verify /actuator/health before testing. Requests may incur model charges. Logs: $launchRoot"
}finally{
 foreach($name in $saved.Keys){[Environment]::SetEnvironmentVariable($name,$saved[$name],'Process')}
}
