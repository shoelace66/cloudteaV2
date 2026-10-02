const {request,uploadFile}=require('../../utils/request')
const {store}=require('../../utils/customer-agent-store')
const {reducedMotion}=require('../../utils/presentation')
Page({
  data:{result:null,error:'',busy:false,photo:'',reduced:false},
  onShow(){const scope=store.getState().scopeVersion;if(this.lastScope!==undefined&&this.lastScope!==scope)this.setData({result:null,photo:'',error:''});this.lastScope=scope;this.setData({reduced:reducedMotion()})},
  onHide(){this.sequence=(this.sequence||0)+1;this.setData({busy:false})},
  async demo(){const seq=this.sequence=(this.sequence||0)+1,stamp=store.getState().scopeVersion;try{const result=await request({url:'/api/v1/me/tea-recognition/demo'});if(seq===this.sequence&&stamp===store.getState().scopeVersion)this.setData({result,photo:'',error:''})}catch(e){if(seq===this.sequence)this.setData({error:e.message})}},
  choose(){wx.chooseMedia({count:1,mediaType:['image'],sourceType:['album','camera'],success:r=>this.upload(r.tempFiles[0].tempFilePath)})},
  async upload(filePath){
    const seq=this.sequence=(this.sequence||0)+1,stamp=store.getState().scopeVersion
    this.setData({busy:true,error:'',result:null,photo:filePath})
    try{const result=await uploadFile({url:'/api/v1/me/tea-recognition',filePath});if(seq===this.sequence&&stamp===store.getState().scopeVersion)this.setData({result})}
    catch(e){if(seq===this.sequence&&stamp===store.getState().scopeVersion)this.setData({error:e.message||'图片上传失败'})}
    finally{if(seq===this.sequence)this.setData({busy:false})}
  },
  async ask(){if(!this.data.result)return;const r=this.data.result,scope=store.getState().scopeVersion;const choice=await new Promise(resolve=>wx.showModal({title:'带入 AI 茶顾问',content:'将识别候选和可见特征填入对话，校对后再发送。',success:resolve,fail:()=>resolve({confirm:false})}));if(!choice.confirm||scope!==store.getState().scopeVersion)return;store.setDraft(('以下是'+(r.source==='REAL_MODEL'?'视觉模型的候选判断':'预置演示示例')+'：'+r.candidate+'。可见特征：'+(r.features||[]).join('；')+'。不确定性：'+r.uncertainty+'。请结合已发布资料进一步解释，不推断未确认的产地或品质。').slice(0,2000));wx.switchTab({url:'/pages/guide/index'})}
})
