const {date}=require('./format')
function scope(){const d=getApp().globalData;return [d.tenantId,d.storeId,d.accessToken||'',!!d.demoMode].join('|')}
function authenticated(){const d=getApp().globalData;return !!(d.accessToken||d.demoMode)}
function money(value){return (Number(value||0)/100).toFixed(2).replace(/\.00$/,'')}
function couponView(c,balance=0){
  const ended=!Number.isFinite(Date.parse(c.ends_at))||Date.parse(c.ends_at)<=Date.now()||c.campaign_status==='ENDED'
  const notStarted=!!c.starts_at&&Date.parse(c.starts_at)>Date.now(),cost=Number(c.points_cost||0)
  const status=c.status==='USED'?'USED':c.status==='LOCKED'?'LOCKED':ended?'EXPIRED':notStarted?'UPCOMING':c.status||'AVAILABLE'
  return {...c,cost,discountText:money(c.discount_fen),thresholdText:Number(c.threshold_fen)>0?'满 ¥'+money(c.threshold_fen)+' 可用':'无最低消费门槛',
    statusText:({AVAILABLE:'可使用',LOCKED:'待付款订单占用',USED:'已使用',EXPIRED:'已过期 / 已结束',UPCOMING:'尚未生效'})[status]||status,
    usable:status==='AVAILABLE',ended,owned:!!c.owned_coupon_id,shortfall:Math.max(0,cost-Number(balance||0)),
    endsText:c.ends_at?new Date(c.ends_at).getFullYear()+'年'+date(c.ends_at):'有效期以活动为准'}
}
function membershipView(m){const growth=Number(m.growthFen||0),next=Number(m.nextLevelAtFen||0);return {...m,pointsBalance:Number(m.pointsBalance??m.points_balance??0),demoGrowthEnabled:m.ruleVersion==='PAID_DEMO_GROWTH_V3',demoGrowthText:money(m.demoGrowthFen),verifiedGrowthText:money(m.verifiedGrowthFen??growth),growthText:money(growth),remainingGrowthText:money(m.remainingGrowthFen),progress:next?Math.min(100,Math.max(0,Math.round(growth/next*100))):100}}
function ledgerView(l){return {...l,reasonText:({DEMO_SEED:'演示账户初始积分',DAILY_CHECK_IN:'每日签到',COUPON_EXCHANGE:'兑换优惠券',ORDER_FULFILLED:'已核验消费积分',REFUND_REVERSAL:'退款积分冲正',DEMO_POINTS_CORRECTION:'模拟订单积分纠正'})[l.reason]||'积分调整',pointsText:Number(l.points)>0?'+'+l.points:String(l.points),createdText:date(l.created_at),debtText:Number(l.debt_change)>0?'新增待补扣 '+l.debt_change+' 分':Number(l.debt_change)<0?'抵扣待补扣 '+(-l.debt_change)+' 分':''}}
module.exports={scope,authenticated,couponView,membershipView,ledgerView}
