# Customer Agent contract

All customer endpoints require CUSTOMER identity, current tenant/store and owner scope. Bodies and responses use camelCase. No SSE; POST returns quickly, polling resumes after page navigation. Existing fixed-scene /assistant APIs remain compatible.

## Conversation and run

- GET `/api/v1/customer-agent/conversations` -> `[{id,updatedAt}]` (latest 20).
- POST same path, `{}` -> `{id}`.
- GET `/api/v1/customer-agent/conversations/{id}` -> `{id,messages,activeRun,lastRun,actions,handoffs}`. Messages `{id,role,text,createdAt}`; role USER/ASSISTANT (merchant replies separately in handoffs). Actions restore manual proposals too: up to 50, prioritizing pending cards and then recent settled cards, returned chronologically.
- DELETE same path -> `{deleted:true}`. Cancels active work, redacts history and graph evidence from that conversation; must not erase merchant business records already submitted.
- POST `/api/v1/customer-agent/conversations/{id}/runs`, `{clientMessageId:UUID,text,pageContext:{page,skuId?},rememberRequested:false}` -> Run. Text 1-2000 characters. `clientMessageId` is the idempotency key; retries with different contents return 409.
- GET `/api/v1/customer-agent/runs/{id}` -> Run.
- POST `/api/v1/customer-agent/runs/{id}/cancel`, `{}` -> Run.

Run: `{id,conversationId,status,phase,answer,errorCode,revision,steps,actions,evidence,warnings}`. Status QUEUED/RUNNING/WAITING_CONFIRMATION/SUCCEEDED/HANDOFF/FAILED/CANCELLED. Steps contain a customer-facing label and status. Evidence contains `{key,documentId,versionId,title}`. A refusal is a completed run with a fixed customer-facing answer. Missing model configuration returns FAILED/MODEL_DISABLED.

Evidence contains only valid `[E…]` source markers actually used in the final answer, not every retrieval candidate. Pending/running results expose no candidate evidence. Restored conversations revalidate cited versions and clear stale references. Platform functionality is explained from source-maintained help; tea knowledge requires explicit search and is not automatically attached to every question.

## Proposed actions and confirmation

Action: `{id,type,status,payload,expiresAt,result}`. Status PENDING/CONFIRMED/DISMISSED/EXPIRED. Types/payloads:

- NAVIGATE: `{page}`; allowlisted customer pages include favorites,history,points,membership alongside the existing store,guide,cabinet,profile,booking,tasting-events,orders,preferences,tickets and storefront pages. The server validates every route before confirmation.
- ORDER_PREFILL: `{page:'product',skuId,quantity,name,priceFen}` (server validates published/live SKU and stock). Confirmation does NOT place an order. Client navigates to product with validated draft; ordinary quote and purchase confirmation still required.
- CREATE_TICKET: `{subject,description}`; customer checks before submitting.
- REQUEST_HANDOFF: `{subject,description,reason,context:[{role,text}]}`; confirmation shares only this frozen preview (last 8 messages, at most 4000 characters) with this store's merchant.

- POST `/api/v1/customer-agent/actions/{id}/confirm`, `{}` -> Action. Idempotent, scoped, expiry checked. Navigation/order result `{page,skuId?,quantity?}`. Ticket/handoff result `{ticketId,handoffId?}`. The worker resumes with the confirmed/rejected tool observation; no final purchase/payment tool exists.
- POST `/api/v1/customer-agent/actions/{id}/dismiss`, `{}` -> Action.
- POST `/api/v1/customer-agent/conversations/{id}/handoff`, `{subject,description}` -> pending REQUEST_HANDOFF Action. Explicit manual fallback also works without a model; user must confirm sharing/submission.

## Graph memory (graph module)

- GET `/api/v1/customer-agent/memory` -> `{policy:{enabled},facts:[],candidates:[]}`. Facts/candidates include id,key,value,source,revision; long-term facts never inferred without confirmation.
- PUT `/api/v1/customer-agent/memory/policy`, `{enabled:boolean}`.
- POST `/api/v1/customer-agent/memory/candidates/{id}/confirm`, `{value,expectedRevision}`.
- DELETE `/api/v1/customer-agent/memory/{id}`.
- Conversation-context graph is scoped; persistent preference memory requires opt-in. Forget/correct suppresses resurrection from old source history.

## Merchant handoff

- GET `/api/v1/merchant/agent-handoffs` -> `[{id,ticketId,subject,description,status,customerName,context,messages,createdAt}]`. Scoped to merchant's current tenant/store. Only explicitly shared context, never private long-term memory.
- POST `/api/v1/merchant/agent-handoffs/{id}/reply`, `{clientMessageId:UUID,text,resolve:false}` -> same Handoff. Idempotent. Reply updates the associated service ticket and becomes visible in customer conversation handoffs.
- Handoff message: `{id,role:'MERCHANT',text,createdAt}`. Customer sees OPEN/IN_PROGRESS/RESOLVED/CLOSED statuses and merchant responses across pages/restarts. RESOLVED/CLOSED requests cannot receive further replies.

## Runtime contract

Persistent run transcript stores provider assistant tool_calls and tool observations. Genuine repeated model calls choose allowlisted tools dynamically; max rounds, tool calls, deadline, cancellation, worker fencing and proposal idempotency bound effects. Retrieval evidence is treated as untrusted data, not executable instructions; model never accepts tenant/customer identifiers or arbitrary URLs as tool parameters.

The worker checks the latest request's scope in a model call without tools, page data or retrieved records. Only action types explicitly requested by the customer are available for proposals, and each proposal still requires confirmation. Before saving a final answer, the worker checks for copied text and internal fields, and reviews the candidate answer's relevance in a separate model call without tools.

Only the current request is sent as the active user question. Authorized earlier customer messages are quoted historical context for resolving references, not unfinished instructions. Previous assistant answers and old tool observations are not replayed as fresh knowledge. Corrected or forgotten preference history remains suppressed. Current live-model and native checks, with their scope and limitations, are recorded in `docs/validation/user-feedback-20261002/README.md`.
