const library=require('../../utils/saved-products')
Page({data:{items:[],loading:false,error:'',removing:''},onShow(){this.disposed=false;return this.load()},onUnload(){this.disposed=true;this.generation=(this.generation||0)+1},load(){return library.load(this,'favorites')},open(e){library.open(this,e)},imageError(e){library.imageError(this,e)},remove(e){return library.remove(this,e)}})
