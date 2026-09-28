import { call, currentSessionRevision, onSessionChange, type Row } from '../api'

export type Channel = 'MINIPROGRAM' | 'WECHAT_MOMENTS' | 'SOCIAL_GENERIC'
export type Creative = { id: string; channel: Channel; version: number; state: string; generationMode: string; content: Row; renderedContent: Row; assetIds: Record<string,string>; warnings: string[] }
export type Run = { id: string; name: string; mode: string; status: string; phase: string; revision: number; draftRevision: number; draft: Row; artifacts: Row; steps: Row[]; creatives: Creative[]; review: Row | null; result: Row; allowedActions: string[]; validationIssues: {field:string;message:string}[]; updatedAt: string }
const base = '/api/v1/merchant/workflows'
const uncertain = new Map<string,string>()
onSessionChange(() => uncertain.clear())
// A failed/aborted request retains its key; a deliberate next command gets a new key after success.
export async function command<T = Run>(url: string, body: unknown, method = 'POST'): Promise<T> {
  const signature = currentSessionRevision() + ':' + method + ':' + url + ':' + JSON.stringify(body)
  const key = uncertain.get(signature) || crypto.randomUUID(); uncertain.set(signature,key)
  const result = await call<T>(url,{method,headers:{'Idempotency-Key':key},body:JSON.stringify(body)})
  uncertain.delete(signature); return result
}
export const list = (status = '', cursor = '', signal?: AbortSignal) => call<{items:Run[];nextCursor:string|null}>(base+'/runs?limit=30'+(status?'&status='+encodeURIComponent(status):'')+(cursor?'&cursor='+encodeURIComponent(cursor):''),{signal})
export const get = (id: string, signal?: AbortSignal) => call<Run>(base+'/runs/'+id,{signal})
export const create = (draft: Row) => command(base+'/runs',{templateKey:'PRODUCT_LAUNCH_V1',templateVersion:1,draft})
export const action = (id:string, route:string, revision:number, fields: Row = {}, method = 'POST') => command(base+'/runs/'+id+'/'+route,{expectedRevision:revision,...fields},method)
export const blob = (id:string,signal?:AbortSignal) => call<Blob>('/api/v1/merchant/marketing/assets/'+id+'/content',{signal},true)
export const source = (id:string) => call<Blob>(base+'/source-files/'+id+'/content',{},true)
export const exportFile = (release:string, channel:Channel, format:'zip'|'txt') => call<Blob>('/api/v1/merchant/marketing/releases/'+release+'/export?channel='+channel+'&format='+format,{},true)
export const metrics = (campaign:string) => call<Row>('/api/v1/merchant/marketing/campaigns/'+campaign+'/metrics?from='+encodeURIComponent(new Date(Date.now()-7*86400000).toISOString())+'&to='+encodeURIComponent(new Date().toISOString()))
export const end = (campaign:string,revision:number) => command<Row>('/api/v1/merchant/marketing/campaigns/'+campaign+'/end',{expectedRevision:revision})
export async function upload(file: File, image: boolean) {
  const data=new FormData();data.append('file',file)
  return call<Row>(image?'/api/v1/merchant/marketing/assets':base+'/source-files',{method:'POST',headers:{'Idempotency-Key':crypto.randomUUID()},body:data})
}
export const emptyDraft = (): Row => ({sourceText:'',sourceFileIds:[],product:{name:'',teaType:'',skuName:'',netContentGrams:'100.00',priceFen:0,initialStock:0,originClaim:null,flavorTags:[],description:''},knowledge:{title:'',content:'',facts:{}},imageAssetIds:[],confirmedFactKeys:[],marketing:{goal:'新品介绍',tone:'温和、简洁',channels:[]}})
export function copyText(content: Row) { return [content.title,content.subtitle,'',content.body,...(content.sellingPoints||[]).map((p:Row)=>'• '+p.text),'',(content.hashtags||[]).map((t:string)=>'#'+t).join(' ')].join('\n') }
