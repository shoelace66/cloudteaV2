const {marketing}=require('../../utils/marketing')
Component({
  properties:{promotion:{type:Object,value:null,observer(){this.observe()}},compact:{type:Boolean,value:false}},
  data:{failed:false},
  lifetimes:{ready(){this.observe()},detached(){this.stop()}},
  pageLifetimes:{hide(){this.stop()},show(){this.observe()}},
  methods:{
    stop(){clearTimeout(this.timer);this.observer?.disconnect();this.observer=null},
    observe(){this.stop();if(!this.data.promotion)return;this.stamp=marketing.sync();const id=this.data.promotion.placementId
      if(this.seen===id)return
      this.observer=this.createIntersectionObserver({thresholds:[0,0.5,1]}).relativeToViewport()
      this.observer.observe('.promotion',entry=>{clearTimeout(this.timer);if(entry.intersectionRatio>=0.5)this.timer=setTimeout(()=>{
        if(this.stamp!==marketing.sync()||id!==this.data.promotion?.placementId)return
        this.seen=id;marketing.event(this.data.promotion,'IMPRESSION');this.stop()
      },1000)})
    },
    open(){if(this.stamp!==marketing.sync())return;this.triggerEvent('open',this.data.promotion)},
    imageError(){this.setData({failed:true})}
  }
})
