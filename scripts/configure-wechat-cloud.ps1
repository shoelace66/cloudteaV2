param([switch]$CheckOnly)
$ErrorActionPreference='Stop'
$nodePath=(Get-Command node -ErrorAction Stop).Source
$helperPath=Join-Path $PSScriptRoot 'configure-wechat-cloud.cjs'
if ($CheckOnly) {
  & $nodePath $helperPath --check
  exit $LASTEXITCODE
}

Write-Host '目标：envofcloudtea-d5gzdwmw52e1d5aeb / cloudtea-api，仅修改后端 WECHAT_APP_SECRET。'
$secureSecret=Read-Host '输入当前小程序 AppSecret（输入不回显）' -AsSecureString
$child=[System.Diagnostics.Process]::new()
$child.StartInfo.FileName=$nodePath
$child.StartInfo.Arguments='"'+$helperPath+'" --stdin-secret'
$child.StartInfo.UseShellExecute=$false
$child.StartInfo.CreateNoWindow=$true
$child.StartInfo.RedirectStandardInput=$true
$child.StartInfo.RedirectStandardOutput=$true
$child.StartInfo.RedirectStandardError=$true
# AppSecret is ASCII, so the default pipe encoding also works on Windows PowerShell 5.1.
$child.StartInfo.StandardOutputEncoding=[System.Text.UTF8Encoding]::new($false)
try {
  $plainSecret=[System.Net.NetworkCredential]::new('', $secureSecret).Password
  if ($plainSecret -notmatch '^[a-zA-Z0-9]{32}$') { throw '请输入 32 位 AppSecret；AI API Key 不能替代小程序 AppSecret。' }
  [void]$child.Start()
  $child.StandardInput.WriteLine($plainSecret)
  $child.StandardInput.Close()
  $readOutput=$child.StandardOutput.ReadToEndAsync()
  $readError=$child.StandardError.ReadToEndAsync()
  $child.WaitForExit()
  # Print only our final JSON result, not SDK diagnostics or secret-bearing errors.
  $safeOutput=$readOutput.GetAwaiter().GetResult().Replace($plainSecret,'[REDACTED]')
  $resultLine=($safeOutput -split '\r?\n' | Where-Object {$_ -match '^\{"submitted":'} | Select-Object -Last 1)
  if ($resultLine) { Write-Output $resultLine }
  else { throw 'CloudBase 配置未确认，请检查登录及网络后重试。' }
  exit $child.ExitCode
} finally {
  $plainSecret=$null
  $secureSecret.Dispose()
  $child.Dispose()
}
