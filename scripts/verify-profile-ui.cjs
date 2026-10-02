// Optional development dependency: miniprogram-automator. This is fixture-only native UI QA; it never writes API data.
const fs=require('node:fs'),path=require('node:path')
const root=path.resolve(__dirname,'..'),output=path.join(root,'docs/validation/user-feedback-20261002')
const {visual}=require('../wechat-miniprogram/utils/presentation')
const {couponView,membershipView,ledgerView}=require('../wechat-miniprogram/utils/benefits')
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms))
const membership=membershipView({status:'ACTIVE',levelText:'知茶客',pointsBalance:286,adjustmentDebt:0,growthFen:128000,nextLevelText:'雅集会员',nextLevelAtFen:200000,remainingGrowthFen:72000,checkInPoints:5,checkedInToday:false,ruleVersion:'VERIFIED_NET_PAID_V2'})
const coupons=[couponView({id:'fixture-coupon',name:'茶香相伴 · 满百元茶礼券',status:'AVAILABLE',discount_fen:1000,threshold_fen:10000,ends_at:'2027-01-01T00:00:00Z',campaign_status:'ACTIVE'})]
const campaigns=[{id:'fixture-exchange',name:'积分茶礼 · 满两百元减二十',points_cost:100,discount_fen:2000,threshold_fen:20000,ends_at:'2027-01-01T00:00:00Z'}, {id:'fixture-shortfall',name:'好茶分享 · 满三百元减五十',points_cost:500,discount_fen:5000,threshold_fen:30000,ends_at:'2027-01-01T00:00:00Z'}].map(item=>couponView(item,membership.pointsBalance))
const items=[{product_id:'fixture-tea',name:'云南蜜香红茶 · 山间慢焙好时光',product_type:'TEA',tea_type:'红茶',sku_name:'100g 精选罐装',sku_id:'fixture-sku',price_fen:12800,canView:true}, {product_id:'fixture-pot',name:'山水白瓷盖碗',product_type:'TEAWARE',sku_name:'110ml 白瓷',sku_id:'fixture-pot-sku',price_fen:8900,canView:true}, {product_id:'fixture-gift',name:'四季茶礼盒',product_type:'GIFT',sku_name:'组合礼盒',sku_id:null,canView:false,statusText:'商品已下架'}].map(item=>({...visual(item),timeText:'2026-10-02 20:30'}))
const fixtures={
 profile:{loggedIn:true,demo:false,profile:{display_name:'茶友',wechat_bound:true,avatar_url:null,avatarSrc:''},membership,couponCount:1,orders:0,bookings:0,preferences:0,pendingOrders:0,shippingOrders:0,reduced:true,error:''},
 personal:{profile:{display_name:'云茶体验茶友',wechat_bound:true,avatar_url:null,avatarSrc:'/assets/visual/black-tea.png'},loading:false,saving:false,uploading:false,error:'',notice:'',username:'',password:'',currentPassword:''},
 favorites:{items,loading:false,error:'',removing:''},history:{items,loading:false,error:''},
 coupons:{authenticated:true,coupons,visibleCoupons:coupons,availableCount:1,campaigns:[couponView({id:'fixture-free',name:'初见茶礼 · 门店欢迎券',points_cost:0,discount_fen:500,threshold_fen:5000,ends_at:'2027-01-01T00:00:00Z'})],filter:'AVAILABLE',loading:false,error:''},
 points:{authenticated:true,membership,campaigns,ledger:[ledgerView({id:'fixture-ledger',reason:'DAILY_CHECK_IN',points:5,created_at:'2026-10-01T08:00:00Z',debt_change:0})],hasMore:false,loading:false,busy:false,error:'',notice:'',claimingId:''},
 membership:{authenticated:true,membership,loading:false,error:''}
}
async function main(){
 const mp=await require('miniprogram-automator').connect({wsEndpoint:process.env.WECHAT_AUTOMATION_WS||'ws://127.0.0.1:9426'})
 fs.mkdirSync(output,{recursive:true});const checks=[],exceptions=[];mp.on('exception',e=>exceptions.push(String(e.message||e)))
 let installed=false
 try{
  await mp.evaluate(()=>{const app=getApp();if(app.__profileUiOriginal)throw Error('A UI QA session is already running');app.__profileUiOriginal={...app.globalData};Object.assign(app.globalData,{apiTransport:'http',apiBaseUrl:'http://127.0.0.1:1',accessToken:'',demoMode:false,customerProfile:null,customerProfileScope:''});app.resetCustomerAgent();return true});installed=true
  for(const [name,data]of Object.entries(fixtures)){
   const page=name==='profile'?await mp.switchTab('/pages/profile/index'):await mp.reLaunch('/pages/'+name+'/index')
   await delay(300)
   // Prevent any late local connection failure from replacing this explicitly synthetic visual fixture.
   await mp.evaluate(()=>{const p=getCurrentPages().slice(-1)[0];for(const key of ['generation','loadGeneration','sequence'])p[key]=(p[key]||0)+1;return true})
   await page.setData(data);await delay(250)
   const dimensions=await mp.evaluate(()=>new Promise(resolve=>{const q=getCurrentPages().slice(-1)[0].createSelectorQuery();q.select('.page').boundingClientRect();for(const selector of ['.library-image','.library-info','.library-time','.coupon','.coupon-body','.member-complete','.avatar-choice','.photo-button'])q.selectAll(selector).boundingClientRect();q.exec(result=>resolve({viewport:wx.getWindowInfo().windowWidth,page:result[0],images:result[1],info:result[2],times:result[3],coupons:result[4],couponBodies:result[5],profilePrompt:result[6],avatarChoices:result[7],photoChoices:result[8]}))}))
   const check=(description,passed)=>{checks.push({page:name,description,passed:!!passed});if(!passed)throw Error(name+': '+description)}
   check('page stays within native viewport',dimensions.page&&dimensions.page.left>=-1&&dimensions.page.right<=dimensions.viewport+1)
   if(name==='favorites'||name==='history'){check('all three saved products render including unavailable record',dimensions.images.length===3&&dimensions.info.length===3);check('every row has image left, information right with no horizontal overflow',dimensions.images.every((image,i)=>image.right<=dimensions.info[i].left+1&&dimensions.info[i].right<=dimensions.viewport+1));if(name==='history')check('every history row includes a browse timestamp',dimensions.times.length===3)}
   if(name==='profile')check('new WeChat account sees prominent profile-completion entry',dimensions.profilePrompt.length===1)
   if(name==='personal')check('avatar and camera/album controls are visible touch targets',dimensions.avatarChoices[0]?.width>=44&&dimensions.avatarChoices[0]?.height>=44&&dimensions.photoChoices[0]?.height>=40)
   if(name==='coupons')check('both saved and claimable coupon cards fit the viewport',dimensions.coupons.length===2&&dimensions.couponBodies.every(item=>item.right<=dimensions.viewport+1))
   await mp.screenshot({path:path.join(output,'ui-'+name+'.png')})
   console.log('PASS native fixture UI '+name)
  }
  checks.push({description:'no native runtime exceptions',passed:exceptions.length===0});if(exceptions.length)throw Error('Native runtime exceptions')
 }finally{
  if(installed)await mp.evaluate(()=>{const app=getApp();if(app.__profileUiOriginal){Object.assign(app.globalData,app.__profileUiOriginal);delete app.__profileUiOriginal;app.resetCustomerAgent()}return true}).catch(()=>{})
  fs.writeFileSync(path.join(output,'profile-native-ui.json'),JSON.stringify({at:new Date().toISOString(),script:'scripts/verify-profile-ui.cjs',source:'Explicit synthetic UI fixtures rendered by WeChat developer tools; API switched to closed local port during capture; original in-memory settings restored. No API mutation or persistent session write.',physicalDeviceVerified:false,backendVerified:false,checks,exceptions},null,2))
  if(installed)await mp.switchTab('/pages/profile/index').catch(()=>{})
  mp.disconnect()
 }
}
main().catch(error=>{console.error(error.message);process.exitCode=1})
