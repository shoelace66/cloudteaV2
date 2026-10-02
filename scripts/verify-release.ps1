param([string]$OutputDirectory='docs/validation/release-closure-20261002',[int]$DatabasePort=55439)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
Set-Location -LiteralPath $projectRoot
$containerName='cloudtea-verify-'+[guid]::NewGuid().ToString('N')
$testPassword='cloudtea_isolated_verification_only'
$previousDebug=$env:DEBUG
$env:DEBUG='false'
function Checked([string]$Program,[string[]]$Arguments) {
  & $Program @Arguments
  if($LASTEXITCODE -ne 0){throw "$Program failed with exit code $LASTEXITCODE"}
}
if(Get-NetTCPConnection -LocalPort $DatabasePort -State Listen -ErrorAction SilentlyContinue){throw "Port $DatabasePort is occupied. Choose a free -DatabasePort."}
try {
  Checked 'docker' @('run','-d','--name',$containerName,'--label','cloudtea.purpose=isolated-release-verification','-p',"127.0.0.1:${DatabasePort}:5432",'-e','POSTGRES_DB=cloudtea','-e','POSTGRES_USER=cloudtea','-e',"POSTGRES_PASSWORD=$testPassword",'pgvector/pgvector:0.8.1-pg17')
  $ready=$false
  for($attempt=0;$attempt -lt 30;$attempt++){
    & docker exec $containerName pg_isready -U cloudtea -d cloudtea *> $null
    if($LASTEXITCODE -eq 0){$ready=$true;break}
    Start-Sleep -Seconds 1
  }
  if(!$ready){throw 'The isolated PostgreSQL instance did not become ready.'}
  Checked 'node' @('scripts/check-miniprogram.cjs')
  Checked 'npm.cmd' @('run','test:frontend')
  Checked 'npm.cmd' @('test','--prefix','merchant-web')
  Checked 'python' @('scripts/check-contracts.py')
  Checked 'backend/mvnw.cmd' @('-f','backend/pom.xml','-B','clean','verify',"-Dcloudtea.test.jdbc-url=jdbc:postgresql://127.0.0.1:$DatabasePort/cloudtea",'-Dcloudtea.test.jdbc-username=cloudtea',"-Dcloudtea.test.jdbc-password=$testPassword")
  Checked 'python' @('scripts/test-summary.py','--output',"$OutputDirectory/backend-tests.json")
  $report=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $OutputDirectory 'backend-tests.json') | ConvertFrom-Json
  if($report.totals.failures -or $report.totals.errors -or $report.totals.skipped){throw 'Release verification requires zero failed, errored or skipped backend tests.'}
  Checked 'npm.cmd' @('run','build:web')
  Write-Output 'Release verification passed. Live AI, WeChat device and deployment verification are separate.'
} finally {
  # Only this invocation creates and owns this random, disposable container.
  & docker rm -f $containerName *> $null
  $env:DEBUG=$previousDebug
}
