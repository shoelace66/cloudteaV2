// Optional development dependency: miniprogram-automator. See the validation reproduction guide.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto')
const root=path.resolve(__dirname,'..')
const output=path.resolve(root,process.env.CLOUDTEA_VERIFICATION_OUTPUT||'docs/validation/release-closure-20261002')
const samplePath='docs/validation/contest-ui-20261002/语音选茶样本.mp3'

async function main(){
  if(process.argv.includes('--help')){
    console.log('node scripts/verify-wechat-release.cjs\nOptional WECHAT_AUTOMATION_WS (default ws://127.0.0.1:9426), CLOUDTEA_BACKEND_VERSION (release label only), CLOUDTEA_VERIFICATION_OUTPUT (evidence directory). Uses one prerecorded ASR sample and one real text-model request. Does not save or print tokens, modify frontend login storage, or place orders.')
    return
  }
  if(process.argv.length>2)throw Error('Unknown argument; use --help')
  const automator=require('miniprogram-automator')
  const configuration=require(path.join(root,'wechat-miniprogram/config.js'))
  const sample=fs.readFileSync(path.join(root,samplePath))
  const mp=await automator.connect({wsEndpoint:process.env.WECHAT_AUTOMATION_WS||'ws://127.0.0.1:9426'})
  try {
    const result=await mp.evaluate(async (audioBase64,expectedEnv,expectedService,clientMessageId)=>{
      const settings=getApp().globalData
      if(settings.cloudbaseEnvId!==expectedEnv||settings.cloudbaseServiceName!==expectedService)
        return {complete:false,error:'The connected project targets a different CloudBase environment or service'}
      const call=async (route,method='GET',data,token)=>{
        const response=await wx.cloud.callContainer({config:{env:expectedEnv},path:route,method,data,timeout:60000,
          header:{'X-WX-SERVICE':expectedService,'content-type':'application/json',...(token?{Authorization:'Bearer '+token}:{})}})
        return {status:response.statusCode,data:typeof response.data==='string'?JSON.parse(response.data):response.data}
      }
      const evidence={frontendSessionWritten:false,physicalDeviceVerified:false,checks:{}}
      const readiness=await call('/api/v1/public/auth-capabilities')
      evidence.readiness={status:readiness.status,configured:readiness.data?.wechatConfigured,reason:readiness.data?.reason}
      evidence.checks.wechatConfigured=readiness.status===200&&readiness.data?.wechatConfigured===true
      const login=await new Promise((resolve,reject)=>wx.login({timeout:10000,success:resolve,fail:reject}))
      const authenticated=await call('/api/v1/auth/wechat','POST',{code:login.code,storeId:settings.storeId})
      evidence.login={status:authenticated.status,tokenIssued:!!authenticated.data?.accessToken,errorCode:authenticated.data?.error?.code||null}
      if(authenticated.status!==200||!authenticated.data?.accessToken)return {...evidence,complete:false}
      const token=authenticated.data.accessToken
      const self=await call('/api/v1/auth/me','GET',undefined,token)
      const merchant=await call('/api/v1/merchant/knowledge','GET',undefined,token)
      evidence.identity={status:self.status,ownActor:self.data?.actorId===authenticated.data.userId,storeMatches:self.data?.storeId===settings.storeId,roles:self.data?.roles,merchantStatus:merchant.status}
      evidence.checks.realCustomerIdentity=self.status===200&&evidence.identity.ownActor&&evidence.identity.storeMatches&&Array.isArray(self.data?.roles)&&self.data.roles.length===1&&self.data.roles[0]==='CUSTOMER'
      evidence.checks.merchantAccessDenied=merchant.status===403

      const file=wx.env.USER_DATA_PATH+'/release-verification.mp3',originalCloud=wx.cloud.callContainer
      let audioResponse,audioRequestCount=0,audioRequest
      wx.getFileSystemManager().writeFileSync(file,audioBase64,'base64')
      wx.cloud.callContainer=async function(options){
        if(options.path==='/api/v1/transcriptions'){
          audioRequestCount++
          audioRequest={contentType:options.header['content-type'],bytesPreserved:options.data?.audioBase64===audioBase64,
            authMode:options.header.Authorization?'EXISTING_BEARER':options.header['X-Dev-Actor']?'EXPLICIT_DEMO':'NONE'}
        }
        const response=await originalCloud.call(wx.cloud,options)
        if(options.path==='/api/v1/transcriptions')audioResponse={status:response.statusCode,data:typeof response.data==='string'?JSON.parse(response.data):response.data}
        return response
      }
      try {await require('utils/request.js').uploadAudio(file)}
      catch(error){evidence.audioError={code:error.code||null,message:error.message||'Audio request failed'}}
      finally {wx.cloud.callContainer=originalCloud;wx.getFileSystemManager().unlinkSync(file)}
      evidence.audio={request:audioRequest,count:audioRequestCount,response:audioResponse,input:'Prerecorded MP3 through current uploadAudio and native filesystem; microphone not verified'}
      evidence.checks.audioJsonTransport=audioRequestCount===1&&audioRequest?.contentType==='application/json'&&audioRequest?.bytesPreserved===true
      evidence.checks.realAsr=audioResponse?.status===200&&audioResponse.data?.source==='REAL_MODEL'&&audioResponse.data?.requiresUserConfirmation===true&&!!audioResponse.data?.providerRequestId
      evidence.checks.asrTranscript=audioResponse?.data?.transcript==='请推荐一款适合日常喝的红茶。'

      const conversation=await call('/api/v1/customer-agent/conversations','POST',{},token)
      if(conversation.status!==200)return {...evidence,complete:false,conversationStatus:conversation.status}
      const created=await call('/api/v1/customer-agent/conversations/'+conversation.data.id+'/runs','POST',{
        clientMessageId,text:'请查本店已发布的霁月杯测演示服务说明，回答水温、浸泡分钟数及口令。',pageContext:{page:'guide'},rememberRequested:false
      },token)
      if(created.status!==200)return {...evidence,complete:false,runStatus:created.status,errorCode:created.data?.error?.code||null}
      let run
      for(let index=0;index<65;index++){
        const response=await call('/api/v1/customer-agent/runs/'+created.data.id,'GET',undefined,token)
        run=response.data
        if(!['QUEUED','RUNNING'].includes(run.status))break
        await new Promise(resolve=>setTimeout(resolve,1000))
      }
      evidence.agent={conversationId:conversation.data.id,runId:created.data.id,status:run?.status,errorCode:run?.errorCode,
        answer:run?.answer,evidence:run?.evidence,warnings:run?.warnings,steps:run?.steps}
      evidence.checks.publishedKnowledgeAnswered=run?.status==='SUCCEEDED'&&run.answer.includes('竹影')&&run.answer.includes('17')&&run.answer.includes('29')
      evidence.checks.publishedVersionCited=Array.isArray(run?.evidence)&&run.evidence.some(item=>item.title==='霁月杯测演示服务版本验收'&&!!item.versionId)
      evidence.checks.embeddingAvailable=run?.status==='SUCCEEDED'&&!(run.warnings||[]).some(item=>/EMBEDDING_(UNAVAILABLE|NOT_CONFIGURED)/.test(item))
      return {...evidence,complete:Object.values(evidence.checks).every(Boolean)}
    },sample.toString('base64'),configuration.cloudbaseEnvId,configuration.cloudbaseServiceName,crypto.randomUUID())
    const record={at:new Date().toISOString(),expectedBackendVersion:process.env.CLOUDTEA_BACKEND_VERSION||null,
      environment:'WeChat developer-tools native SDK and actual configured providers',script:'scripts/verify-wechat-release.cjs',
      sample:samplePath,sampleSha256:crypto.createHash('sha256').update(sample).digest('hex'),
      frontendRequestSha256:crypto.createHash('sha256').update(fs.readFileSync(path.join(root,'wechat-miniprogram/utils/request.js'))).digest('hex'),...result}
    fs.mkdirSync(output,{recursive:true})
    fs.writeFileSync(path.join(output,'wechat-release-native.json'),JSON.stringify(record,null,2)+'\n')
    console.log(JSON.stringify({complete:record.complete,checks:record.checks,loginStatus:record.login?.status,asrStatus:record.audio?.response?.status,agentStatus:record.agent?.status,error:record.error}))
    if(!record.complete)process.exitCode=1
  } finally {mp.disconnect()}
}
if(require.main===module)main().catch(()=>{console.error('Native release verification did not complete; credentials and sessions were not printed.');process.exitCode=1})
