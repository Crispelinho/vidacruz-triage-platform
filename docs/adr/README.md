# Architecture Decision Records

Start here. This index lists the **canonical** record for each decision, where it is implemented, and what its status means. Superseded drafts and supporting annexes are listed separately so they are not mistaken for open decisions.

## How to read the status

| Status | Meaning in this repository |
|---|---|
| **Accepted** | Decision closed and its verification gates passed. |
| **Proposed** | The decision is **chosen and implemented** (see the *Implemented in* column), but one or more of its own verification gates is still open. Under rule D-ADR-FORMAL an ADR is not marked `Accepted` until those gates pass; the open gates per ADR are listed in [`adr-acceptance-acta-20261127.md`](../audits/20261127/adr-acceptance-acta-20261127.md). |
| **Superseded** | Replaced by the record named in its header. Kept for traceability only; do not implement it. |

`Proposed` therefore does **not** mean "undecided". It means the gates for formal acceptance are still open.

## Canonical decisions

| ADR | Decision | Status | Implemented in |
|---|---|---|---|
| [ADR-01](ADR-01-service-decomposition.md) | Two services: Triage and Clinical Assistant, no synchronous call between them | Proposed | `triage-service/`, `clinical-assistant-service/` |
| [ADR-02](ADR-02-assistant-kafka-consumer.md) | Assistant consumes `triaje.eventos` with reactor-kafka, all four events | Proposed | `TriageEventsConsumer` |
| [ADR-03](ADR-03-transactional-outbox.md) | Transactional outbox for event publication (lease + conditional update claim) | Proposed | `OutboxEventWriter`, `OutboxPublisher` |
| [ADR-04](ADR-04-pgvector-jdbc-isolation.md) | pgvector as vector store; JDBC isolated on a bounded scheduler | Proposed (amended 2026-12-01 to the implemented Option D) | `SpringAiPgvectorStore`, `EmbeddingProviderModel`, `PgvectorVectorStoreAdapter`, `VectorRepository` |
| [ADR-05](ADR-05-assistant-llm-provider.md) | LLM chain (Ollama, Gemini, OpenCode) with Spring AI `ChatClient`; embedding model | Proposed | `ResilientLLMRouter`, `SpringAIChatAdapter`, `PiiRedactingLLMProvider`, `LexicalEmbeddingAdapter` |
| [ADR-07](ADR-07-authentication-api-key.md) | Authentication with `X-API-Key`; JWT rejected | **Accepted** | `ApiKeyAuthenticationFilter` (both services) |
| [ADR-08](ADR-08-urgency-projection-store.md) | Urgency projection in Redis with atomic Lua scripts | **Accepted** (amended) | `RedisUrgencyStateRepository`, `redis/*.lua` |
| [ADR-09](ADR-09-circuit-breaker-degraded-mode.md) | Resilience4j circuit breaker per LLM node; 503 `LLM_UNAVAILABLE` degraded mode | Proposed | `ResilientLLMRouter`, `RAGExceptionHandler` |
| [ADR-10](ADR-10-spring-boot-platform-and-java-baseline.md) | Spring Boot 3.5.x / Java 21 baseline (non-production restriction) | **Accepted** (evaluation scope) | `build.gradle.kts` (both services) |
| [ADR-11](ADR-11-azure-target.md) | Azure target: AKS (amended from the original option) | Proposed | `infra/azure/main.bicep` |
| [ADR-12 (AKS)](ADR-12-aks-deployment.md) | AKS deployment topology and Gateway | **Accepted** | `infra/k8s/`, `*/deployment/k8s/`, `.github/workflows/deploy.yml` |
| [ADR-12 (Idempotency)](ADR-12-idempotency-key.md) | Optional `Idempotency-Key` replay on `POST /triage/pacientes` | Proposed | `TriageRegistrationService`, migration `V3__idempotency_key.sql` |
| [ADR-13](ADR-13-sla-evaluation.md) | SLA evaluation: scheduled job + conditional `UPDATE` (RN-03) | Proposed | `SlaEvaluator`, `SlaEvaluationScheduler` |
| [ADR-14](ADR-14-database-ownership-one-db-per-service.md) | One PostgreSQL database per service + Redis projection | Proposed | `docker-compose.yml`, Flyway migrations per service |
| [ADR-15](ADR-15-persisted-sse-alerts.md) | RF-06 alerts: persisted `medical_alert` rows streamed over SSE | **Accepted** | `SlaEvaluator`, `AlertController`, `AlertChangeListener` |
| [ADR-16](ADR-16-lexical-retrieval-for-delivery.md) | Lexical retrieval for the delivery; Gemini embeddings with re-ingestion deferred | Proposed | `LexicalEmbeddingAdapter`, `clinical-vector-store.embedding-provider` |

> Two records share the number 12. Both keep it: `RequestFingerprint.java` cites ADR-12 for idempotency, and renumbering would require changing application code. Audit documents refer to them as "ADR-12 — Idempotency key" and "ADR-12 — AKS deployment". Each file cross-references the other.

## Open gates for the Proposed records with pending acceptance

Evidence checked on 2026-11-29 (not a status change; see the 2026-11-29 correction in the acta for the full list):

- **ADR-05:** live OpenCode coverage, the full runtime spike and the ADR-11 repository-level secret copies. Billing verification is deferred to issue [#241](https://github.com/Crispelinho/vidacruz-triage-platform/issues/241); the price-based estimate is USD 0.00 for the executed free-tier/local models. The configured Ollama model has 5/5 evidence at the production 15 s timeout, the Gemini five-run gate passed on the merged path, and repo/history/image credential detection is complete. The shared Azure trace is now evidenced by PR #271; pgvector saturation still has local evidence only.
- **ADR-11:** secret hygiene is PARTIAL only because seven repository-level secret copies await the `develop` → `main` release; the `environment: azure` gap and the required-reviewer part are closed ([reconciliation](../audits/20261130/requirements-reconciliation.md)). Rotation is recorded by owner attestation plus GitHub update metadata in [`secret-hygiene-rotation.md`](../audits/20261128/secret-hygiene-rotation.md); credential detection by gitleaks/trivy is recorded in [`secret-scanner-gitleaks-trivy.md`](../audits/20261128/secret-scanner-gitleaks-trivy.md). Azure infrastructure spend is measured at USD 4.0013 (PR #235) and LLM inference cost is estimated at USD 0.00 (PR #242), but the full Azure redeploy succeeded in run #15 at `464c2e3` on 2026-11-29 ([record](../audits/20261129/azure-deploy-run-15.md)); follow-up run #16 also succeeded on the same commit; the shared trace was later evidenced on `52b9a6f` by PR #271 (1 trace / 7 spans / 2 services).

## Superseded records (do not implement)

| File | Replaced by |
|---|---|
| [ADR-05-llm-provider-spring-ai.md](ADR-05-llm-provider-spring-ai.md) | [ADR-05](ADR-05-assistant-llm-provider.md) |
| [ADR-06-escalation-notification-channel-webhook.md](ADR-06-escalation-notification-channel-webhook.md) | [ADR-15](ADR-15-persisted-sse-alerts.md) |
| [ADR-06-notification-channel.md](ADR-06-notification-channel.md) | [ADR-15](ADR-15-persisted-sse-alerts.md) |
| [ADR-07-authentication.md](ADR-07-authentication.md) | [ADR-07](ADR-07-authentication-api-key.md) |
| [ADR-09-circuit-breaker-proposal.md](ADR-09-circuit-breaker-proposal.md) | [ADR-09](ADR-09-circuit-breaker-degraded-mode.md) |

## Annexes (supporting material, not decisions)

| File | Supports | Content |
|---|---|---|
| [ADR-09-architecture-diagram.md](ADR-09-architecture-diagram.md) | ADR-09 | Primary and fallback flow diagrams |
| [ADR-09-failure-scenario-matrix.md](ADR-09-failure-scenario-matrix.md) | ADR-09 | Failure scenarios and expected behavior |
| [ADR-09-model-equivalence-validation.md](ADR-09-model-equivalence-validation.md) | ADR-09 | Validation criteria for an alternative model |

The system-level diagrams are in [`docs/architecture/diagrams.md`](../architecture/diagrams.md).
