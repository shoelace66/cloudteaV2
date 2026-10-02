const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict')
const root=path.resolve(__dirname,'../wechat-miniprogram'),app=JSON.parse(fs.readFileSync(path.join(root,'app.json'),'utf8'))
assert.equal(new Set(app.pages).size,app.pages.length,'duplicate registered page')
for(const item of app.tabBar.list)assert(app.pages.includes(item.pagePath),`unregistered tab ${item.pagePath}`)
const known=new Set(['swiper','swiper-item','canvas','view','text','button','input','textarea','navigator','scroll-view','slider','switch','picker','image','block','form','label','checkbox','checkbox-group','radio','radio-group','rich-text'])
const globalComponents=app.usingComponents||{}
const components=Object.values(globalComponents).map(component=>component.replace(/^\//,''))
for(const page of app.pages){const config=JSON.parse(fs.readFileSync(path.join(root,page+'.json'),'utf8'));for(const component of Object.values(config.usingComponents||{})){const local=component.startsWith('/')?component.slice(1):path.relative(root,path.resolve(root,path.dirname(page),component));if(!components.includes(local))components.push(local)}}
if(app.tabBar.custom)components.push('custom-tab-bar/index')
for(const page of [...app.pages,...components]){
 for(const ext of ['js','json','wxml','wxss'])assert(fs.existsSync(path.join(root,page+'.'+ext)),`${page}.${ext} missing`)
 const js=fs.readFileSync(path.join(root,page+'.js'),'utf8'),wxml=fs.readFileSync(path.join(root,page+'.wxml'),'utf8')
 new vm.Script(js,{filename:page+'.js'});const pageConfig=JSON.parse(fs.readFileSync(path.join(root,page+'.json'),'utf8'))
 const allowed=new Set([...known,...Object.keys(globalComponents),...Object.keys(pageConfig.usingComponents||{})])
 assert(!/\?{3,}|\uFFFD/.test(js+wxml),`${page}: damaged text encoding`)
 for(const [expression]of wxml.matchAll(/\{\{[\s\S]*?\}\}/g))assert(!/&(amp|lt|gt);/.test(expression),`${page}: use literal operators in WXML expressions, not HTML entities`)
 for(const [,tag]of wxml.matchAll(/<\/?([a-z][a-z0-9-]*)\b/g))assert(allowed.has(tag),`${page}: unsupported component ${tag}`)
 for(const [,handler]of wxml.matchAll(/(?:bind|catch)(?:tap|input|change|submit|confirm|touchmove|chooseavatar|blur|error)="([\w]+)"/g))assert(new RegExp('\\b'+handler+'\\s*\\(').test(js),`${page}: missing event handler ${handler}`)
 for(const [,target]of wxml.matchAll(/url="(\/pages\/[^?"{]+)/g))assert(app.pages.includes(target.slice(1)),`${page}: missing target ${target}`)
 for(const [,target]of js.matchAll(/url\s*:\s*['"`](\/pages\/[a-z0-9-]+\/index)/g))assert(app.pages.includes(target.slice(1)),`${page}: missing JavaScript navigation target ${target}`)
}
if(globalComponents['customer-agent'])for(const page of app.pages)assert.equal((fs.readFileSync(path.join(root,page+'.wxml'),'utf8').match(/<customer-agent\b/g)||[]).length,1,`${page}: must mount exactly one customer-agent`)
const files=fs.readdirSync(root,{recursive:true}).filter(x=>x.endsWith('.js'))
for(const file of fs.readdirSync(root,{recursive:true}).filter(x=>x.endsWith('.wxss'))){
 const css=fs.readFileSync(path.join(root,file),'utf8')
 for(const [,selector] of css.replace(/\/\*[\s\S]*?\*\//g,'').matchAll(/(?:^|[{}])\s*([^{}]+)\{/g))assert(!/(?:^|[\s>+,~])\*(?:$|[\s>+,~])/.test(selector),`${file}: WXSS does not support universal selectors`)
 for(const [,target]of css.matchAll(/@import\s+["']([^"']+)["']/g))assert(fs.existsSync(path.resolve(path.dirname(path.join(root,file)),target)),`${file}: missing stylesheet ${target}`)
}
for(const file of files)new vm.Script(fs.readFileSync(path.join(root,file),'utf8'),{filename:file})
console.log(`PASS: ${app.pages.length} pages, ${files.length} JavaScript files, WXML components/events/routes and encoding`)
