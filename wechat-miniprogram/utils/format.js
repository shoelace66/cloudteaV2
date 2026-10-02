const names={PENDING:'待处理',READY:'待发货',SHIPPED:'待收货',PAID:'已支付',EXTERNAL_CONFIRMED:'模拟支付成功',FULFILLED:'已完成',CONFIRMED:'待到店',CHECKED_IN:'已到店',CANCELLED:'已取消',CLOSED:'已关闭',REFUNDING:'退款处理中',REFUNDED:'已退款',REQUESTED:'退款待审核',PROCESSING:'处理中',SUCCEEDED:'已完成',FAILED:'失败',OPEN:'待处理',IN_PROGRESS:'处理中',RESOLVED:'已解决',WAITLISTED:'候补中'}
function status(value){return names[value]||value}
function date(value){if(!value)return '';const d=new Date(value);const pad=x=>String(x).padStart(2,'0');return `${d.getMonth()+1}月${d.getDate()}日 ${pad(d.getHours())}:${pad(d.getMinutes())}`}
function decorate(rows){return rows.map(x=>({...x,statusText:status(x.status),paymentText:status(x.payment_status),fulfillmentText:status(x.fulfillment_status),startsText:date(x.starts_at)}))}
function confirm(title,content,editable=false){return new Promise(resolve=>wx.showModal({title,content,editable,placeholderText:editable?'请填写真实凭据或处理说明':'',success:resolve,fail:()=>resolve({confirm:false})}))}
module.exports={status,date,decorate,confirm}
