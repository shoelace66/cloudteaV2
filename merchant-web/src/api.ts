export type Dashboard = {
  metricVersion: string
  asOf: string
  values: { published_products: number; low_stock_skus: number; upcoming_bookings: number; open_tickets: number }
  limitations: string
}

export type Row = Record<string, any>
export type MerchantHandoffStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
export type SharedContextMessage = { role: 'USER' | 'ASSISTANT'; text: string }
export type MerchantHandoffMessage = { id: string; role: 'MERCHANT'; text: string; createdAt: string }
export type MerchantHandoff = {
  id: string; ticketId: string; subject: string; description: string; status: MerchantHandoffStatus; customerName: string
  context: SharedContextMessage[]; messages: MerchantHandoffMessage[]; createdAt: string
}
export type HandoffReplyRequest = { clientMessageId: string; text: string; resolve: boolean }
export class ApiError extends Error {
  constructor(message: string, public readonly status: number, public readonly code: string) { super(message); this.name = 'ApiError' }
}
type SessionChange = 'TOKEN_CHANGED' | 'SESSION_CLEARED' | 'SCOPE_CHANGED'
const sessionListeners = new Set<(reason: SessionChange) => void>()
let sessionRevision = 0
function announceSessionChange(reason: SessionChange) { sessionRevision++; sessionListeners.forEach(listener => listener(reason)) }
export function onSessionChange(listener: (reason: SessionChange) => void) { sessionListeners.add(listener); return () => { sessionListeners.delete(listener) } }
export function currentSessionRevision() { return sessionRevision }
let demoMode = false
let demoActor: 'owner' | 'staff' = 'owner'
export function setDemoMode(value: boolean) { if(demoMode !== value) { demoMode = value; announceSessionChange('SCOPE_CHANGED') } }
export function setDemoActor(value: 'owner' | 'staff') { if(demoActor !== value) { demoActor = value; announceSessionChange('SCOPE_CHANGED') } }
export function saveToken(token: string) { if(sessionStorage.getItem('cloudtea-token') !== token) { sessionStorage.setItem('cloudtea-token',token); announceSessionChange('TOKEN_CHANGED') } }
export function clearToken() { sessionStorage.removeItem('cloudtea-token'); announceSessionChange('SESSION_CLEARED') }

export async function call<T>(url: string, options: RequestInit = {}, binary = false): Promise<T> {
  const token = sessionStorage.getItem('cloudtea-token')
  const baseHeaders: Record<string,string> = { 'Content-Type': 'application/json' }
  if (token) baseHeaders.Authorization = `Bearer ${token}`
  else if (demoMode) baseHeaders['X-Dev-Actor'] = demoActor
  if (options.body instanceof FormData) delete baseHeaders['Content-Type']
  const response = await fetch(url, { ...options, headers: { ...baseHeaders, ...(options.headers || {}) } })
  if (!response.ok) {
    let message = '服务暂时不可用'
    let code = 'REQUEST_FAILED'
    try { const problem = await response.json() as { error?: { message?: string; code?: string } }; message = problem.error?.message || message; code = problem.error?.code || code } catch { /* response may be empty */ }
    if (response.status === 401 && token && sessionStorage.getItem('cloudtea-token') === token) clearToken()
    throw new ApiError(message,response.status,code)
  }
  return response.status === 204 ? undefined as T : binary ? await response.blob() as T : response.json()
}
const json = (method: string, body?: unknown): RequestInit => ({ method, body: body === undefined ? undefined : JSON.stringify(body) })
export const runtime = () => call<Row>('/api/v1/public/runtime')
export const me = () => call<Row>('/api/v1/auth/me')
export const getSlots = () => call<Row[]>('/api/v1/bookings/slots')
export const createSlot = (body: Row) => call<Row>('/api/v1/bookings/slots',json('POST',body))
export const getImports = () => call<Row[]>('/api/v1/catalog/imports')
export const beginLogin = () => call<Row>('/api/v1/public/web-login',json('POST'))
export const exchangeLogin = (pollToken: string) => call<Row>('/api/v1/public/web-login/exchange',json('POST',{pollToken}))
export const passwordLogin = (body: { username: string; password: string; storeId?: string }) => call<Row>('/api/v1/public/merchant-login',json('POST',body))
export const registerInvitation = (body: { username: string; password: string; displayName: string; invitationCode: string }) => call<Row>('/api/v1/public/merchant-register',json('POST',body))
export const approveWebLogin = (code: string) => call<Row>('/api/v1/auth/web-login/approve',json('POST',{code}))
export const acceptInvitation = (invitationCode: string) => call<Row>('/api/v1/staff/invitations/accept',json('POST',{invitationCode}))
export const logout = () => call<void>('/api/v1/auth/logout',json('POST'))

export const getDashboard = () => call<Dashboard>('/api/v1/merchant/dashboard')
export const getCatalog = () => call<Row[]>('/api/v1/merchant/catalog')
export const createProduct = (body: Row) => call<Row>('/api/v1/merchant/catalog', json('POST', body))
export const publishProduct = (id: string) => call<Row>(`/api/v1/merchant/catalog/${id}/publish`, json('POST'))
export const withdrawProduct = (id: string) => call<Row>(`/api/v1/merchant/catalog/${id}/withdraw`, json('POST'))
export const deleteProduct = (id: string) => call<void>(`/api/v1/merchant/catalog/${id}`, json('DELETE'))
export const adjustStock = (sku: string, body: Row) => call<Row>(`/api/v1/merchant/catalog/skus/${sku}/stock`, json('POST', body))
export const createBatch = (productId: string, body: Row) => call<Row>(`/api/v1/merchant/catalog/${productId}/batches`, json('POST', body))
export const getBatchDifferences = (productId: string) => call<Row>(`/api/v1/merchant/catalog/${productId}/batch-differences`)
export const getKnowledge = () => call<Row[]>('/api/v1/merchant/knowledge')
export const createKnowledge = (body: Row) => call<Row>('/api/v1/merchant/knowledge', json('POST', body))
export const uploadImport = (file: File, title: string, productId = '', visibility = 'CUSTOMER_PUBLIC') => {
  const body = new FormData(); body.append('file', file); body.append('title', title); body.append('visibility', visibility)
  if (productId) body.append('productId', productId)
  return call<Row>('/api/v1/catalog/imports', { method: 'POST', body })
}
export const approveKnowledge = (doc: string, version: string) => call<Row>(`/api/v1/merchant/knowledge/${doc}/versions/${version}/approve`, json('POST'))
export const publishKnowledge = (doc: string, version: string) => call<Row>(`/api/v1/merchant/knowledge/${doc}/versions/${version}/publish`, json('POST'))
export const withdrawKnowledge = (doc: string) => call<Row>(`/api/v1/merchant/knowledge/${doc}/withdraw`, json('POST'))
export const getOrders = () => call<Row[]>('/api/v1/orders/merchant')
export const shipOrder = (id: string, carrier: string, trackingNo: string, events:string[]) => call<Row>(`/api/v1/orders/${id}/ship`, json('POST',{carrier,trackingNo,events}))
export const returnOrder = (id:string,restock:boolean) => call<Row>(`/api/v1/orders/${id}/return-received`,json('POST',{restock}))
export const confirmOrder = (id: string, reference: string) => call<Row>(`/api/v1/orders/${id}/confirm-external-payment`, json('POST', { reference }))
export const fulfillOrder = (id: string) => call<Row>(`/api/v1/orders/${id}/fulfill`, json('POST'))
export const getRefunds = () => call<Row[]>('/api/v1/refunds/merchant')
export const approveRefund = (id: string) => call<Row>(`/api/v1/refunds/${id}/approve`, json('POST'))
export const completeRefund = (id: string, succeeded: boolean, note: string, channelReference: string | null = null) => call<Row>(`/api/v1/refunds/${id}/complete`, json('POST', { succeeded, channelReference, note }))
export const getBookings = () => call<Row[]>('/api/v1/bookings/merchant')
export const checkinBooking = (id: string) => call<Row>(`/api/v1/bookings/${id}/checkin`, json('POST'))
export const getTastingEvents = () => call<Row[]>('/api/v1/merchant/tasting-events')
export const createTastingEvent = (body: Row) => call<Row>('/api/v1/merchant/tasting-events', json('POST', body))
export const publishTastingEvent = (id: string) => call<Row>(`/api/v1/merchant/tasting-events/${id}/publish`, json('POST'))
export const cancelTastingEvent = (id: string) => call<Row>(`/api/v1/merchant/tasting-events/${id}/cancel`, json('POST'))
export const getTastingRegistrations = (id: string) => call<Row[]>(`/api/v1/merchant/tasting-events/${id}/registrations`)
export const checkinTastingRegistration = (id: string) => call<Row>(`/api/v1/merchant/tasting-registrations/${id}/checkin`, json('POST'))
export const getTickets = () => call<Row[]>('/api/v1/service-tickets/merchant')
export const updateTicket = (id: string, status: string, resolutionNote = '') => call<Row>(`/api/v1/service-tickets/${id}`, json('PATCH', { status, resolutionNote }))
export const getAgentHandoffs = (signal?: AbortSignal) => call<MerchantHandoff[]>('/api/v1/merchant/agent-handoffs', { signal })
export const replyToAgentHandoff = (id: string, body: HandoffReplyRequest, signal?: AbortSignal) =>
  call<MerchantHandoff>(`/api/v1/merchant/agent-handoffs/${encodeURIComponent(id)}/reply`, { ...json('POST',body), signal })
export const getFunnel = () => call<Row>('/api/v1/merchant/metrics/funnel?days=7')
export const getStockAlerts = () => call<Row>('/api/v1/merchant/metrics/stock-alerts')
export const getSettings = async () => { const value = await call<Row>('/api/v1/merchant/settings'); if (typeof value.settings === 'string') value.settings = JSON.parse(value.settings); return value }
export const saveSettings = (body: Row) => call<Row>('/api/v1/merchant/settings', json('PATCH', body))
export const getStaff = () => call<Row[]>('/api/v1/merchant/staff')
export const inviteStaff = () => call<Row>('/api/v1/merchant/staff/invitations', json('POST', { role: 'STAFF' }))
export const getInvitations = () => call<Row[]>('/api/v1/merchant/staff/invitations')
export const revokeInvitation = (id: string) => call<Row>(`/api/v1/merchant/staff/invitations/${id}/revoke`, json('POST'))
export const getCampaigns = () => call<Row[]>('/api/v1/merchant/campaigns')
export const getMembers = () => call<Row[]>('/api/v1/merchant/members')
export const getContestMetrics = () => call<Row>('/api/v1/merchant/contest-metrics')
export const getCoupons = () => call<Row[]>('/api/v1/merchant/coupons')
export const createCoupon = (body:Row) => call<Row>('/api/v1/merchant/coupons',json('POST',body))
export const getDiscounts = () => call<Row[]>('/api/v1/merchant/discounts')
export const createDiscount = (body:Row) => call<Row>('/api/v1/merchant/discounts',json('POST',body))
export const setProductType = (id:string,productType:string,revision:number) => call<Row>(`/api/v1/merchant/catalog/${id}/type`,json('PATCH',{productType,revision}))
export const createCampaign = (body: Row) => call<Row>('/api/v1/merchant/campaigns', json('POST', body))
export const approveCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/approve`, json('POST'))
export const activateCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/activate`, json('POST'))
export const endCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/end`, json('POST'))
export const linkCampaignTasting = (id: string,tastingEventId: string,revision: number) => call<Row>(`/api/v1/merchant/campaigns/${encodeURIComponent(id)}/tasting-event`,json('PATCH',{tastingEventId,revision}))

export type MerchantReview = {
  id:string; rating:number; content:string; createdAt:string; orderId:string; orderNo:string
  customerName:string; productNames:string|null; replyContent:string|null; replySource:'AI'|'MANUAL'|null
  repliedAt:string|null; replyRevision:number; replyStatus:'REPLIED'|'QUEUED'|'RUNNING'|'FAILED'|'CANCELLED'|'MANUAL'; replyError:string|null
}
export type ReviewReplyPolicy = {enabled:boolean;revision:number;modelAvailable:boolean;pendingCount:number}
export const getReviews=(filter:string,page:number)=>call<{items:MerchantReview[];total:number;page:number;pageSize:number}>(`/api/v1/merchant/reviews?filter=${encodeURIComponent(filter)}&page=${page}`)
export const getReviewReplyPolicy=()=>call<ReviewReplyPolicy>('/api/v1/merchant/review-reply-policy')
export const setReviewReplyPolicy=(enabled:boolean,revision:number)=>call<ReviewReplyPolicy>('/api/v1/merchant/review-reply-policy',json('PUT',{enabled,revision}))
export const replyReview=(id:string,content:string,revision:number)=>call<{revision:number}>(`/api/v1/merchant/reviews/${encodeURIComponent(id)}/reply`,json('PUT',{content,revision}))
export const retryReviewReply=(id:string)=>call<{status:string}>(`/api/v1/merchant/reviews/${encodeURIComponent(id)}/retry`,json('POST'))
