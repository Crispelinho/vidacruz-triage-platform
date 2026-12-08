# Changelog

All notable changes to the Vida Cruz triage platform are documented in this file. The format follows Keep a Changelog and releases use semantic versioning.

## [Unreleased]

## [1.1.0] - 2026-12-07

### Added

- RAG retrieval and corpus ingestion run on Spring AI `VectorStore` and `EmbeddingModel`, implemented over the service's own pgvector repository (ADR-04 option D). The query text is kept out of OTLP spans and each embedding call is bounded by `clinical.vector-store.embedding-timeout` (#296).
- All chat nodes (Ollama, Gemini, OpenCode) run on Spring AI `ChatClient` (#182).
- Scoped API keys with route authorization, PHI read audit and an optional reviewer key (M-2).
- Default-deny Kubernetes NetworkPolicies with per-flow allow rules, enforced on AKS by Cilium (M-6, #227).
- Jaeger runs in the AKS namespace and receives OTLP traces from both services; the shared trace is verified in Azure (#226).
- pgvector scheduler metrics (`pgvector.jdbc.scheduler.{queued,threads,rejected}`), a Grafana panel pair and two Prometheus alerts for retrieval saturation (#263, #264).
- Per-API-key corpus ingestion quota, 60 documents per hour by default, answering 429 `INGESTION_QUOTA_EXCEEDED` (B-4, #287).
- `observability` CI workflow that runs the dashboard, Prometheus alert rule and pinned Jaeger tests on Linux when the observability stack changes.
- Outbox rows that fail 10 times because of their own content (`RecordTooLargeException`, `SerializationException`) are flagged for review and no longer retried. Broker and network failures never flag a row (#302).
- `/actuator/health` of the clinical service reports DOWN when the urgency consumer subscription has ended (#302).
- `LayerBoundaryTest` enforces the layer boundaries in both services (#303).

### Changed

- Three triage ports moved to `domain.port` and `UrgencyStateUnavailableException` to the clinical domain exceptions (#303).

### Fixed

- Grafana dashboard: Redis latency is divided by the real command rate, units match the plotted values, the JDBC (Hikari) pool is shown, isolated 4xx/5xx responses are counted, a failed scrape no longer makes the error panel show lifetime totals, and counter panels stay green at any volume (#209).
- LLM latency histograms have finer buckets, so calls cut off by the 15 s node timeout no longer read as 22 to 29 s (#209).
- Handled 5xx responses and failed, timed-out or cancelled LLM provider attempts are marked as errors in traces. Their HTTP metric series now carry `ServerErrorResponse` in the `exception` and `error` labels (#209).
- Outbox publication appears in the originating trace as a producer span, with the Kafka `traceparent` header unchanged; a publication cancelled mid-send is marked as failed (#209).
- Monitoring gaps are covered by `triage_outbox_*` gauges, LLM circuit-breaker state metrics and seven Prometheus alert rules; no notification channel is configured. The circuit-breaker alert holds while a node cycles through half-open and clears for an idle half-open breaker (#209).
- The outbox backlog read behind those gauges times out after 10 s and is not run again while in progress, so a hanging query cannot pile up on the connection pool or keep the last healthy values (#209).
- Jaeger is pinned to `2.20.0` in Docker Compose and `k8s/local`, so the Grafana datasource can query it again; later releases removed the query API it uses (#209).
- Test stability: the LLM attempt cancellation test no longer races the node timeout, and the `promtool` tests set the permissions they need on their temporary files (#209).

- pgvector retrieval: inline embedding storage (V7), the query projects after `LIMIT`, the scheduler queue is capped at 25 per thread and saturation answers 503 `RETRIEVAL_SATURATED` instead of queueing without bound (#263). The JDBC pool size is derived from the thread cap (#270).
- Jaeger in-memory traces are bounded (5000 traces, `GOMEMLIMIT=400MiB`), which stops OOM restarts on AKS (#290).
- Connection pools are capped to fit the shared PostgreSQL, and rollouts no longer schedule an extra pod.
- Malformed request input returns the error body and names the field (#259). The clinical error body uses the same keys as triage (`code`, `message`, `correlationId`, `errors`, `field`) (#287).
- Dependency CVEs remediated in both services. The outbox backlog read is bounded, and cancelled publications are marked as failed.
- A status transition whose update returns no result is treated as a lost race, and consultation and discharge events carry `nivel`, so one that arrives before its registration is still applied (#302).
- The LLM circuit breaker counts a call as slow after 10 s instead of 20 s, which was above the 15 s node timeout (#302).
- `k8s/local` renders again after removing the duplicate Jaeger definitions (#301).
- Outbox, RAG and alert documentation matches the implemented behavior (#299, #301).

### Security

- PII is redacted from questions before they reach an external LLM, including the optional OpenRouter node (M-5). Prompt instructions are isolated and answers are checked for grounding (M-1).
- `X-Correlation-Id` is validated before it is echoed or logged (B-3). The report range policy also applies to legacy reports (B-2). Redis requires AUTH in Compose, AKS and `k8s/local`, and Compose ports bind to `127.0.0.1` (B-1, #287).
- Azure identifiers and personal data in the docs are replaced with placeholders (B-5). Secret scans with gitleaks and trivy found no active secret; the 46 history findings are classified (#289).
- The Azure verification scripts require `-PublicHost` and `-Kubeconfig` instead of defaults (#278, #287).
- The triage runtime image applies the Alpine security updates (#300).

### Notes

- Azure verification on `develop` `5d51c8e`: security stack 26/26, R-06 13/13 with the shared trace in Jaeger, chat five-run gate 7/7 on Gemini, Newman 31 requests / 70 assertions with 0 failed (#293, #295). #296 and #299 to #303 were not deployed to Azure, and the environment was deleted after the verification.
- Known limitations: OpenCode has not answered in Azure and LLM billing is not verified (#241); retrieval throughput with Gemini embeddings is not measured (ADR-04); the local Ollama five-run gate misses the 15 s budget (#292); lexical retrieval recalls 2 of 15 paraphrases (ADR-16, #262). ADRs remain `Proposed`.

## [1.0.6] - 2026-11-28

### Fixed

- Swagger UI, `swagger-config` and WebJars are reachable through the gateway `/docs/...` routes without an API key. Both API-key filters now normalize the gateway prefixes injected into the request path before checking public paths, while business endpoints remain protected (#172, issue #171).

### Notes

- Newman on the public Azure host at `6dddcf5` ran 31 requests / 70 assertions with 0 failures after applying the `/ops` health routes to the existing cluster. ADR-05 and ADR-11 remain `Proposed`.

## [1.0.5] - 2026-11-28

### Added

- Strict ArchUnit allow-list for the triage domain: `domain..` and `event.domain..` may depend only on the JDK, Reactor and themselves. Persistence, SQL reports, transactions, response encoding and outbox writes now sit behind domain ports with infrastructure adapters (#166, issue #156).
- Gateway routes for `/ops/{triage,asistente}/health` and `/ops/{triage,asistente}/prometheus` (the latter still requires `X-API-Key`), plus A-5 CI hardening with branch guards, SHA-pinned actions, protected environments and no persisted checkout credentials (#160).

### Fixed

- Swagger UI, WebJars and `/v3/api-docs` are public in both API key filters while business endpoints stay protected (#165, issue #164). Both services now also include the springdoc WebFlux dependency that actually serves those endpoints, and gateway-prefixed health probes no longer require an API key (#169, issue #168).

### Notes

- This release makes no Azure deployment or acceptance claim; ADR-05 and ADR-11 remain `Proposed`.
- OpenRouter chat-gate evidence is recorded, but rotation of the compromised trial key is still pending; no new live provider calls are made here.

## [1.0.4] - 2026-11-28

### Fixed

- Azure PostgreSQL `azure.extensions` Bicep configuration now sets `source: user-override`, so a fresh `provision.ps1` succeeds without a manual parameter change.

## [1.0.3] - 2026-11-28

### Fixed

- Azure PostgreSQL now allow-lists the `vector` extension through Bicep, so the clinical assistant Flyway migration runs on a fresh provision without a manual server parameter.
- The strict G-04 grounded-answer decoder accepts LLM responses wrapped in a markdown JSON code fence while keeping validation of `respuesta` and `fuentes` unchanged.

### Added

- Enunciado compliance matrix documenting coverage of the delivered requirements.

## [1.0.2] - 2026-11-27

### Fixed

- Azure deployment now injects `SPRING_DATASOURCE_PASSWORD`, `SPRING_R2DBC_PASSWORD`, `SPRING_R2DBC_URL` and `SPRING_R2DBC_USERNAME` in the base manifests, matching the local Kubernetes overlay so both services start without manual patching.

## [1.0.1] - 2026-11-27

### Fixed

- Azure deployment builds each service from its module directory so Gradle finds `gradlew` during the image build.

## [1.0.0] - 2026-11-27

First evaluation release of the two-service platform: triage service and clinical assistant service.

### Added

- RF-01/RF-02/RF-03 patient registration, classification and idempotency, with transactional outbox publishing.
- RF-04/RF-05 grounded clinical answers with citations and the operation report; RF-04B urgency projection into Redis.
- RF-06 persisted SLA escalation alerts delivered through a live SSE stream.
- `X-API-Key` authentication and fail-closed validation on both services.
- End-to-end OpenTelemetry propagation across triage, Kafka and the clinical assistant, with a local Jaeger stack and NFR-07 metrics dashboards.
- Local Kubernetes overlay and a reproducible E2E harness with 33/33 passing checks.
- Azure Bicep infrastructure (AKS, PostgreSQL Flexible Server, container registry, identities) and Kustomize manifests with Gateway/HTTPS routes and cert-manager.
- CI validation of the delivered Kubernetes manifests with `kustomize build` and `kubeconform -strict`.
- Opt-in Gemini embeddings with the definitive 768-dimension pgvector schema and TST-RAG verification (5/5 per probe).
- Azure for Students budget of USD 100/year with alerts at 50 % and 80 % of actual spend.
- ADR-10 accepted for the documented evaluation scope; ADR-05 and ADR-11 remain `Proposed` with their verification gates recorded.

### Fixed

- Local Kubernetes tracing and startup against a restricted-cluster database.
- BlockHound reactive compliance and non-blocking outbox publishing.
- `pg_notify` to `LISTEN` alert delivery verified end to end.
- Deployment sizing: reduced pod CPU requests and a single `Standard_B4as_v2` node aligned with the 6-vCPU regional quota.
- README, architecture and ADR evidence alignment across the delivered branches.

### Notes

- ADR-11 still needs a reproducible Azure rerun and secret-hygiene evidence. This tag does not claim formal Azure acceptance.
- Spring Boot 3.5.16 is accepted only for the evaluation scope; production use requires a support contract or migration to Boot 4.1+.
