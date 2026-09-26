import type { HandoffReplyRequest } from './api'

export type HandoffDraft = { text: string; resolve: boolean; pending: Readonly<HandoffReplyRequest> | null }

export function createClientMessageId(): string {
  if(typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40; bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = Array.from(bytes,b => b.toString(16).padStart(2,'0')).join('')
  return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`
}

/** In-memory only: ambiguous retries must replay the original UUID and exact payload. */
export class HandoffReplyState {
  private readonly drafts = new Map<string, HandoffDraft>()
  constructor(private readonly createId: () => string = createClientMessageId) {}

  get(id: string): HandoffDraft {
    let draft = this.drafts.get(id)
    if (!draft) { draft = { text: '', resolve: false, pending: null }; this.drafts.set(id,draft) }
    return draft
  }

  edit(id: string, text: string, resolve: boolean): void {
    const draft = this.get(id)
    if (draft.pending) throw new Error('请先确认上次回复的发送结果，重试期间不能修改回复内容。')
    draft.text = text; draft.resolve = resolve
  }

  prepare(id: string): Readonly<HandoffReplyRequest> {
    const draft = this.get(id)
    if (draft.pending) return draft.pending
    const text = draft.text.trim()
    if (!text) throw new Error('请先填写回复内容。')
    if (text.length > 2000) throw new Error('回复内容不能超过 2000 个字符。')
    draft.pending = Object.freeze({ clientMessageId: this.createId(), text, resolve: draft.resolve })
    return draft.pending
  }

  succeeded(id: string): void { this.drafts.delete(id) }
  rejected(id: string): void { const draft=this.drafts.get(id); if(draft) draft.pending=null }
  clear(): void { this.drafts.clear() }
}
