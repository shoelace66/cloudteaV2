// Local preview for the packaged merchant bundle, with a same-origin API proxy.
import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
const surface=process.argv.includes('--admin')?'admin':'merchant'
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),`../${surface}-web/dist`)
const port=Number(surface==='admin'?(process.env.ADMIN_PORT||8081):(process.env.MERCHANT_PORT||8080))
const target=new URL(process.env.CLOUDTEA_BACKEND_URL||'http://127.0.0.1:8082')
const types={'.html':'text/html; charset=utf-8','.js':'application/javascript','.css':'text/css','.svg':'image/svg+xml','.png':'image/png'}
http.createServer((req,res)=>{
  if(req.url.startsWith('/api/')){
    const upstream=http.request(new URL(req.url,target),{method:req.method,headers:{...req.headers,host:target.host}},response=>{res.writeHead(response.statusCode,response.headers);response.pipe(res)})
    upstream.setTimeout(30000,()=>upstream.destroy());upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502,{'Content-Type':'application/json'});res.end(JSON.stringify({error:{message:'后端未启动，请检查服务'}}))});req.pipe(upstream);return
  }
  let file;try{file=path.resolve(root,'.'+decodeURIComponent(new URL(req.url,'http://localhost').pathname))}catch{res.writeHead(400);res.end();return}
  if(file!==root&&!file.startsWith(root+path.sep)){res.writeHead(403);res.end();return}
  if(!fs.existsSync(file)||!fs.statSync(file).isFile())file=path.join(root,'index.html')
  if(!fs.existsSync(file)){res.writeHead(503);res.end(`Run npm ci && npm run build in ${surface}-web first.`);return}
  res.writeHead(200,{'Content-Type':types[path.extname(file)]||'application/octet-stream','X-Content-Type-Options':'nosniff'});fs.createReadStream(file).pipe(res)
}).listen(port,'127.0.0.1',()=>console.log(`${surface}: http://127.0.0.1:${port}`))
