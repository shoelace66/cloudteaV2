# Merchant handoff frontend result

Implemented in merchant-web only. Backend/admin sources unchanged in this subtask.

## UI
- New navigation: 智能体转人工.
- Real API-driven inbox, OPEN/IN_PROGRESS/RESOLVED filtering, customer name, subject, created time and linked ticket.
- Only customer-authorized context is displayed; no memory endpoint is called and no HTML from messages is rendered.
- Historical merchant replies and a validated reply form with optional resolve flag.
- No synthetic rows or fallback sample records. Counters remain unknown before a successful response; failures remain explicit errors.

## Reliability/privacy
- Immutable clientMessageId UUID and payload replay after an ambiguous network failure.
- Pending retries cannot silently change text/resolve under the same UUID.
- Module memory retains a pending request across navigation, but token/scope changes, logout or permission loss clear sensitive drafts/lists.
- In-flight loads/replies are aborted on component disposal or session changes, and late responses are rejected by session revision guards.
- Logout clears the local private view immediately, before waiting for the network response.

## Verification
`npm test`: 13 tests passed, 0 failed/skipped. Covers blank/overlong replies, immutable retries, exact UUID reuse, changed-message new UUID, per-handoff isolation, clearing, session events, authenticated request serialization, 401 clearing and stale-token 401 protection.

`npm run build`: Vue TypeScript checks and Vite production bundle succeeded.

Live backend and browser end-to-end validation is still pending. The tests use deterministic fixtures only inside test files, not production UI data.

## Primary files
- src/AgentHandoffs.vue
- src/handoffReplyState.ts
- src/handoffSession.ts
- src/api.ts
- src/App.vue
- src/LoginGate.vue
- tests/handoff-reply-state.test.mjs
- tests/handoff-api-session.test.mjs
