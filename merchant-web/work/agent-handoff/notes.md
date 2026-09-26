# Contract notes

- GET /api/v1/merchant/agent-handoffs -> Handoff[] scoped to current merchant store.
- POST /api/v1/merchant/agent-handoffs/{id}/reply -> Handoff; body {clientMessageId,text,resolve}.
- Statuses: OPEN, IN_PROGRESS, RESOLVED.
- Handoff fields: id, ticketId, subject, status, customerName, context, messages, createdAt.
- Messages: id, role MERCHANT, text, createdAt.
- Existing LoginGate remounts App on demo-role switch and unmounts on logout; API session events will also clear handoff drafts while this page is not mounted.
- API may not exist during this frontend task. An error is displayed as an error, never substituted with demonstration records.
- Backend confirmed context shape: [{role:'USER'|'ASSISTANT',text}], maximum 8 messages/4000 characters from a customer-confirmed preview. The client uses this precise typed shape, does not request memory, and renders escaped text only.
- Draft bodies are kept in module memory during page navigation; no browser storage contains message bodies. Token changes, demo scope changes, logout, 401 and relevant 403 failures clear private state.
- Network-ambiguous replies freeze the original UUID/payload until an idempotent replay succeeds. Definite 400/422 validation rejections permit correction; 403/404 clears the stale private view.
