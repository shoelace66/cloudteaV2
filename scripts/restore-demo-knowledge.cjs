// Restores only the reviewed, non-product B-rule demo after an ephemeral database reset.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto')
const {spawnSync}=require('node:child_process')
const root=path.resolve(__dirname,'..')

async function restoreDemoKnowledge(api,snapshot,{checkOnly=false}={}) {
  const matches=(await api('/api/v1/merchant/knowledge')).filter(item=>item.title===snapshot.title)
  if(matches.length>1)throw Error('Multiple documents share the demo title; refusing to choose or overwrite one')
  const existing=matches[0]
  if(existing){
    if(existing.source_text!==snapshot.source_text||existing.visibility!==snapshot.visibility||(existing.product_id||null)!==(snapshot.product_id||null))
      throw Error('An existing document differs from the reviewed demo; refusing to overwrite merchant changes')
    if(!existing.active_version_id||existing.withdrawn_at||existing.status!=='PUBLISHED'||existing.active_version_id!==existing.version_id)
      throw Error('The existing demo has an unpublished or withdrawn revision; refusing to change its publication state')
    return {status:'ALREADY_PUBLISHED',documentId:existing.id,versionId:existing.active_version_id}
  }
  if(checkOnly)return {status:'MISSING'}
  const created=await api('/api/v1/merchant/knowledge',{
    title:snapshot.title,visibility:snapshot.visibility,productId:snapshot.product_id,
    content:snapshot.source_text,facts:typeof snapshot.reviewed_facts==='string'?JSON.parse(snapshot.reviewed_facts):snapshot.reviewed_facts||{}
  })
  const versionPath='/api/v1/merchant/knowledge/'+created.documentId+'/versions/'+created.versionId
  await api(versionPath+'/approve',{})
  await api(versionPath+'/publish',{})
  const verified=(await api('/api/v1/merchant/knowledge')).find(item=>item.id===created.documentId)
  if(!verified||verified.active_version_id!==created.versionId||verified.source_text!==snapshot.source_text||verified.status!=='PUBLISHED')
    throw Error('Publication did not match the restored demo; inspect its state before retrying')
  return {status:'RESTORED',documentId:created.documentId,versionId:created.versionId}
}

function httpApi(baseUrl){
  return async (route,body)=>{
    const args=['--silent','--show-error','--max-time','35','--request',body===undefined?'GET':'POST',
      '--header','X-Dev-Actor: owner','--header','Content-Type: application/json']
    if(body!==undefined)args.push('--data-binary','@-')
    args.push('--write-out','\n%{http_code}',baseUrl+route)
    const response=spawnSync(process.platform==='win32'?'curl.exe':'curl',args,{
      input:body===undefined?undefined:JSON.stringify(body),encoding:'utf8',windowsHide:true,timeout:40000,maxBuffer:4*1024*1024
    })
    if(response.error||response.status!==0)throw Error('Demo API transport failed; no mutation was automatically retried')
    const separator=response.stdout.lastIndexOf('\n'),status=Number(response.stdout.slice(separator+1))
    if(status<200||status>=300)throw Error('Demo API returned HTTP '+status+' at '+route)
    return JSON.parse(response.stdout.slice(0,separator))
  }
}

async function main(){
  if(process.argv.includes('--help')){
    console.log('node scripts/restore-demo-knowledge.cjs [--check]\nRestores the reviewed B-rule demo using explicit owner demo identity. Set CLOUDTEA_API_BASE_URL to override the CloudBase endpoint. CLOUDTEA_VERIFICATION_OUTPUT selects the evidence directory. No existing document is overwritten; failed writes are never retried automatically.')
    return
  }
  if(process.argv.slice(2).some(arg=>arg!=='--check'))throw Error('Unknown argument; use --help')
  const snapshotPath=path.join(root,'docs/validation/ai-backend-20261002/knowledge-effect-results.json')
  const source=fs.readFileSync(snapshotPath),evidence=JSON.parse(source.toString('utf8')),snapshot=evidence.finalDocument
  if(!evidence.complete||snapshot?.status!=='PUBLISHED'||snapshot.active_version_id!==snapshot.version_id||!snapshot.source_text)
    throw Error('The recorded demo is not a complete published snapshot')
  const baseUrl=(process.env.CLOUDTEA_API_BASE_URL||'https://cloudtea-api-321890-5-1413943685.sh.run.tcloudbase.com').replace(/\/+$/,'')
  const parsed=new URL(baseUrl)
  if(parsed.protocol!=='https:'||parsed.username||parsed.password||parsed.search||parsed.hash)throw Error('Use an HTTPS API origin without credentials or query parameters')
  const result=await restoreDemoKnowledge(httpApi(baseUrl),snapshot,{checkOnly:process.argv.includes('--check')})
  const output={at:new Date().toISOString(),demoOnly:true,baseUrl,snapshotSha256:crypto.createHash('sha256').update(source).digest('hex'),...result}
  if(!process.argv.includes('--check')){
    const directory=path.resolve(root,process.env.CLOUDTEA_VERIFICATION_OUTPUT||'docs/validation/release-closure-20261002')
    fs.mkdirSync(directory,{recursive:true})
    fs.writeFileSync(path.join(directory,'knowledge-restored.json'),JSON.stringify(output,null,2)+'\n')
  }
  console.log(JSON.stringify(output))
}
module.exports={restoreDemoKnowledge}
if(require.main===module)main().catch(error=>{console.error(error.message);process.exitCode=1})
