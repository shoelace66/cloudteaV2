const fs=require('node:fs');const path=require('node:path');
const base=process.env.CLOUDTEA_DEMO_API||'https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com';
const tenant='10000000-0000-0000-0000-000000000001',store='20000000-0000-0000-0000-000000000001';
const output=path.resolve(process.argv[2]||'docs/validation/miniprogram-simulator-20261001/demo-data.json');
async function api(url){const r=await fetch(base+url,{headers:{'X-Dev-Actor':'customer'}});if(!r.ok)throw new Error(url+': '+r.status);return r.json()}
(async()=>{
 const urls={stores:'/api/v1/public/stores',products:`/api/v1/public/products?tenantId=${tenant}&storeId=${store}`,cart:'/api/v1/me/cart',addresses:'/api/v1/me/addresses',coupons:'/api/v1/me/coupons',membership:'/api/v1/me/membership',points:'/api/v1/me/points-ledger',favorites:'/api/v1/me/favorites',history:'/api/v1/me/browse-history',orders:'/api/v1/orders',cabinet:'/api/v1/me/cabinet',bookings:'/api/v1/me/bookings',events:'/api/v1/tasting-events',complaints:'/api/v1/me/complaints'};
 const data={demoOnly:true,exportedAt:new Date().toISOString(),apiBaseUrl:base,tenantId:tenant,storeId:store};
 for(const [name,url]of Object.entries(urls))data[name]=await api(url);
 data.orderDetails=[];
 for(const order of data.orders){const detail={id:order.id,review:await api(`/api/v1/orders/${order.id}/review`),refunds:await api(`/api/v1/orders/${order.id}/refunds`)};if(['SHIPPED','FULFILLED'].includes(order.fulfillment_status))detail.shipment=await api(`/api/v1/orders/${order.id}/shipment`);data.orderDetails.push(detail)}
 fs.mkdirSync(path.dirname(output),{recursive:true});fs.writeFileSync(output,JSON.stringify(data,null,2)+'\n');console.log('Demo snapshot saved: '+output);
})().catch(e=>{console.error(e.message);process.exitCode=1});
