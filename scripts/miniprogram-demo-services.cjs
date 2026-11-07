// Add reusable demo service data without deleting existing records.
const base=process.env.CLOUDTEA_DEMO_API||'https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com';
const title='知茶智坊演示品鉴会 · 红茶与乌龙';
async function api(url,body){const response=await fetch(base+url,{method:body?'POST':'GET',headers:{'content-type':'application/json','X-Dev-Actor':'owner'},body:body?JSON.stringify(body):undefined});const result=await response.json();if(!response.ok)throw new Error(JSON.stringify(result));return result}
(async()=>{
 const events=await api('/api/v1/merchant/tasting-events');
 let event=events.find(e=>e.title===title&&new Date(e.starts_at)>new Date()&&['DRAFT','PUBLISHED'].includes(e.status));
 if(!event){const startsAt=new Date(Date.now()+3*86400000);event=await api('/api/v1/merchant/tasting-events',{title,description:'供微信模拟器与比赛演示复用，体验门店已上架的红茶、乌龙及冲泡服务。',startsAt:startsAt.toISOString(),endsAt:new Date(+startsAt+3600000).toISOString(),capacity:8,waitlistEnabled:true})}
 if(event.status==='DRAFT')event=await api('/api/v1/merchant/tasting-events/'+event.id+'/publish',{});
 console.log(JSON.stringify({eventId:event.id,title,status:event.status}));
})().catch(e=>{console.error(e.message);process.exitCode=1});
