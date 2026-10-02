const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const root=path.resolve(__dirname,'../wechat-miniprogram')
const read=file=>fs.readFileSync(path.join(root,file),'utf8')
const avatarUrl='/api/v1/public/avatars/12345678-1234-1234-1234-123456789abc'
const png='iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a1ZkAAAAASUVORK5CYII='
function mount(name,options={}){
 const calls=[],navigations=[],selected=[]
 const app={globalData:{apiBaseUrl:'https://tea.example',accessToken:'account-a',tenantId:'tenant',storeId:'store-a',scopeVersion:1,...options.globalData},resetCustomerAgent(){this.globalData.customerProfile=null},async login(){this.globalData.accessToken='wechat-session'}}
 const wx={navigateTo:r=>navigations.push(r.url),switchTab:r=>navigations.push(r.url),getStorageSync:()=>false,removeStorageSync(){},getFileSystemManager:()=>({readFile:input=>options.readFile?options.readFile(input):input.success({data:options.base64??png})}),chooseMedia:input=>selected.push(input)}
 let page
 const context=vm.createContext({getApp:()=>app,wx,console,setTimeout,clearTimeout,Page:definition=>{page=definition;page.data=structuredClone(page.data);page.setData=values=>{for(const [key,value]of Object.entries(values)){const parts=key.replace(/\[(\d+)\]/g,'.$1').split('.');let target=page.data;while(parts.length>1){const part=parts.shift();target=target[part]??=(/^\d+$/.test(parts[0])?[]:{})}target[parts[0]]=value}}}})
 const cache=new Map()
 function load(file){file=path.resolve(file);if(cache.has(file))return cache.get(file);const module={exports:{}};cache.set(file,module.exports);const requireLocal=name=>{if(name.endsWith('/request')||name==='./request')return {request:async input=>{calls.push(input);if(options.respond)return options.respond(input);if(input.url==='/api/v1/me/profile/avatar')return {avatarUrl};if(input.url==='/api/v1/me/profile')return {display_name:'已保存昵称',avatar_url:avatarUrl,wechat_bound:true};return []}};return load(path.resolve(path.dirname(file),name+'.js'))};const fn=vm.runInContext('(function(require,module,exports){'+fs.readFileSync(file,'utf8')+'\n})',context,{filename:file});fn(requireLocal,module,module.exports);cache.set(file,module.exports);return module.exports}
 const avatar=load(path.join(root,'utils/avatar.js'))
 if(name)load(path.join(root,'pages',name,'index.js'))
 return {page,app,calls,navigations,selected,avatar}
}
test('avatar uploads detected bytes as JSON even when the temporary path has no extension',async()=>{
 const m=mount();const result=await m.avatar.uploadAvatar('wxfile://temporary-opaque-path');assert.equal(result.avatarUrl,avatarUrl)
 assert.equal(m.calls.length,1);assert.equal(m.calls[0].url,'/api/v1/me/profile/avatar');assert.equal(m.calls[0].method,'POST')
 assert.equal(m.calls[0].data.imageBase64,png);assert.equal(m.calls[0].data.mediaType,'image/png');assert(!JSON.stringify(m.calls[0].data).includes('wxfile'))
 assert.equal(m.avatar.avatarSource(avatarUrl),'https://tea.example'+avatarUrl);assert.equal(m.avatar.avatarSource('wxfile://temporary'),'')
})
test('bad and oversized images do not write; account changes during file reading cannot upload to the new identity',async()=>{
 for(const base64 of ['',Buffer.from('<svg/>').toString('base64'),'iVBORw0KGgo'+'A'.repeat(2*1024*1024*4/3)]){const m=mount(null,{base64});await assert.rejects(m.avatar.uploadAvatar('tmp'));assert.equal(m.calls.length,0)}
 let complete;const m=mount(null,{readFile:input=>complete=input.success});const pending=m.avatar.uploadAvatar('tmp');m.app.globalData.accessToken='another-account';complete({data:png});await assert.rejects(pending,/登录状态/);assert.equal(m.calls.length,0)
})
test('personal page loads only profile and saves the form nickname without a temporary avatar URL',async()=>{
 const m=mount('personal');await m.page.onShow();assert.deepEqual(m.calls.map(c=>c.url),['/api/v1/me/profile']);assert.equal(m.page.data.profile.avatarSrc,'https://tea.example'+avatarUrl)
 m.page.name({detail:{value:'旧输入'}});await m.page.save({detail:{value:{nickname:'  微信昵称  '}}});assert.equal(m.calls[1].data.displayName,'微信昵称');assert(!('avatarUrl'in m.calls[1].data));assert.equal(m.app.globalData.customerProfile.avatar_url,avatarUrl)
})
test('chooseAvatar waits for a real callback and only replaces the displayed avatar after persistence succeeds',async()=>{
 let resolveUpload;const m=mount('personal',{respond:input=>new Promise(resolve=>resolveUpload=resolve)});m.page.setData({profile:{display_name:'茶友',avatar_url:'/old'}})
 await m.page.chooseAvatar({detail:{}});assert.equal(m.calls.length,0);assert.equal(m.page.data.notice,'')
 const pending=m.page.chooseAvatar({detail:{avatarUrl:'wxfile://chosen'}});await new Promise(resolve=>setImmediate(resolve));assert.equal(m.page.data.uploading,true);assert.equal(m.page.data.profile.avatar_url,'/old');assert.equal(m.page.data.notice,'')
 resolveUpload({avatarUrl});await pending;assert.equal(m.page.data.profile.avatar_url,avatarUrl);assert.match(m.page.data.notice,/保存/);assert.equal(m.page.data.uploading,false)
})
test('camera and album are available, cancellation is quiet, failed upload preserves the saved avatar',async()=>{
 const m=mount('personal',{respond:async()=>{throw new Error('图片未通过检查')}});m.page.setData({profile:{display_name:'茶友',avatar_url:'/old'}})
 m.page.choosePhoto();assert.deepEqual(Array.from(m.selected[0].sourceType),['camera','album']);assert.deepEqual(Array.from(m.selected[0].mediaType),['image']);m.selected[0].fail({errMsg:'chooseMedia:fail cancel'});assert.equal(m.page.data.error,'')
 await m.page.upload('wxfile://chosen');assert.equal(m.page.data.profile.avatar_url,'/old');assert.equal(m.page.data.notice,'');assert.match(m.page.data.error,/未通过/)
})
test('late personal responses after account change never populate or cache private profile data',async()=>{
 let complete;const m=mount('personal',{respond:()=>new Promise(resolve=>complete=resolve)});const pending=m.page.onShow();m.app.globalData.accessToken='different';complete({display_name:'Previous person',avatar_url:avatarUrl});await pending;assert.equal(m.page.data.profile.display_name,'');assert.equal(m.app.globalData.customerProfile,undefined)
})
test('changing account clears previously loaded profile, drafts and saved snapshot before a failed reload',async()=>{
 let fail=false;const m=mount('personal',{respond:()=>{if(fail)throw new Error('暂不可用');return {display_name:'Previous person',avatar_url:avatarUrl}}});await m.page.onShow();m.page.setData({username:'private-name',password:'private-password',currentPassword:'old-secret',notice:'Old notice',uploading:true,saving:true});m.app.globalData.accessToken='account-b';fail=true;await m.page.onShow()
 assert.equal(m.page.data.profile.display_name,'');assert.equal(m.page.data.profile.avatar_url,'');assert.equal(m.page.savedProfile,null);for(const key of ['username','password','currentPassword','notice'])assert.equal(m.page.data[key],'');assert.equal(m.page.data.uploading,false);assert.equal(m.page.data.saving,false);assert.match(m.page.data.error,/暂不可用/)
})
test('a password binding response from a prior account cannot overwrite the current account form or notices',async()=>{
 for(const outcome of ['success','failure']){let complete;const m=mount('personal',{respond:input=>input.url==='/api/v1/me/password'?new Promise((resolve,reject)=>complete=outcome==='success'?resolve:reject):{display_name:'茶友',avatar_url:''}});await m.page.onShow();m.page.setData({username:'a',password:'a-password'});const pending=m.page.bind();m.app.globalData.accessToken='account-b';await m.page.onShow();m.page.setData({password:'b-draft',notice:'B notice',saving:true});complete(outcome==='success'?{}:new Error('A error'));await pending;assert.equal(m.page.data.password,'b-draft');assert.equal(m.page.data.notice,'B notice');assert.equal(m.page.data.error,'');assert.equal(m.page.data.saving,true)}
})
test('profile refresh displays the actual saved identity and has separate assets/library navigation',async()=>{
 const m=mount('profile',{globalData:{demoMode:true}});await m.page.onShow();assert.equal(m.page.data.loggedIn,true);assert.equal(m.page.data.profile.display_name,'已保存昵称');assert.equal(m.page.data.profile.avatarSrc,'https://tea.example'+avatarUrl)
 for(const method of ['goFavorites','goHistory','goPoints','goMembership'])m.page[method]();assert.deepEqual(m.navigations,['/pages/favorites/index','/pages/history/index','/pages/points/index','/pages/membership/index'])
 const template=read('pages/profile/index.wxml');assert.match(template,/loggedIn\?\(profile.wechat_bound/);assert.match(template,/membership.levelText/)
})
test('a failed order counter does not hide the signed-in nickname and avatar',async()=>{
 const m=mount('profile',{respond:input=>{if(input.url==='/api/v1/orders')throw new Error('订单暂不可用');if(input.url==='/api/v1/me/profile')return {display_name:'独立资料',avatar_url:avatarUrl};return []}});await m.page.onShow();assert.equal(m.page.data.profile.display_name,'独立资料');assert.equal(m.page.data.profile.avatarSrc,'https://tea.example'+avatarUrl);assert.match(m.page.data.error,/订单/)
})
test('profile resets old account assets before reload and uses the same effective coupon count as the coupon page',async()=>{
 const end=new Date(Date.now()+3600000).toISOString(),start=new Date(Date.now()+1800000).toISOString();let pending=false,complete=[];const m=mount('profile',{respond:input=>{if(pending)return new Promise(resolve=>complete.push(resolve));if(input.url==='/api/v1/me/coupons')return [{status:'AVAILABLE',ends_at:end},{status:'AVAILABLE',ends_at:end,campaign_status:'ENDED'},{status:'AVAILABLE',starts_at:start,ends_at:end}];if(input.url==='/api/v1/me/membership')return {pointsBalance:123};return []}});await m.page.onShow();assert.equal(m.page.data.couponCount,1);assert.equal(m.page.data.membership.pointsBalance,123)
 pending=true;m.app.globalData.accessToken='b';const load=m.page.onShow();assert.equal(m.page.data.membership,null);assert.equal(m.page.data.couponCount,0);assert.equal(m.page.data.profile,null);for(const done of complete)done([]);await load
})
test('favorites and history retain unavailable products with visual fallback and prevent invalid navigation',async()=>{
 const rows=[{product_id:'good',name:'红茶',product_type:'TEA',price_fen:12800,sku_id:'sku-good',can_view:true,viewed_at:'2026-10-02T01:02:00Z'},{product_id:'gone',name:'已下架礼盒',product_type:'GIFT',product_status:'WITHDRAWN',sku_id:null,can_view:false,viewed_at:'2026-10-01T01:02:00Z'}]
 for(const name of ['favorites','history']){const m=mount(name,{respond:()=>rows});await m.page.onShow();assert.equal(m.page.data.items.length,2);assert.match(m.page.data.items[0].image,/black-tea/);assert.match(m.page.data.items[1].image,/tea-gift-box/);assert.equal(m.page.data.items[1].canView,false);assert.match(m.page.data.items[0].timeText,/2026-10-02/)
  m.page.open({currentTarget:{dataset:{id:'gone'}}});assert.equal(m.navigations.length,0);m.page.open({currentTarget:{dataset:{id:'good'}}});assert.deepEqual(m.navigations,['/pages/product/index?sku=sku-good']);m.app.globalData.storeId='another';m.page.open({currentTarget:{dataset:{id:'good'}}});assert.equal(m.navigations.length,1)}
})
test('removing a favorite refreshes its separate list and stale history is suppressed on scope change',async()=>{
 let removed=false;const m=mount('favorites',{respond:input=>{if(input.method==='DELETE'){removed=true;return {}}return removed?[]:[{product_id:'good',name:'茶',sku_id:'sku',can_view:true}]}});await m.page.onShow();await m.page.remove({currentTarget:{dataset:{id:'good'}}});assert(removed);assert.equal(m.page.data.items.length,0)
 let complete;const h=mount('history',{respond:()=>new Promise(resolve=>complete=resolve)});const pending=h.page.onShow();h.app.globalData.accessToken='other';complete([{product_id:'private',can_view:true,sku_id:'sku'}]);await pending;assert.equal(h.page.data.items.length,0)
})
test('personal form uses WeChat profile capability and independent lists keep image before information with subtle timestamps',()=>{
 const personal=read('pages/personal/index.wxml');assert.match(personal,/open-type="chooseAvatar"/);assert.match(personal,/type="nickname"/);assert(!/收藏|最近浏览|avatar_url.*bindinput|https.*头像/.test(personal))
 for(const page of ['favorites','history']){const markup=read(`pages/${page}/index.wxml`);assert(markup.indexOf('library-image')<markup.indexOf('library-info'))}
 assert.match(read('pages/history/index.wxml'),/class="library-time"/);assert.match(read('pages/favorites/index.wxss'),/\.library-time\{[^}]*font-size:21rpx;[^}]*color:#92988c/)
})
