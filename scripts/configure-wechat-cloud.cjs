const BASE = 'https://cloudtea-api-321890-5-1413943685.sh.run.tcloudbase.com';
const ENV = 'envofcloudtea-d5gzdwmw52e1d5aeb';
const SERVICE = 'cloudtea-api';

async function check() {
  const response = await fetch(BASE + '/api/v1/public/auth-capabilities', {signal: AbortSignal.timeout(20000)});
  if (!response.ok) throw new Error('Readiness check failed');
  const data = await response.json();
  process.stdout.write(JSON.stringify({wechatConfigured: data.wechatConfigured, reason: data.reason}) + '\n');
}

async function configure() {
  let secret = '';
  for await (const part of process.stdin) secret += part.toString('utf8');
  secret = secret.trim();
  if (!/^[a-zA-Z0-9]{32}$/.test(secret)) throw new Error('Invalid AppSecret format');
  process.env.CLOUDBASE_ENV_ID = ENV;
  // The MCP error reporter can include arguments. Suppress its console output when handling credentials.
  for (const method of ['log', 'info', 'warn', 'error', 'debug']) console[method] = () => {};
  let packageModule;
  try { packageModule = require('@cloudbase/cloudbase-mcp'); }
  catch { packageModule = require('D:/npm-global/node_modules/@cloudbase/cloudbase-mcp'); }
  const server = await packageModule.createCloudBaseMcpServer();
  const result = await server._registeredTools.manageCloudRun.handler({
    action: 'updateConfig', serverName: SERVICE, envParamsReplaceAll: false,
    serverConfig: {EnvParams: JSON.stringify({WECHAT_APP_SECRET: secret})}
  }, {sendNotification: async () => {}, requestId: 'wechat-secret-configuration'});
  const block = result.content.find(item => item.type === 'text');
  const data = JSON.parse(block?.text || '{}');
  if (!data.success) throw new Error('Cloud configuration was rejected');
  process.stdout.write(JSON.stringify({submitted: true, environment: ENV, service: SERVICE}) + '\n');
  secret = '';
}

(async () => {
  if (process.argv[2] === '--check') await check();
  else if (process.argv[2] === '--stdin-secret') await configure();
  else throw new Error('Use the secure PowerShell entry point');
})().catch(() => {
  process.stdout.write(JSON.stringify({submitted: false, error: '操作未成功，请检查 AppSecret 格式、CloudBase 登录状态和网络；密钥未写入本机文件。'}) + '\n');
  process.exitCode = 1;
});
