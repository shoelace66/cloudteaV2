export type Dashboard = {
  metricVersion: string
  asOf: string
  values: { published_products: number; low_stock_skus: number; upcoming_bookings: number; open_tickets: number }
  limitations: string
}

export type Row = Record<string, any>
let demoMode = false
export function setDemoMode(value: boolean) { demoMode = value }
export function saveToken(token: string) { sessionStorage.setItem('cloudtea-token',token) }
export function clearToken() { sessionStorage.removeItem('cloudtea-token') }

async function call<T>(url: string, options: RequestInit = {}): Promise<T> {
  const token = sessionStorage.getItem('cloudtea-token')
  const baseHeaders: Record<string,string> = { 'Content-Type': 'application/json' }
  if (token) baseHeaders.Authorization = `Bearer ${token}`
  else if (demoMode) baseHeaders['X-Dev-Actor'] = 'owner'
  if (options.body instanceof FormData) delete baseHeaders['Content-Type']
  const response = await fetch(url, { ...options, headers: { ...baseHeaders, ...(options.headers || {}) } })
  if (!response.ok) {
    let message = '服务暂时不可用'
    try { message = (await response.json()).error?.message || message } catch { /* response may be empty */ }
    throw new Error(message)
  }
  return response.status === 204 ? undefined as T : response.json()
}
const json = (method: string, body?: unknown): RequestInit => ({ method, body: body === undefined ? undefined : JSON.stringify(body) })
export const runtime = () => call<Row>('/api/v1/public/runtime')
export const me = () => call<Row>('/api/v1/auth/me')
export const getSlots = () => call<Row[]>('/api/v1/bookings/slots')
export const createSlot = (body: Row) => call<Row>('/api/v1/bookings/slots',json('POST',body))
export const getImports = () => call<Row[]>('/api/v1/catalog/imports')
export const beginLogin = () => call<Row>('/api/v1/public/web-login',json('POST'))
export const exchangeLogin = (pollToken: string) => call<Row>('/api/v1/public/web-login/exchange',json('POST',{pollToken}))
export const logout = () => call<void>('/api/v1/auth/logout',json('POST'))

export const getDashboard = () => call<Dashboard>('/api/v1/merchant/dashboard')
export const getCatalog = () => call<Row[]>('/api/v1/merchant/catalog')
export const createProduct = (body: Row) => call<Row>('/api/v1/merchant/catalog', json('POST', body))
export const publishProduct = (id: string) => call<Row>(`/api/v1/merchant/catalog/${id}/publish`, json('POST'))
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
export const confirmOrder = (id: string, reference: string) => call<Row>(`/api/v1/orders/${id}/confirm-external-payment`, json('POST', { reference }))
export const fulfillOrder = (id: string) => call<Row>(`/api/v1/orders/${id}/fulfill`, json('POST'))
export const getRefunds = () => call<Row[]>('/api/v1/refunds/merchant')
export const approveRefund = (id: string) => call<Row>(`/api/v1/refunds/${id}/approve`, json('POST'))
export const completeRefund = (id: string, succeeded: boolean, note: string) => call<Row>(`/api/v1/refunds/${id}/complete`, json('POST', { succeeded, channelReference: `manual-refund-${Date.now()}`, note }))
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
export const getFunnel = () => call<Row>('/api/v1/merchant/metrics/funnel?days=7')
export const getStockAlerts = () => call<Row>('/api/v1/merchant/metrics/stock-alerts')
export const getSettings = async () => { const value = await call<Row>('/api/v1/merchant/settings'); if (typeof value.settings === 'string') value.settings = JSON.parse(value.settings); return value }
export const saveSettings = (body: Row) => call<Row>('/api/v1/merchant/settings', json('PATCH', body))
export const getStaff = () => call<Row[]>('/api/v1/merchant/staff')
export const inviteStaff = () => call<Row>('/api/v1/merchant/staff/invitations', json('POST', { role: 'STAFF' }))
export const getInvitations = () => call<Row[]>('/api/v1/merchant/staff/invitations')
export const revokeInvitation = (id: string) => call<Row>(`/api/v1/merchant/staff/invitations/${id}/revoke`, json('POST'))
export const getCampaigns = () => call<Row[]>('/api/v1/merchant/campaigns')
export const createCampaign = (body: Row) => call<Row>('/api/v1/merchant/campaigns', json('POST', body))
export const approveCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/approve`, json('POST'))
export const activateCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/activate`, json('POST'))
export const endCampaign = (id: string) => call<Row>(`/api/v1/merchant/campaigns/${id}/end`, json('POST'))
export const getExperiments = () => call<Row[]>('/api/v1/merchant/experiments')
export const createExperiment = (body: Row) => call<Row>('/api/v1/merchant/experiments', json('POST', body))
export const startExperiment = (id: string) => call<Row>(`/api/v1/merchant/experiments/${id}/start`, json('POST'))
export const stopExperiment = (id: string) => call<Row>(`/api/v1/merchant/experiments/${id}/stop`, json('POST'))
export const getExperimentResults = (id: string) => call<Row>(`/api/v1/merchant/experiments/${id}/results`)
