// Deployed HTTP smoke using the explicit demo customer. No payment or order is created.
const fs=require('node:fs')
const path=require('node:path')
const {createHash}=require('node:crypto')
const {deflateSync}=require('node:zlib')
const {spawnSync}=require('node:child_process')
const config=require('../wechat-miniprogram/config')
const root=path.resolve(__dirname,'..')
const uuid=/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i
const paidFixture='84000000-0000-0000-0000-000000000002'
const hash=bytes=>createHash('sha256').update(bytes).digest('hex')

function httpApi(base){
  return (route,method='GET',body,publicAsset=false)=>{
    const args=['--silent','--show-error','--max-time','30','--request',method,'--header',publicAsset?'Accept: image/jpeg':'Accept: application/json']
    if(!publicAsset)args.push('--header','X-Dev-Actor: customer','--header','Content-Type: application/json')
    if(body!==undefined)args.push('--data-binary','@-')
    args.push('--write-out','\n%{http_code}\n%{content_type}',base+route)
    const response=spawnSync(process.platform==='win32'?'curl.exe':'curl',args,{input:body===undefined?undefined:JSON.stringify(body),windowsHide:true,timeout:35000,maxBuffer:4*1024*1024})
    // Do not print curl stderr, payloads, credentials or private profile fields.
    if(response.error||response.status!==0)throw Error('HTTP transport failed; no mutation was automatically retried')
    const contentLine=response.stdout.lastIndexOf(10),statusLine=response.stdout.lastIndexOf(10,contentLine-1)
    const status=Number(response.stdout.subarray(statusLine+1,contentLine).toString('ascii'))
    if(status<200||status>=300)throw Error('Endpoint returned HTTP '+status+'; no response body is retained')
    const bytes=response.stdout.subarray(0,statusLine),contentType=response.stdout.subarray(contentLine+1).toString('ascii').split(';')[0].trim().toLowerCase()
    if(publicAsset)return {bytes,contentType,status}
    if(contentType!=='application/json')throw Error('API returned non-JSON content, possibly an HTML fallback')
    try{return JSON.parse(bytes.toString('utf8'))}catch{throw Error('API body is not valid JSON')}
  }
}

function syntheticPng(){
  // Code-generated 24 x 24 tea-green tile; no personal image is read or saved.
  const width=24,height=24,raw=Buffer.alloc(height*(1+width*3))
  for(let y=0;y<height;y++)for(let x=0;x<width;x++){const offset=y*(1+width*3)+1+x*3;const color=(x+y)%8<4?[43,87,64]:[216,204,162];for(let c=0;c<3;c++)raw[offset+c]=color[c]}
  const crc=bytes=>{let value=0xffffffff;for(const byte of bytes){value^=byte;for(let i=0;i<8;i++)value=(value>>>1)^((value&1)?0xedb88320:0)}return (value^0xffffffff)>>>0}
  const chunk=(type,data)=>{const name=Buffer.from(type),size=Buffer.alloc(4),checksum=Buffer.alloc(4);size.writeUInt32BE(data.length);checksum.writeUInt32BE(crc(Buffer.concat([name,data])));return Buffer.concat([size,name,data,checksum])}
  const header=Buffer.alloc(13);header.writeUInt32BE(width,0);header.writeUInt32BE(height,4);header[8]=8;header[9]=2
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),chunk('IDAT',deflateSync(raw)),chunk('IEND',Buffer.alloc(0))])
}

function jpegDimensions(bytes){
  if(bytes.length<8||bytes[0]!==0xff||bytes[1]!==0xd8||bytes.at(-2)!==0xff||bytes.at(-1)!==0xd9)return null
  for(let position=2;position+3<bytes.length;){
    if(bytes[position]!==0xff)return null
    while(bytes[position]===0xff)position++
    const marker=bytes[position++];if(marker===0xda||marker===0xd9)return null
    if(marker===0x01||(marker>=0xd0&&marker<=0xd7))continue
    const length=bytes.readUInt16BE(position);if(length<2||position+length>bytes.length)return null
    if([0xc0,0xc1,0xc2,0xc3,0xc5,0xc6,0xc7,0xc9,0xca,0xcb,0xcd,0xce,0xcf].includes(marker)&&length>=8)return {height:bytes.readUInt16BE(position+3),width:bytes.readUInt16BE(position+5)}
    position+=length
  }
  return null
}

function wallet(m){return {status:m.status,level:m.level,levelText:m.levelText,pointsBalance:m.pointsBalance,adjustmentDebt:m.adjustmentDebt,growthFen:m.growthFen,checkedInToday:m.checkedInToday,ruleVersion:m.ruleVersion}}
function expectedLevel(growth){return growth>=200000?'TEA_MASTER':growth>=50000?'TEA_REGULAR':'TEA_FRIEND'}

function main(){
  if(process.argv.includes('--help')){
    console.log('node scripts/verify-feedback-benefits.cjs\nCLOUDTEA_TEST_API defaults to config.apiBaseUrl. CLOUDTEA_VERIFICATION_OUTPUT selects an evidence directory (default docs/validation/user-feedback-20261002). CLOUDTEA_BACKEND_VERSION is an optional release label, not a detected version. Run only after the intended backend is published. Uses explicit X-Dev-Actor customer, checks in and replays, exchanges the seeded 200-point demo coupon and replays, and replaces the demo avatar with a code-generated 24x24 PNG. No orders/payments, private avatar files, credentials, or raw private responses are saved. Requires Node.js and curl. Writes benefits-http.json even when a check fails; never automatically retries a failed mutation.')
    return
  }
  if(process.argv.length>2)throw Error('Unknown argument; use --help')
  const base=(process.env.CLOUDTEA_TEST_API||config.apiBaseUrl).replace(/\/+$/,''),url=new URL(base)
  if(!['http:','https:'].includes(url.protocol)||url.username||url.password||url.search||url.hash||url.pathname!=='/')throw Error('CLOUDTEA_TEST_API must be an HTTP origin without credentials or query parameters')
  if(url.protocol==='http:'&&!['127.0.0.1','localhost','[::1]'].includes(url.hostname))throw Error('Non-local targets require HTTPS')
  const output=path.resolve(root,process.env.CLOUDTEA_VERIFICATION_OUTPUT||'docs/validation/user-feedback-20261002'),api=httpApi(base)
  const report={at:new Date().toISOString(),api:base,expectedBackendVersion:process.env.CLOUDTEA_BACKEND_VERSION||null,script:'scripts/verify-feedback-benefits.cjs',identity:'EXPLICIT_DEMO_CUSTOMER',
    complete:false,checks:{},mutations:{dailyCheckIn:false,firstCouponExchange:false,syntheticDemoAvatar:false},
    limits:['HTTP verification only; native WeChat rendering and physical-device behavior are checked separately','No order, payment, refund or consumer purchase is created','An already claimed seed coupon verifies replay only; the report states whether a fresh charge was exercised','The explicitly selected demo account avatar is replaced with a synthetic tile; no previous avatar is read or saved','The backend version is an operator-provided label, not a discovered build identity']}
  let stage='runtime'
  const check=(name,condition)=>{report.checks[name]=!!condition;if(!condition)throw Error('Check failed: '+name)}
  const ledger=()=>{const rows=[],seen=new Set();let cursor='';for(let page=0;page<20;page++){
    const batch=api('/api/v1/me/points-ledger'+(cursor?'?cursor='+encodeURIComponent(cursor):''));if(!Array.isArray(batch))throw Error('Points ledger did not return a list')
    for(const row of batch){if(!uuid.test(row.id)||seen.has(row.id))throw Error('Points ledger cursor returned invalid or duplicated entries');seen.add(row.id);rows.push(row)}
    if(batch.length<50)return rows;cursor=batch.at(-1).id
  }throw Error('Points ledger exceeds bounded verification scan')}
  try{
    check('explicitDemoRuntime',api('/api/v1/public/runtime').demoMode===true)
    stage='initial-membership';const initial=api('/api/v1/me/membership'),beforeLedger=ledger()
    check('membershipV3Contract',initial.ruleVersion==='PAID_DEMO_GROWTH_V3'&&initial.checkInPoints===5&&initial.checkInTimeZone==='Asia/Shanghai'&&Number.isSafeInteger(initial.pointsBalance)&&Number.isSafeInteger(initial.growthFen)&&typeof initial.levelText==='string')
    check('growthSourcesReconcile',Number.isSafeInteger(initial.demoGrowthFen)&&Number.isSafeInteger(initial.verifiedGrowthFen)&&initial.demoGrowthFen>=0&&initial.verifiedGrowthFen>=0&&initial.demoGrowthFen+initial.verifiedGrowthFen===initial.growthFen)
    check('demoSeedProvenanceVisible',beforeLedger.some(row=>row.reason==='DEMO_SEED'&&row.points===600))
    check('membershipLevelMatchesTotalGrowth',initial.level===expectedLevel(initial.growthFen))
    report.initial=wallet(initial)

    stage='daily-check-in';const first=api('/api/v1/me/points/check-in','POST',{}),afterFirst=api('/api/v1/me/membership'),firstLedger=ledger()
    report.mutations.dailyCheckIn=!first.replayed
    const added=first.replayed?0:first.balanceAdded,offset=first.replayed?0:first.debtOffset
    check('checkInCreditedAccordingToServer',first.awardedPoints===5&&Number.isSafeInteger(first.balanceAdded)&&Number.isSafeInteger(first.debtOffset)&&first.balanceAdded+first.debtOffset===5&&afterFirst.pointsBalance===initial.pointsBalance+added&&afterFirst.adjustmentDebt===initial.adjustmentDebt-offset&&afterFirst.checkedInToday===true)
    check('checkInLedgerExactlyOnce',firstLedger.length-beforeLedger.length===(first.replayed?0:1)&&firstLedger.filter(row=>row.reason==='DAILY_CHECK_IN').length-beforeLedger.filter(row=>row.reason==='DAILY_CHECK_IN').length===(first.replayed?0:1))
    const again=api('/api/v1/me/points/check-in','POST',{}),afterAgain=api('/api/v1/me/membership'),againLedger=ledger()
    check('checkInReplayDoesNotAwardAgain',again.replayed===true&&again.day===first.day&&afterAgain.pointsBalance===afterFirst.pointsBalance&&afterAgain.adjustmentDebt===afterFirst.adjustmentDebt&&againLedger.length===firstLedger.length)
    check('checkInDoesNotGrowMembership',afterAgain.growthFen===initial.growthFen&&afterAgain.level===initial.level)
    report.checkIn={day:first.day,firstWasReplay:first.replayed,awardedPoints:first.awardedPoints,balanceAdded:added,debtOffset:offset}

    stage='coupon-exchange';const campaigns=api('/api/v1/public/coupons?storeId='+encodeURIComponent(config.storeId)),campaign=campaigns.find(item=>item.id===paidFixture)
    check('paidDemoCouponAvailable',!!campaign&&campaign.points_cost===200)
    check('walletReadyForSeedExchange',afterAgain.status==='ACTIVE'&&afterAgain.adjustmentDebt===0&&(!!campaign.owned_coupon_id||afterAgain.pointsBalance>=campaign.points_cost))
    const claim=api('/api/v1/me/coupons/'+campaign.id+'/claim','POST',{}),afterClaim=api('/api/v1/me/membership'),claimLedger=ledger()
    report.mutations.firstCouponExchange=!claim.replayed
    check('exchangeDeductsExactlyTheDeclaredCost',uuid.test(claim.id)&&claim.pointsCost===campaign.points_cost&&afterClaim.pointsBalance===afterAgain.pointsBalance-(claim.replayed?0:campaign.points_cost))
    const newEntries=claimLedger.filter(row=>!againLedger.some(old=>old.id===row.id))
    check('exchangeLedgerExactlyOnce',claim.replayed?newEntries.length===0:newEntries.length===1&&newEntries[0].reason==='COUPON_EXCHANGE'&&newEntries[0].points===-campaign.points_cost)
    const replay=api('/api/v1/me/coupons/'+campaign.id+'/claim','POST',{}),afterReplay=api('/api/v1/me/membership'),replayLedger=ledger()
    check('exchangeReplayDoesNotDeductAgain',replay.replayed===true&&replay.id===claim.id&&afterReplay.pointsBalance===afterClaim.pointsBalance&&replayLedger.length===claimLedger.length)
    check('spendingPointsDoesNotLowerLevel',afterReplay.growthFen===initial.growthFen&&afterReplay.level===initial.level&&afterReplay.level===expectedLevel(afterReplay.growthFen))
    const owned=api('/api/v1/me/coupons'),matches=owned.filter(row=>row.campaign_id===campaign.id)
    check('exchangedCouponAppearsOnceInWallet',matches.length===1&&matches[0].id===claim.id&&['AVAILABLE','LOCKED','USED'].includes(matches[0].status)&&matches[0].points_cost===campaign.points_cost)
    const catalogAgain=api('/api/v1/public/coupons?storeId='+encodeURIComponent(config.storeId)).find(row=>row.id===campaign.id)
    check('couponCatalogMarksAlreadyOwned',catalogAgain?.owned_coupon_id===claim.id&&catalogAgain.owned_status===matches[0].status)
    report.exchange={pointsCost:campaign.points_cost,firstWasReplay:claim.replayed,pointsDeducted:afterAgain.pointsBalance-afterReplay.pointsBalance,ownedStatus:matches[0].status}
    report.final=wallet(afterReplay);report.ledger={beforeCount:beforeLedger.length,afterCount:replayLedger.length,checkInEntryCount:replayLedger.filter(row=>row.reason==='DAILY_CHECK_IN').length,exchangeEntryCount:replayLedger.filter(row=>row.reason==='COUPON_EXCHANGE').length}

    stage='saved-product-contracts';report.savedProducts={}
    for(const route of ['favorites','browse-history']){
      const rows=api('/api/v1/me/'+route),fields=['product_id','name','product_status','sku_id','sku_name','price_fen','can_view',route==='favorites'?'created_at':'viewed_at']
      check(route+'HasDemoFixture',Array.isArray(rows)&&rows.length>0)
      check(route+'CurrentFields',rows.every(row=>fields.every(field=>Object.hasOwn(row,field))&&typeof row.can_view==='boolean'&&(row.can_view?uuid.test(row.sku_id)&&Number.isSafeInteger(row.price_fen):row.sku_id===null)))
      report.savedProducts[route]={count:rows.length,viewableCount:rows.filter(row=>row.can_view).length}
    }

    stage='synthetic-avatar';const png=syntheticPng(),saved=api('/api/v1/me/profile/avatar','POST',{imageBase64:png.toString('base64'),mediaType:'image/png'})
    report.mutations.syntheticDemoAvatar=true
    check('avatarUploadReturnsScopedAsset',/^\/api\/v1\/public\/avatars\/[a-f0-9-]{36}$/i.test(saved.avatarUrl)&&saved.mediaType==='image/jpeg'&&saved.width===24&&saved.height===24&&/^[a-f0-9]{64}$/.test(saved.sha256))
    const asset=api(saved.avatarUrl,'GET',undefined,true),dimensions=jpegDimensions(asset.bytes)
    check('publicAvatarReturnsImageNotHtml',asset.contentType==='image/jpeg'&&dimensions?.width===24&&dimensions?.height===24)
    check('publicAvatarMatchesUploadedDigest',hash(asset.bytes)===saved.sha256)
    const profile=api('/api/v1/me/profile')
    check('profilePersistsUploadedAvatar',profile.avatar_url===saved.avatarUrl&&typeof profile.wechat_bound==='boolean'&&!Object.hasOwn(profile,'openid'))
    report.avatar={input:'CODE_GENERATED_TEA_GREEN_PNG',inputBytes:png.length,outputMediaType:asset.contentType,outputBytes:asset.bytes.length,width:dimensions.width,height:dimensions.height,syntheticOutputSha256:saved.sha256,publicRequestAuthenticated:false}
    report.complete=true;report.result='PASS'
  }catch(error){report.result='FAIL';report.error={stage,message:error.message};process.exitCode=1}
  finally{report.finishedAt=new Date().toISOString();fs.mkdirSync(output,{recursive:true});const file=path.join(output,'benefits-http.json');fs.writeFileSync(file,JSON.stringify(report,null,2)+'\n');console.log(JSON.stringify({result:report.result,checks:report.checks,report:path.relative(root,file),error:report.error||null},null,2))}
}
if(require.main===module){try{main()}catch(error){console.error(error.message);process.exitCode=1}}
module.exports={syntheticPng,jpegDimensions}
