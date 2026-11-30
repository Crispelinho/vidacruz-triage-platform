# Azure stage 5 verification on current `develop`

- **Date:** 2026-11-29
- **Target:** `develop` `01b8cbc`, deploy run `46324034190` (`2026-11-29T23:34:17Z`)
- **Public host:** `<public-host>` (intentionally not reproduced here)
- **Acceptance criteria:** `docs/operations/test-execution-plan.md:121-163`

## Scope

Re-execution of the Stage 5 checks on the currently deployed `develop` head. This record reports counts and decisions only. Raw Newman JSON, Kubernetes secret values and patient names are not committed.

The API keys were read from the Kubernetes Secrets and kept in process variables. TLS on the public host was validated normally: **no `--insecure` / `curl -k` flag was used**. The historical scripts at `scripts/verify-azure-r6.ps1:25,99` and `scripts/verify-azure-chat-five-runs.ps1:30,47` still pass `-k`; the historical R-06 check at `scripts/verify-azure-r6.ps1:149` still expects Jaeger to be absent. Both assumptions were corrected only in temporary copies under `%TEMP%`, without modifying the repository.

## Results

| Check | Result | Criteria |
|---|---|---|
| Newman collection | **31 requests / 70 assertions / 0 failures** | `docs/operations/test-execution-plan.md:109-119` |
| R-06 live flow | **13 PASS / 0 FAIL** | `docs/operations/test-execution-plan.md:121-130` |
| Chat gate | **7/7 probes, 35/35 runs** | `docs/operations/test-execution-plan.md:134-145` |
| PostgreSQL row level | All expected rows and states; **0** rows needing review | `docs/operations/test-execution-plan.md:147-163` |
| Shared trace in Jaeger | **1 trace / 14 spans / 2 services** | Previously open item in `docs/operations/adr11-r06-rerun-evidence-template.md:73` |

### Newman

Ran the canonical sanitized collection from `docs/audits/20261128/VidaCruz.azure-no-secrets.postman_collection.json`. Its variables already contain the base URL and each request appends `/triage` or `/asistente`; passing those suffixes again as `--env-var` duplicates the path and produces 401/404. The canonical runner `scripts/run-azure-newman-sanitized.ps1:24-31` overrides only the two API keys. Result: 31/70/0, including both `/ops` readiness routes, registration, state transitions, SLA alert acknowledgement and the assistant endpoints.

### R-06

13/13 checks passed: triage and assistant health, critical registration carrying a `traceparent`, SLA escalation to `PENDIENTE` with `slaMinutos=5`, acknowledgement sequence `400`/`200`/`409`, SSE snapshot/heartbeat/live/resolved, transition to `EN_CONSULTA`, five real-provider chat calls citing `PROTO-001`, Kafka delivery carrying the same `traceparent`, and Jaeger present in the cluster.

### Chat gate

Seven probes × five runs: `PROTO-001`, `PROTO-002`, four `PROTO-003` variants (4 %, 6.5 %, 9 % and altered mental state) and the diabetes negative. All 35 runs returned `200`; positives cited the expected protocol with `modelo_usado=gemini/gemini-3.5-flash-lite`, and the negative returned `fuentes=[]`, the fixed answer and `modelo_usado=none`.

### Row level (temporary pod inside AKS)

The synthetic patient is `CRITICO` / `EN_CONSULTA` with `sla_minutos=5`. Its three outbox rows (`paciente_registrado`, `paciente_escalado`, `paciente_en_consulta`) are all published with `intentos=0` and `requiere_revision=false`; the registration and transition rows carry their own `traceparent`, while the timer-driven escalation does not. Two outbox rows matched the verification trace. Audit transitions are `REGISTRO → ESCALAMIENTO → ENTRADA_CONSULTA`, and the medical alert is `RESUELTA`, acknowledged and resolved after 5.18 minutes. Zero outbox rows require review. The pod used `secretKeyRef` for its database password, issued `SELECT` statements only, and was deleted after the run.

### Shared trace

Both service ConfigMaps set `TRACING_SAMPLING_PROBABILITY=1.0` and export to `http://jaeger:4318/v1/traces`. A query to `GET /api/traces/7c2e9b41d8a64f30b5e7c1a9f2d6b845` over the Jaeger 2.20 API returned one trace with 14 spans across two processes:

- `triage-service`: 12 spans, including `http post /triage/pacientes` and `triaje.eventos publish`
- `clinical-assistant-service`: 2 spans, both `triaje.eventos receive`

This is the cross-service trace that was still missing from the Azure record.

### Jaeger UI exposure

The Jaeger service is `ClusterIP` with no external IP, and there is no HTTPRoute or Ingress for it; the UI was reachable only through `kubectl port-forward`. In the verification trace, span tag keys contain no patient or credential fields. The two API keys, two database passwords and the Gemini/OpenCode keys held by the services were each compared against the trace payload and none appeared. No patient names or complaints were present.

## Limits

- The 16-URL documentation smoke from `docs/operations/test-execution-plan.md:105-107` is not fully re-counted here; the two `/ops` readiness routes were verified by Newman.
- Peak connection usage during rollout and a longer soak window are outside this record.
- This document records evidence; it does not close an issue or change an ADR status by itself.

## Reproduction

```powershell
# Keys are read from Kubernetes Secrets by each script and are never printed.
scripts/run-azure-newman-sanitized.ps1 -Kubeconfig '<kubeconfig>' -PublicHost '<public-host>'
scripts/verify-azure-r6.ps1 -Kubeconfig '<kubeconfig>' -PublicHost '<public-host>'
scripts/verify-azure-chat-five-runs.ps1 -Kubeconfig '<kubeconfig>' -PublicHost '<public-host>'
scripts/verify-azure-db-rowlevel.ps1 -Kubeconfig '<kubeconfig>' -PatientId '<synthetic-uuid>' -TraceId '7c2e9b41d8a64f30b5e7c1a9f2d6b845'
```

Raw reports stay in `%TEMP%` and are not committed. No credential values, subscription identifiers, patient names or complaints appear in this record.
