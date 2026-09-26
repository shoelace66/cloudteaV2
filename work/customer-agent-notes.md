# Customer Agent Working Notes

## Authoritative inputs
- User goal and screenshot: C:/Users/xiang/.codex/attachments/1a0d4053-8c22-4e1d-9e0a-1fba2d986237/image-1.png.
- Workspace: E:/桌面/cloudteaV2/cloudteaV2-main (extracted archive, no Git metadata).
- Screenshot requires Customer mini-program, Merchant Web, Administration Web; current source has Customer/Staff mini-program and Merchant Web.

## Existing baseline
- Spring Boot 3.5.16 / Java 21, Spring AI 1.1.8, PostgreSQL/Flyway V1-V11.
- Vue merchant workspace and 12 registered native mini-program pages.
- Existing assistant is constrained GUIDE/BREW_SUPPORT/MERCHANT_INSIGHT, not a general customer agent loop.
- Existing cloud AI/OCR/ASR credentials and runtime availability must be checked without disclosing secrets.

## Verification record
- New implementation and test evidence to be appended during this goal; do not infer execution from old README claims.

## Refactor progress
- Added independent Administration Web and ADMIN sessions/permission isolation; Merchant Web supports password/invitation login without staff mini-program dependency. Agent report: both Web production builds and backend compile passed; permission and database tests running next.
- Main integrated admin preview (8081), Docker deployment definition and bootstrap environment mapping. No default production admin credentials.
- Customer-only mini-program refactor resumed after a transport interruption; first-phase verification pending.
- Project-local Maven/npm caches prepared. Default-sandbox network access failed; approved dependency download succeeded. No Docker/WSL available. Preparing official portable PostgreSQL 17 + compiled pgvector in .runtime for isolated local integration tests.
- Model protocol reference: https://help.aliyun.com/zh/model-studio/qwen-function-calling. Agent sends tools, app executes calls, observations return to the next model round; no fixed route masquerades as an agent.
- Future API frozen in contracts/customer-agent.md; implementations not yet accepted.

## Errors and resolutions
- Maven wrapper/network dependency failures: recovered with approved project-local downloads. Earlier SecurityConfiguration variable collision fixed by refactor agent; compile then passed.
- Paths guessed during exploration (deploy/docker-compose.yml, com/cloudtea/ai, V4 filename) did not exist; resolved using rg --files. Actual compose files are compose.dev.yml and compose.production.yml.
- No admin Dockerfile from initial UI scaffold: added before referencing it in compose.

## Final local implementation/verification update (2026-09-26)

Earlier sections above are chronological baseline notes, superseded by this update.

- V1..V15 migrations tested on real PostgreSQL 17.11 + pgvector 0.8.1. Windows non-ASCII initdb path was handled with a project-local runtime through an ASCII junction. Test DB remains loopback-only on 55627.
- New customeragent and knowledgegraph modules implement persisted model/tool/observation loop, strict tool policy, confirmation, RAG/real graph traversal, opt-in memory with forgetting, current source revalidation and merchant handoff/reply.
- Global native component mounted on all 11 registered pages; shared store preserves state and guards identity changes. Staff business removed from customer package. Separate merchant/admin surfaces compile and run.
- Full Maven verify/package 134 tests, zero failures/errors/skips. Final successful log: .runtime/full-verify-final.log, 2026-09-26 14:40 CST. Structured list: docs/evidence/customer-agent-backend-tests.json. Provider responses are mocked or local HTTP fixtures; actual DB/services are used.
- Latest customer tests 31/31, merchant tests 13/13; mini static check 11 pages/19 JS; two Web builds passed. WXML phase text corrected to use its Chinese display label and regression checked.
- Actual live state-machine test created confirmed manual handoff. Actual merchant browser sent a resolving reply. Customer API read the reply and still did after backend restart. Evidence IDs and screenshots recorded in docs/customer-agent-handoff.md.
- Browser audit fixed missing confirmed problem description and inherited flex-header layout; admin metrics now count new agent runs. Page reload verified both fixes and captured current screenshots.
- Spring proxy field access bug fixed via JdbcClient/ObjectMapper getters. JdbcClient optional row API corrected. Expired/dismissed confirmation returns 409. V15 fixes withdrawn-source historical answer visibility and memory revocation during in-flight/waiting runs. Unknown model citation markers are removed.
- Windows held the running target JAR and Maven repackage failed after tests passed. Normal Stop-Process reported an internal error and did not stop it; after checking exact command/path, only owned Java PID 45144 was terminated using taskkill. Re-run verify/package succeeded. Launchers now run a separate runtime copy and prefer current build over old bundled JAR.
- PowerShell launcher parsing passed; fake-key offline config format validation passed; missing Key was rejected without echoing credentials. No real cloud startup attempted. Python shell alias was unavailable; bundled Python executed the evidence summarizer. Nonexistent guessed helper paths were resolved through file listing, without creating substitute release artifacts.
- Latest live backend PID 30636, merchant 15612, admin 40144, PostgreSQL 43664 at time of verification. Recheck before any stop/reuse; state files alone are not proof processes are still live.
- User chose Bailian/Qwen, has no WeChat DevTools and explicitly deferred Key setup. No credentials read or printed. No model calls, public deployment, Git initialization, push, PR or new release ZIP.
- Docs now separate passed local checks from pending live-provider/native acceptance. Goal remains active; this turn is progress, not a repeated blocker turn.
- Final import-path audit found root project.config.json lacked the staff-page exclusions present in the nested config. Added both project-root and mini-root-relative exclusions and expanded the existing regression test to cover both supported import locations. Actual WeChat packaging remains an explicit native-tool gate.

## Continuity audit (2026-09-26 15:02 CST)

- Previous goal turn classified as progress (code/config/docs and executed evidence), not a verified wait or no-progress turn.
- Reproduced two gaps with added tests before fixing: conversation action query selected oldest 50 and lost new manual confirmation cards; an in-flight provider response after conversation deletion caused the error handler to throw again while accessing the deleted conversation. Before-fix log: .runtime/agent-continuity-before.log (21 cases, 1 failure, 1 error).
- Repository now prioritizes pending cards and recent settled cards within its 50-row window, then returns chronological display order. Worker treats deleted conversation as terminal; provider failure after deletion is also safely ignored without reconstructing private data.
- Five new cases (including two parameterized deletion outcomes) verify long history, in-flight cancellation, expired-lease replacement fencing, late success and late provider failure. These are controlled interleavings on the real DB, not a load/stress test.
- Full verify/package now 139 passed, zero failures/errors/skips. Log .runtime/full-verify-continuity.log completed 15:02:39 CST. CustomerAgentIntegrationTest now 22 cases. Earlier 134-count entries remain chronological history; current README, handoff doc and structured evidence are updated.
- No cloud credentials/calls or native WeChat execution in this continuation. Full external acceptance gate remains open; this turn made verified implementation progress.
- Deployed the verified build locally by validating/stopping only prior backend PID 30636 and launching separate runtime JAR as PID 25116. Health UP; existing resolved handoff e247604c-a718-4a4f-b5c9-e1e3be01030f still has exactly one merchant reply after restart. Database and Web processes untouched. Current handoff document/README local links pass.

## External environment gate recheck

- After the prior two goal turns retained the same explicit provider/native acceptance gap, the third consecutive observation again found no local Bailian config file, no WeChat CLI on PATH or in the two standard checked locations, and no enabled native mini-program execution tool. User's stated non-installation and decision to defer credentials remain authoritative.
- Read only file existence, selected executable locations, health and non-secret test evidence; did not inspect credentials, call cloud models, install tools or alter the running services. Health UP; full verify record remains 139/139.
- No required in-scope code/documentation work is left that can establish the missing live-provider/native proof without external setup. Blocked audit threshold is met; record goal as blocked rather than claiming completion or repeating unchanged progress updates. Preparation instructions and native/model test scenarios are in docs/customer-agent-handoff.md.
