export type Row = Record<string, string | number | null>
export type Section = 'tenants' | 'stores' | 'users' | 'knowledge' | 'audit' | 'complaints' | 'external-services'
export type Overview = { asOf: string; definition: string; metrics: Record<string, number> }
const tokenKey = 'cloudtea-administration-token'
let demo = false
export function useDemo(value: boolean) { demo = value }
export function hasToken() { return Boolean(sessionStorage.getItem(tokenKey)) }
export function clearSession() { sessionStorage.removeItem(tokenKey); demo = false }
async function request<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const token = sessionStorage.getItem(tokenKey)
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  else if (demo) headers['X-Dev-Actor'] = 'admin'
  const response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  if (!response.ok) {
    const problem = await response.json().catch(() => ({})) as { error?: { message?: string } }
    if (response.status === 401) clearSession()
    throw new Error(problem.error?.message || `请求失败 (${response.status})`)
  }
  return response.status === 204 ? undefined as T : response.json()
}
export const runtime = () => request<{ demoMode: boolean }>('/api/v1/public/runtime')
export async function login(username: string, password: string) {
  const value = await request<{ accessToken: string }>('/api/v1/public/admin/login', 'POST', { username, password })
  sessionStorage.setItem(tokenKey, value.accessToken)
  demo = false
}
export async function logout() {
  try { if (hasToken()) await request<void>('/api/v1/auth/logout', 'POST') } finally { clearSession() }
}
export const overview = () => request<Overview>('/api/v1/admin/overview')
export const list = (section: Section) => request<Row[]>(`/api/v1/admin/${section}`)
export const changeStatus = (section: 'tenants' | 'stores' | 'users', id: string, status: string, reason: string) =>
  request(`/api/v1/admin/${section}/${encodeURIComponent(id)}/status`, 'PATCH', { status, reason })
export const setCredential = (id: string, username: string, password: string) =>
  request(`/api/v1/admin/users/${encodeURIComponent(id)}/merchant-credential`, 'PUT', { username, password })
export const contestOverview = () => request<Record<string,number>>('/api/v1/admin/contest-overview')
export const saveService = (key:string,body:unknown) => request(`/api/v1/admin/external-services/${key}`,'PUT',body)
export const testService = (key:string) => request<{status:string,httpStatus:number,note:string}>(`/api/v1/admin/external-services/${key}/test`,'POST')
export const updateComplaint = (id:string,status:string,reply:string) => request(`/api/v1/admin/complaints/${id}`,'PATCH',{status,reply})
export const publicKnowledge = () => request<Row[]>('/api/v1/admin/public-knowledge')
export const createPublicKnowledge = (title:string,content:string) => request('/api/v1/admin/public-knowledge','POST',{title,content})
export const revisePublicKnowledge = (id:string,content:string) => request(`/api/v1/admin/public-knowledge/${id}/versions`,'POST',{content})
export const publicKnowledgeAction = (id:string,version:string,action:'approve'|'publish'|'withdraw') => request(`/api/v1/admin/public-knowledge/${id}${action==='withdraw'?'/withdraw':`/versions/${version}/${action}`}`,'POST')
export const withdrawMerchantKnowledge = (id:string) => request(`/api/v1/admin/merchant-knowledge/${id}/withdraw`,'POST')
