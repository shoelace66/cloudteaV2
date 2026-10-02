// CloudBase 参赛演示环境；正式发布前关闭 demoMode 并配置微信登录密钥。
module.exports = {
  apiTransport: 'cloudbase',
  // Images retain the simulator HTTP override; audio uses JSON on the configured API transport.
  simulatorUploadTransport: 'http',
  cloudbaseEnvId: 'envofcloudtea-d5gzdwmw52e1d5aeb',
  cloudbaseServiceName: 'cloudtea-api',
  apiBaseUrl: 'https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com', demoMode: true,
  tenantId: '10000000-0000-0000-0000-000000000001',
  storeId: '20000000-0000-0000-0000-000000000001'
}
