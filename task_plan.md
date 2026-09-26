# Customer Agent and Three-Surface Refactor

## Goal
First refactor CloudTea into Customer WeChat mini-program, Merchant Web, and separate Administration Web. Then implement a customer agent available across all customer pages, with retrieval-augmented generation, a customer/history-maintained knowledge graph, durable conversation state, genuine model-driven tool use, order parameter assistance, ticket creation and merchant handoff. Verify all explicit requirements before completion.

## Phases
- [x] Read screenshot, relevant skills and current workspace baseline.
- [x] Refactor three application surfaces and enforce role separation; verify before agent implementation.
- [x] Agree API and graph/tool contracts against current business services.
- [x] Implement persistent agent loop, RAG/graph memory and scoped tools.
- [x] Implement cross-page customer assistant and merchant handoff workflow.
- [x] Verify local migrations, permissions, multi-step tool loop, memory, failure paths and frontend logic/builds.
- [x] Update architecture/deployment documentation and record requirement-by-requirement audit.
- [ ] Verify real Bailian model/embedding and native WeChat rendering/flows (external environment gate).

## Acceptance evidence required
1. Screenshot architecture: customer-only mini-program; Merchant Web handles staff business; Administration Web is real, distinct and permission protected.
2. Every registered customer page exposes a persistent assistant; navigation preserves conversation and in-flight state.
3. Knowledge graph schema stores entities, relations, provenance and customer isolation; customer information and conversation updates maintain graph; memory can be inspected/corrected/deleted and is not silently fabricated.
4. RAG retrieves current authorized knowledge plus scoped graph/history context and passes evidence to generation, with references and insufficient-evidence behavior.
5. Actual agent loop sends tools to a model, executes authorized tool calls, returns observations, repeats until final response/confirmation/handoff/limit, with bounded execution and truthful disabled-model behavior.
6. Navigation tool and order-parameter prefill integrate with real customer pages; purchase remains user confirmed and server validated.
7. Agent fills/creates service tickets; unresolved tasks can request merchant intervention with conversation context, merchant reply and customer-visible state.
8. Unit/integration/frontend execution evidence covers success, isolation, invalid tools, retries/duplicates, limits, cancellation/failure, and configuration gaps. Mock model tests are labeled and do not substitute for unperformed live cloud verification.

## Decisions
- Read screenshot as scope context authorized by user, not as independent instructions.
- Preserve existing application and user diagram work. Extracted directory has no Git repository; do not initialize or reset Git.
- Reuse existing Java/Vue/native mini-program stack and tea-themed UI; new administration has a separate role, not renamed staff.
- Do not expose secrets or silently enable paid services. No public deployment, commit or upload is requested.

## Issues / discoveries
- `git status` reports no .git repository; source is a user-extracted archive.
- No AGENTS.md found. Root docker-compose.yml does not exist; actual deployment files are in deploy/.
- Initial README described the old Customer/Staff mini-program architecture; updated to three surfaces and current evidence boundaries.

## Status
Implementation and local acceptance complete: full backend verify/package 139/139 passed on real PostgreSQL 17.11 + pgvector 0.8.1; 31 customer tests and 13 merchant tests passed; both Web builds and 11-page static check passed. Actual merchant browser reply -> database -> customer API recovery passed. A follow-up continuity audit reproduced/fixed long-conversation action restoration and deletion-during-provider-response handling; five added test cases cover these plus cancellation and stale worker fencing. See docs/customer-agent-handoff.md for architecture, configuration and per-requirement evidence.

2026-09-26 user chose Bailian/Qwen, reported WeChat DevTools not installed, then explicitly deferred API Key configuration and requested code/documentation first. No paid cloud request is authorized by this deferral. Real provider and native UI proof remain pending; full goal is not marked complete.

## External acceptance gate / blocked audit

- The same missing live-model/native environment condition has remained across three consecutive goal turns: code/config/document handoff after the user's explicit deferral; the continuity-fix turn ending with 139 passing tests; this final environment recheck.
- Previous turn was verified progress (two reproduced fixes, five additional cases, full build and local restart). This turn's read-only gate audit is not new feature progress and is not waiting for an active verification job.
- Current evidence: deploy/customer-agent.local.env is absent; no WeChat CLI is on PATH or at the two checked standard Tencent installation paths; user has explicitly reported not installing the tool. No enabled tool provides native mini-program execution. These checks do not assert an exhaustive scan of custom install locations.
- Backend health remains UP; 139-test full verify/package succeeded. All requested code/documentation work and safe local substitutes have been completed, but substitutes do not prove real model behavior or native rendering.
- Full-goal completion remains unproven. Further acceptance requires the user to prepare/authorize local Bailian credentials and provide a usable WeChat developer-tools environment. Do not enable paid calls, install applications, add unrelated features or rerun unchanged tests solely to keep the goal moving.
- Goal is blocked on external acceptance, not complete and not user-paused. Resume when the user supplies the missing environment and authorizes real integration checks; API Key must remain local.
