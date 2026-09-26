# Merchant agent handoff UI

## Goal
Provide a real API-driven merchant handoff inbox, authorized shared context and merchant replies, with scoped private state and idempotent network retry.

## Phases
- [x] Read current merchant UI/API/session code and customer-agent contract.
- [x] Implement typed API and a scoped, retry-safe reply state model.
- [x] Implement tea-themed inbox, conversation detail, reply/resolve forms.
- [x] Verify state tests and production build; hand over for backend integration.

## Decisions
- Separate navigation item keeps existing customer service ticket workflow intact.
- Shared context is text, never HTML or private long-term memory.
- Retain an immutable reply UUID/payload across ambiguous failures; clear sensitive lists and draft state on identity/scope changes.
- No backend/admin files or Maven work in this subtask.

## Status
Complete frontend implementation. Thirteen state/API/session tests pass; Vue typecheck and production build pass. Live backend/browser integration remains explicitly pending until the main agent starts the new endpoints.
