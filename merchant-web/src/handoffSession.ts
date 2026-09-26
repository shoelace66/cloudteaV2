import { onSessionChange } from './api'
import { HandoffReplyState } from './handoffReplyState'

// Module lifetime preserves an uncertain reply when navigating away and back, but never across identities.
export const handoffReplies = new HandoffReplyState()
onSessionChange(() => handoffReplies.clear())
