const {request}=require('../../utils/request')
const {scope,authenticated,couponView,membershipView,ledgerView}=require('../../utils/benefits')
Page({
  data:{membership:null,campaigns:[],ledger:[],hasMore:false,loading:false,loadingMore:false,busy:false,claimingId:'',authenticated:false,error:'',notice:''},
  onShow(){this.disposed=false;return this.load()},onHide(){this.disposed=true;this.sequence=(this.sequence||0)+1},onUnload(){this.onHide()},
  async load(){const seq=this.sequence=(this.sequence||0)+1,stamp=scope(),loggedIn=authenticated();
    if(this.stamp!==stamp)this.setData({membership:null,campaigns:[],ledger:[],hasMore:false,busy:false,claimingId:'',notice:''});this.stamp=stamp;
    this.setData({authenticated:loggedIn,loading:loggedIn,error:''});if(!loggedIn)return;
    try{const [membership,campaigns,ledger]=await Promise.all([request({url:'/api/v1/me/membership'}),request({url:'/api/v1/public/coupons?storeId='+getApp().globalData.storeId}),request({url:'/api/v1/me/points-ledger'})]);
      if(this.disposed||seq!==this.sequence||stamp!==scope())return;this.setData({membership:membershipView(membership),campaigns:campaigns.filter(c=>Number(c.points_cost)>0).map(c=>couponView(c,membership.pointsBalance)),ledger:ledger.map(ledgerView),hasMore:ledger.length===50})
    }catch(e){if(seq===this.sequence&&stamp===scope())this.setData({error:e.message})}finally{if(seq===this.sequence)this.setData({loading:false})}},
  async checkIn(){if(this.stamp!==scope())return this.load();const m=this.data.membership;if(this.data.busy||this.data.claimingId||!authenticated()||!m||m.checkedInToday||m.status==='DISABLED')return;
    const stamp=scope();this.setData({busy:true,error:'',notice:''});try{const result=await request({url:'/api/v1/me/points/check-in',method:'POST'});if(this.disposed||stamp!==scope())return;
      this.setData({notice:result.replayed?'今天已经签到，明天再来喝杯茶。':result.debtOffset>0?'签到获得 '+result.awardedPoints+' 分，其中 '+result.debtOffset+' 分用于抵扣待补扣积分。':'签到成功，获得 '+result.awardedPoints+' 积分。'});wx.showToast({title:result.replayed?'今日已签到':'签到成功'});await this.load()
    }catch(e){if(stamp===scope())this.setData({error:e.message})}finally{if(stamp===scope())this.setData({busy:false})}},
  async exchange(e){if(this.data.busy||this.data.claimingId||!authenticated())return;if(this.stamp!==scope())return this.load();const id=e.currentTarget.dataset.id,c=this.data.campaigns.find(x=>x.id===id),m=this.data.membership;
    if(!c||!m||c.owned||c.ended||c.cost<=0)return;if(m.status==='DISABLED'||m.adjustmentDebt>0)return this.setData({error:'账户存在待补扣积分或已停用，暂不能兑换。'});
    if(c.cost>m.pointsBalance)return this.setData({error:'还差 '+(c.cost-m.pointsBalance)+' 积分，可通过每日签到或已核验消费积累。'});
    const stamp=scope();this.setData({claimingId:id,error:'',notice:''});try{
      const confirmed=await new Promise(resolve=>wx.showModal({title:'确认兑换优惠券',content:c.name+'\n'+c.thresholdText+'，有效至 '+c.endsText+'。\n将扣除 '+c.cost+' 积分，兑换后剩余 '+(m.pointsBalance-c.cost)+' 积分。每个活动限兑 1 张，兑换后不退积分。',confirmText:'确认兑换',success:r=>resolve(!!r.confirm),fail:()=>resolve(false)}));
      if(!confirmed||this.disposed||stamp!==scope())return;
      const result=await request({url:'/api/v1/me/coupons/'+id+'/claim',method:'POST'});if(this.disposed||stamp!==scope())return;
      this.setData({notice:result.replayed?'这张优惠券已在券包，未重复扣除积分。':'兑换成功，优惠券已放入「我的优惠券」。'});wx.showToast({title:result.replayed?'优惠券已在券包':'兑换成功'});await this.load()
    }catch(e){if(stamp===scope()){this.setData({error:e.message});if(e.code==='POINTS_INSUFFICIENT'){const message=e.message;await this.load();if(stamp===scope())this.setData({error:message})}}}finally{if(stamp===scope())this.setData({claimingId:''})}},
  async loadMore(){if(this.data.loadingMore||this.data.loading||!this.data.hasMore||!this.data.ledger.length)return;const stamp=scope(),seq=this.sequence,cursor=this.data.ledger[this.data.ledger.length-1].id;this.setData({loadingMore:true});
    try{const rows=await request({url:'/api/v1/me/points-ledger?cursor='+encodeURIComponent(cursor)});if(this.disposed||seq!==this.sequence||stamp!==scope())return;const ids=new Set(this.data.ledger.map(x=>x.id));this.setData({ledger:this.data.ledger.concat(rows.filter(x=>!ids.has(x.id)).map(ledgerView)),hasMore:rows.length===50})}catch(e){if(stamp===scope())this.setData({error:e.message})}finally{this.setData({loadingMore:false})}},
  coupons(){wx.navigateTo({url:'/pages/coupons/index'})},membership(){wx.navigateTo({url:'/pages/membership/index'})},login(){wx.switchTab({url:'/pages/profile/index'})}
})
