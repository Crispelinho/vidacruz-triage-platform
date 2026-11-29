# VidaCruz — ADR Roadmap (D3)

Status: **living roadmap.** ADR-04, ADR-05, ADR-08, ADR-09 and ADR-11 are on `develop`; ADR-01, ADR-02, ADR-03, ADR-14 is proposed in PR #17; ADR-10 is Accepted/Implemented for evaluation scope on `develop` (https://github.com/Crispelinho/vidacruz-triage-platform/pull/17) and are not duplicated here; ADR-12 and ADR-13 are drafted on `docs/add-remaining-adrs`; ADR-07 is accepted/implemented on `develop`. ADR-15 (RF-06 escalation alerts, LISTEN/NOTIFY + SSE + persisted alert row in the escalation transaction) is **Accepted/Implemented** and supersedes ADR-06. Every other decision remains `Proposed` until the developer approves it.
Sources: `docs/requirements.md` (D1, decision register DEC-01…DEC-15, risks R-01…R-10), `docs/analysis.md` (D0 §16, ADR candidates), `docs/capabilities-map.md` (D2, capabilities C-01…C-11), `deliverables-plan.md` §3 (D3 content plan).

Branch context: the D3–D6 planning set was merged into `develop` through PR #3 (https://github.com/Crispelinho/vidacruz-triage-platform/pull/3); the ADR roadmap audit corrections were merged through PR #11; ADR-04, ADR-08, ADR-09 and ADR-11 were drafted through PR #14 (https://github.com/Crispelinho/vidacruz-triage-platform/pull/14); ADR-01, ADR-03, ADR-10 and ADR-14 are proposed in PR #17 together with ADR-02 and Spec C-05, so this branch does not add competing copies of them; ADR-12 and ADR-13 are drafted on `docs/add-remaining-adrs`; ADR-07 is accepted/implemented on `develop`; ADR-15 supersedes ADR-06 on `develop`.

## 1. Purpose

An ADR records one architectural decision: the context, the alternatives, the decision, and its consequences. This roadmap lists which decisions need an ADR, in what order they must be accepted, and which requirements and capabilities each one affects. It does not repeat the ADR contents.

## 2. Which decisions become ADRs

Not every decision in D1 is architectural. The rule used here: a decision becomes an ADR when it changes a technology, a boundary, a data flow, a security mechanism, or a deployment target. Business rules and API conventions stay in `requirements.md`.

| DEC | Decision (short) | Becomes ADR | Reason |
|---|---|---|---|
| DEC-01 | Classification order and complaint matching | No | Business rule; lives in RN-01 |
| DEC-02 | Escalation state model (`escalado` flag, audit row) | No | Domain model; lives in RF-03 and RN-03 |
| DEC-03 | Event envelope and JSON format | ADR-02 | Messaging contract |
| DEC-04 | SLA evaluation by scheduled job | ADR-13 (new) | Scheduling mechanism changes the runtime design |
| DEC-05 | API key authentication | ADR-07 | Security mechanism |
| DEC-06 | Spring AI behind an interface | ADR-05 | Framework and provider choice |
| DEC-07 | RAG relevance gate and circuit breaker | ADR-09 (circuit breaker and timeout only) | D1 groups both topics in one decision. This roadmap splits their implementation: the relevance gate and citation validation are rules of C-06 (RN-05, R-10); only the breaker and timeout need an ADR. D1 is not changed here |
| DEC-08 | API conventions and status codes | No | Contract rule; lives in API-01…API-06 |
| DEC-09 | Outbox-driven webhook for alerts | ADR-06 | Channel choice |
| DEC-10 | One database per service; Redis only for the projection | ADR-14 (new), ADR-08 | Data ownership changes the deployment and storage design |
| DEC-11 | Report time zone and exclusion rule | No | Report rule; lives in RF-05 and AMB-05 |
| DEC-12 | Version pins (Boot 3.5, Spring Cloud 2025.0.x, Spring AI 1.1.x) | ADR-10 | Platform baseline |
| DEC-13 | Java 21 target | ADR-10 | Part of the platform baseline |
| DEC-14 | Transactional outbox | ADR-03 | Consistency mechanism |
| DEC-15 | Idempotency-Key replay | ADR-12 | Replay storage and semantics |

The original analysis (D0 §16) listed twelve candidates. This roadmap adds two: ADR-13 for the scheduling mechanism (DEC-04) and ADR-14 for database ownership (DEC-10). `docs/analysis.md` §16 now lists fourteen candidates (PR #4), so this point is closed.

## 3. ADR list

| ADR | Decision | Capabilities (D2) | Requirements | Status | Must be accepted before |
|---|---|---|---|---|---|
| ADR-01 | Service decomposition: Triage and Clinical Assistant only | C-01, all | TC-09, §3 of D0 | Proposed | Any change (first ADR) |
| ADR-02 | Kafka messaging and event envelope | C-05 | EVT-01…EVT-04, DEC-03, R-08 | Proposed | C-05, C-07 |
| ADR-03 | Transactional outbox (broker-outage posture closed: backoff only, 2026-11-25) | C-05, C-02, C-03 | DEC-14, R-07 | Proposed | C-05 |
| ADR-04 | Vector store (pgvector) and JDBC isolation | C-06 | DER-06, TC-11, R-03 (no DEC covers pgvector; DEC-06 is Spring AI only) | Proposed | C-06 |
| ADR-05 | LLM provider, framework and embeddings; canonical doc is `ADR-05-assistant-llm-provider.md` (Spring AI draft superseded) | C-06 | DEC-06, DEC-12, RF-04-A | Proposed (lexical default kept by dev decision 2026-11-27; Gemini embedding opt-in; runtime spike harness added) | C-06 |
| ADR-06 | RF-06 notification channel (webhook) | C-09 | RF-06, DEC-09, AMB-10 | Superseded by ADR-15 | C-09 (historical) |
| ADR-07 | Authentication: API key via `X-API-Key` filter | C-10 | DEC-05, NFR-09, NFR-10 | Accepted / Implemented | C-10, and any protected endpoint |
| ADR-08 | Projection store for urgency state (Redis) | C-07 | RF-04-B, DEC-10 | Proposed | C-07 |
| ADR-09 | Degraded mode and circuit breaker (relevance gate and citation validation stay in C-06) | C-06 | DEC-07, NFR-03, R-04, R-10 | Proposed | C-06 |
| ADR-10 | Spring Boot 3.x line and end-of-support risk; Java 21 | C-01 | DEC-12, DEC-13, R-02, R-05 | Accepted / Implemented (evaluation scope) | C-01 |
| ADR-11 | Azure target: AKS on Azure for Students | C-01 (Azure manifests only) | §14 of D0, R-06, ADR-12 | Proposed (amended; clean rerun evidenced, partial) | Azure manifests/IaC in C-01; clean `provision.ps1` + `deploy.yml` rerun [46134085417](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46134085417), fresh budget export and manifest validation recorded; secret hygiene remains open; ADR-10 gate satisfied. Evidence: `docs/audits/20261128/azure-v106-verification.md`, templates `docs/operations/adr11-r06-rerun-evidence-template.md` and `docs/operations/adr11-secret-hygiene-evidence-template.md` |
| ADR-12 | Idempotency-Key replay for registration | C-02 | DEC-15, R-09 | Proposed (accepted as scope by the user) | C-02 |
| ADR-13 | SLA evaluation mechanism (scheduled job, conditional update) | C-04 | RF-03, DEC-04 | Proposed (new) | C-04 |
| ADR-14 | Database ownership: one PostgreSQL per service | C-01, C-02, C-07 | DEC-10 | Proposed (new) | C-01 |
| ADR-15 | RF-06 escalation alerts via persisted row, PostgreSQL LISTEN/NOTIFY and SSE | C-09 | RF-06, DER-03, AMB-10, DEC-09 | Accepted / Implemented | C-09 |

### 3.1 Coherence with the capabilities map (D2)

- **ADR-15 and C-09 (supersedes ADR-06).** ADR-15 is the accepted RF-06 channel: persist a `medical_alert` row in the same Reactor transaction as escalation/audit/outbox, expose active alerts and acknowledgement over HTTP, and stream live changes over SSE backed by PostgreSQL LISTEN/NOTIFY with catch-up replay. ADR-06 webhook remains historical/proposed context only; it must not be implemented. C-09 delivery semantics remain: at least one alert effect, at most one logical alert per escalation (`patient_id` unique / idempotent insert), no duplicate logical alert on retries/restarts.
- **ADR-07 and C-10.** ADR-07 is accepted/implemented: `X-API-Key` validated by a WebFlux filter protects `/triage/**` and `/asistente/**`; health/probes remain public. Authorization rules and data protection stay in C-10. Functional request validation stays in C-02 (VAL rules). ADR-07 must not decide validation.

### 3.2 Open decisions linked to ADRs

These decisions come from D2 §6. OD-3 and OD-4 are recorded as decided in the documents merged through PR #6 (2026-11-24); neither needs an ADR. OPEN-09/OPEN-10 and G-T29 were closed on 2026-11-25 as Option A with a 7-day configurable outbox retention (see `docs/decisions/OPEN-09-10-outbox-durability-recovery.md`). OD-5 was closed by the Developer/User on 2026-11-27 at 5 years for the immutable clinical audit record. OD-16 was recorded by the Developer/User on 2026-11-27 and amended on 2026-11-28 to authorize the M-5 regex scrubber for all external LLM nodes (Gemini, OpenCode and opt-in OpenRouter); its zero-PII rule still requires authoring control and wire-level tests and does not redefine OD-5. Each remaining open decision is resolved only when the linked ADR or design is accepted.

- **OD-3 — Retention of `triaje.eventos`.** Linked to ADR-02 (retention is part of the messaging contract) and ADR-08 (rebuilding the projection after losing its store, including the option of a snapshot plus replay). Decided (2026-11-24): Kafka retains 30 days; full reconstruction uses the durable history EventoHistorico in Triage (DER-09), so ADR-08 does not need a snapshot for correctness. The open item is OD-5, the retention period of EventoHistorico.
- **OD-4 — Maximum span of an operational report range.** Decided (developer, 2026-11-24): 90 calendar days, inclusive, in UTC, as recorded in `requirements.md` and `capabilities-map.md`. Not architectural, so no ADR; RF-05 (C-08) records the value in its design.
- **OD-5 — Retention period of `EventoHistorico`.** Closed by the Developer/User on 2026-11-27 at **5 years**. The durable record itself was decided by OPEN-09/OPEN-10 (Option A, 2026-11-25), and G-T29 closed at 7 days for the operational outbox. OD-5 is only the clinical retention of the immutable audit record; it is distinct from OD-16 and from the 7-day outbox cleanup. The production retention policy is recorded, but no purge implementation exists yet because there is no `EventoHistorico` table in the current code.
- **OD-16 — Prompt privacy for cloud LLM nodes.** Recorded by the Developer/User on 2026-11-27 and linked to ADR-05: sending the grounded prompt to `gemini` and `opencode` is approved under a zero-PII rule. `GroundedPrompt` sends only the question plus retrieved protocol fragments; `contexto_paciente` is validated but not forwarded. No automated PII scrubber exists, so the rule depends on prompt authoring. OD-5 is not redefined by this decision.

### 3.3 Order of acceptance

ADR-01, then ADR-10, ADR-14, ADR-03, ADR-02, ADR-13, ADR-07, ADR-12, then the Assistant decisions ADR-04, ADR-05, ADR-09, ADR-08, and last ADR-06 and ADR-11. The reason: foundation and data ownership first, because every capability depends on them; delivery-related choices last, because they depend on Azure access (R-06).

ADR-11 stays last. C-01 is first in §5 of the capabilities map, so its local delivery part (Dockerfiles, docker-compose, CI) starts before ADR-11; only its Azure manifests wait for it.

### 3.4 Alternative coverage

The ADR template (§5) requires at least two alternatives. The ADRs added or revised here satisfy that rule; the missing alternatives were added from the source analysis, not attributed to the decision register:

- ADR-05 (DEC-06): Spring AI and LangChain4j are in the framework comparison sourced from official documentation; concrete model-provider alternatives remain pending acceptance.
- ADR-07 (DEC-05): "No authentication" was added as the rejected security alternative.
- ADR-12 (DEC-15): "Global-key-only scope" was added as the rejected replay-scope alternative.
- ADR-06 (superseded) and ADR-13 add their alternatives from AMB-10/G-T09/G-T10/G-T11 and DEC-04/C-04 respectively; ADR-15 records the accepted persisted-SSE alternative.
- ADR-01, ADR-03, ADR-10 and ADR-14 are covered by PR #17, which is the single home for those drafts; their alternatives are not restated in this branch.

The open values listed in §4 are still blocking acceptance; an ADR with a pending value remains `Proposed`.

## 4. Decisions that need the developer before acceptance

These are choices, not analysis. Each one is blocking acceptance of its ADR.

- **ADR-05 LLM provider.** The Spring AI versus LangChain4j comparison cites official documentation. The C17 chain (`ollama,gemini,opencode`) and the 768-dimension schema are recorded by the Developer/User, and the hybrid WebClient amendment and OD-16 privacy policy are in the canonical ADR. TST-RXN passed per work unit and in Ubuntu CI (run [46032155156](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46032155156)); TST-RAG passed with `gemini-embedding-2` (run [46045071910](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46045071910)) and R-07 verified the chat endpoint/id and one latency sample. Developer decision 2026-11-27: keep lexical embedding (threshold 0.20) as default for offline one-command startup and intact V4/V6 seeds; Gemini embedding remains opt-in. Runtime config spike harness added (`RuntimeConfigSpikeTest`, ApplicationContextRunner, offline). ADR-05 stays Proposed because deferred billing verification, live OpenCode coverage, the full runtime spike and the ADR-11 verification gates are still open; the price-based estimated cost is USD 0.00 for the executed free-tier/local models. No equivalence of features is assumed.
- **ADR-15 RF-06 channel (closed by ADR-15).** The accepted channel is persisted alerts + PostgreSQL LISTEN/NOTIFY + SSE. No external webhook receiver is required; webhook mock remains historical ADR-06 context only.
- **ADR-07 authentication (closed).** `X-API-Key` is definitive and JWT is rejected. ADR-07 is Accepted/Implemented in both services; roadmap table/status aligned.
- **ADR-11 Azure target.** Amended 2026-11-27: AKS on Azure for Students in `northcentralus`, `Standard_B4as_v2` node and PostgreSQL Flexible `Standard_B1ms`, with a US$100/year budget and 50 %/80 % alerts to configure; the earlier Container Apps proposal is superseded/historical. The R-06/T-24 execution record is in `docs/operations/despliegue-azure-y-pruebas.md` and the IaC default now matches the recorded SKU, but the environment is retired and a reproducible rerun, budget-alert evidence and secret hygiene are still pending; manifest validation is automated in CI and the ADR-10 gate is satisfied. Evidence templates added: `docs/operations/adr11-r06-rerun-evidence-template.md`, `docs/operations/adr11-secret-hygiene-evidence-template.md`.
- **ADR-10 support risk (closed).** R-02 written acceptance recorded 2026-11-27; verification gates/evidence recorded; ADR-10 accepted for evaluation scope by developer approval on 2026-11-27. Not a production OSS support claim; Boot 4.1+ migration/commercial support remains the post-delivery path.

## 5. ADR template

Every ADR file is written as `docs/adr/ADR-NN-<slug>.md` with this structure:

```
# ADR-NN: <decision title>

Status: Proposed | Accepted | Superseded by ADR-MM
Date: YYYY-MM-DD
Deciders: <developer>

## Context
Forces and constraints, with requirement IDs (RF, RN, NFR, DEC, R).

## Decision drivers
Measurable criteria the decision must satisfy (latency, failure behavior, delivery deadline).

## Alternatives considered
At least two. For each one: description, pros, cons, and why it was rejected.

## Decision
The chosen option, in one paragraph.

## Consequences
Positive, negative, and what it forces on other capabilities (C-xx).

## Risks and mitigations
Risk IDs (R-xx) and how they are reduced.

## Verification
The test or evidence that shows the decision holds (TST or NFR IDs).
```

Completion criterion for an ADR: it has at least two alternatives, names the affected requirement and capability IDs, and states a verification step. An ADR without a verification step is not accepted.

## 6. Completion criteria for this deliverable

1. Every DEC-01…DEC-15 is classified in §2 as ADR or not, with a reason.
2. Every ADR in §3 names at least one capability from `capabilities-map.md` and at least one requirement or risk ID from `requirements.md`.
3. Every ADR in §3 appears in the order in §3.3 without a forward dependency.
4. The difference from D0 §16 (twelve to fourteen) is recorded in §2.
5. Every decision in §3.2 is linked to the ADR or design that resolves it or records its accepted value; decisions still open are not marked approved.
6. No ADR content is written in this file; the template in §5 is the only structure defined here.
