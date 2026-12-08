# Final local Kubernetes verification of `e206a59`

## Scope

`e206a59` is the `develop` head after PR #217 (dependency CVE remediation) merged at
`2026-11-29T01:54:54Z`. Both service images were rebuilt from that commit with the in-repo
Dockerfiles, the `k8s/local` overlay was re-applied, both deployments were restarted so the
pods picked up the new image digests, and the full checklist was run on Docker Desktop Kubernetes.
This is **local** evidence only: no Azure resource was created, no public route was used and
no `release`/`main` promotion was performed.

| Item | Value |
|---|---|
| Source commit | `e206a59aa74559d3abb5ba1e168c23bc8c5140e1` |
| Triage image | `sha256:a69c5663a16e6e342fb8c914a35b718793398c58b62c64e3c028b701535785e6` (`triage-service:local`) |
| Assistant image | `sha256:4898480debf2de0d116e38d94b0b5b9829307b6b87b98e10dea448f620134bf9` (`clinical-assistant-service:local`) |
| Container context | `docker-desktop`, namespace `vidacruz`, both deployments at 2/2 |
| Trace id | `14237e7c3a4c4a3f9068a909e489a261` |
| Span id | `c66ebce8c0574ba6` |
| Harness | `scripts/verify-local-k8s-e2e.ps1`, temporary copy with a freshly generated trace context |
| Window | `2026-11-29T09:01:50-05:00` → `2026-11-29T09:04:06-05:00` (about 2m16s) |

## Result

**33 PASS / 0 FAIL**. The metadata-only report is [`local-e206a59-k8s-e2e.txt`](local-e206a59-k8s-e2e.txt);
the raw harness output stays outside the repository.

| Area | Checks | Observed result |
|---|---:|---|
| Health and UI | 3 | Both `/actuator/health` returned 200 `UP`; Jaeger UI returned 200 |
| RF-01 classification | 6 | E1..E6 returned the expected levels with HTTP 201, including the accented E5 fixture as `NO_URGENTE_2` |
| RF-02 lifecycle | 5 | `REGISTRADO` → `EN_CONSULTA` → `ALTA`; invalid transition 409; unknown id 404 |
| RF-16 / RF-04 / RF-03 | 3 | Registration with an explicit `traceparent` returned 201; urgency projection reported active critical alerts; one-minute SLA escalated to `PENDIENTE` |
| RF-06 acknowledgement and SSE | 5 | Invalid body 400 `TRG-004`; acknowledgement 200; duplicate 409 `TRG-009`; SSE heartbeat, live change and resolved event present |
| RF-05 report | 2 | Valid range 200; missing parameters 400 `VALIDATION_ERROR` |
| RF-04 degraded assistant | 1 | `/asistente/consulta` without a provider key returned 503 as expected locally |
| Auth | 2 | Missing and invalid `X-API-Key` returned 401 |
| NFR-07 metrics | 2 | Triage counters and assistant metric series present |
| Outbox → Kafka → trace | 3 | One outbox row carried the fresh trace id; the `triaje.eventos` header contained it; Jaeger returned spans from both services in one trace |

## Image verification

`trivy` 0.76.2 was run against `docker save` exports of the two rebuilt images with
`--severity HIGH,CRITICAL`. Each image has **2 CRITICAL / 0 HIGH**, both `CVE-2026-47890` and
`CVE-2026-47892` in `spring-webflux 6.2.19` — the accepted residual risk recorded in
[`../20261128/cve-remediation.md`](../20261128/cve-remediation.md). Raw scanner output is kept
outside the repository.

Because the image tag `:local` did not change, Kubernetes did not replace the old pods on
`apply`; a `rollout restart` was required. Pod `imageID` values were then checked against the
local digests above before the harness ran.

## Harness correction

Two earlier attempts in this verification window failed for harness reasons, not application
reasons, and are recorded here for provenance:

1. E5 returned 400 `VALIDATION_ERROR` with an empty `errors` list. PowerShell 5.1 sent the
   string body using the ANSI code page, so the accented complaint was invalid UTF-8 and the
   new malformed-input handler rejected it.
2. After sending explicit UTF-8 bytes, E5 returned 201 but `NO_URGENTE`: the BOM-less UTF-8
   `.ps1` was read as ANSI by PowerShell 5.1, turning `"Renovación"` into mojibake before the
   request was built.

Both scripts now carry a UTF-8 BOM and send JSON bodies as explicit UTF-8 bytes with
`charset=utf-8`. No product code was changed for this correction. The final run above is the
first clean run of the unmodified harness.

## Limits

- No Azure deployment, shared Azure trace, billing measurement or quota inspection: the cost,
  Azure and full-runtime gates remain open.
- The local degraded 503 is expected; no provider key is configured and no paid provider was
  called.
- ADR-05 and ADR-11 remain `Proposed`. This result does not authorize promotion to
  `release`/`main`.
