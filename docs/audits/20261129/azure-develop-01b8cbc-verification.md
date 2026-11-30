# Acta — Redeploy Azure y verificación reviewer keys (develop)

> Evidencia de verificación del artefacto desplegado desde `develop`. No incluye secretos, valores de credenciales ni JSON crudo de Newman. Issue de seguimiento: [#258](https://github.com/Crispelinho/vidacruz-triage-platform/issues/258).

## Metadatos

| Campo | Valor |
|---|---|
| Fecha (UTC) | 2026-11-29 23:34:17Z — 2026-11-30 (verificación) |
| Responsable | Sesión técnica (acceso Azure CLI con cuenta `cristhiancarpiojp@unimagdalena.edu.co`) |
| Branch origen | `develop` |
| SHA verificado / desplegado | `01b8cbce3be370f81654597a4437cf085f8435fa` |
| SHA corto | `01b8cbc` |
| `develop` al abrir el PR | `d54c8524ca0003846bd6ff7428fa9fbfc5c14520` — solo commits de documentación desde `01b8cbc`; sin cambios de servicio |
| Entorno | `azure` (GitHub Environment, cost-controlled) |
| Workflow | `.github/workflows/deploy.yml` (`workflow_dispatch`) |
| Run deploy vigente | [46324034190](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46324034190) — `success` |
| Run deploy previo | [46320980622](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46320980622) — `success` sobre `464c2e31`, reemplazado por el run vigente |
| Ventana cost-controlled | Coordinada por el usuario; presupuesto LOW en alerta ($2.89 sobre umbral $2.50, límite $5.00) |

## Correcciones verificadas

- `az` está instalado en `C:\Program Files\Microsoft SDKs\Azure\CLI2\wbin\az.cmd`, versión `2.93.0`. No estaba en el `PATH` de la sesión, por eso la lectura inicial fue incorrecta.
- `origin/develop` verificado con `git fetch`: `01b8cbce3be370f81654597a4437cf085f8435fa`.
- El run [46324034190](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46324034190) desplegó `01b8cbc`; los pods corrientes usan imágenes con ese tag.

## Ejecución del deploy

- Fallos previos por OIDC (`AADSTS700016`) en runs `46310960018`, `46317177554`, `46317671019` y `46317829381`. Corregidos antes del run vigente.
- Run vigente: `azure/login`, `kubelogin` y `Build, push and deploy` completos con `conclusion=success`.
- Completado: `2026-11-29T23:38:16Z`.

## Estado del clúster (namespace `vidacruz`)

| Pod | Estado | Restarts | imagen |
|---|---|---:|---|
| `triage-service-7f589b5bbf-9fkjt` | Running | 0 | `.../triage-service:01b8cbce3be370f81654597a4437cf085f8435fa` |
| `triage-service-7f589b5bbf-hmcmx` | Running | 0 | `.../triage-service:01b8cbce3be370f81654597a4437cf085f8435fa` |
| `clinical-assistant-service-75f9766445-dg9b2` | Running | 0 | `.../clinical-assistant-service:01b8cbce3be370f81654597a4437cf085f8435fa` |
| `clinical-assistant-service-75f9766445-l28l8` | Running | 0 | `.../clinical-assistant-service:01b8cbce3be370f81654597a4437cf085f8435fa` |
| `jaeger-d7c9c5f5b-gj4fx` | Running | 0 | `jaegertracing/jaeger:2.20.0` |

- Los cuatro pods de servicio están `Ready` y con `RESTARTS=0`.
- No hay contenedores anteriores: `kubectl logs --previous --tail=60` no devolvió logs previos para esos pods.
- Init container `apache/kafka:3.9.1` terminó con `Exit Code=0` en cada pod, como esperado.

## Verificación de secretos (solo nombres)

| Secreto K8s | Claves configuradas |
|---|---|
| `triage-service-secrets` | `TRIAGE_API_KEY`, `TRIAGE_DB_PASSWORD`, `TRIAGE_REVIEWER_API_KEY`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_R2DBC_PASSWORD` |
| `clinical-assistant-service-secrets` | `ASSISTANT_API_KEY`, `ASSISTANT_DB_PASSWORD`, `ASSISTANT_REVIEWER_API_KEY`, `GEMINI_API_KEY`, `OPENCODE_API_KEY`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_R2DBC_PASSWORD` |

- `TRIAGE_REVIEWER_API_KEY`: `configured=true`.
- `ASSISTANT_REVIEWER_API_KEY`: `configured=true`.
- No se leyeron ni registraron valores. La ruta funcional **sí fue ejecutada** sobre `01b8cbc`, sin imprimir credenciales ni cuerpos:

| Ruta | Key | Status | Resultado |
|---|---|---:|---|
| `GET /triage/pacientes/{id}` | `TRIAGE_REVIEWER_API_KEY` | 200 | PASS (scope `triage:read`) |
| `POST /asistente/consulta` | `ASSISTANT_REVIEWER_API_KEY` | 200 | PASS (scope `query`) |
| `GET /asistente/estado-urgencias` | `ASSISTANT_REVIEWER_API_KEY` | 200 | PASS |
| `GET /ops/triage/prometheus` | `TRIAGE_REVIEWER_API_KEY` | 403 | PASS (sin scope `metrics:read`) |
| `GET /ops/asistente/prometheus` | `ASSISTANT_REVIEWER_API_KEY` | 403 | PASS (sin scope `metrics:read`) |
| `GET /ops/triage/prometheus` | owner | 200 | PASS (scope completo) |
| `GET /ops/asistente/prometheus` | owner | 200 | PASS |

- Nota: `TriageScopes.REVIEWER = {READ, WRITE}` y `ClinicalScopes.REVIEWER = {QUERY}`; ninguno incluye `METRICS`. El `403` en Prometheus es el comportamiento diseñado. `docs/operations/despliegue-azure-y-pruebas.md` sugiere usar la reviewer key para `/ops/*/prometheus`; esa instrucción está desactualizada y no se modificó en esta pasada.

## Gates reruneados

| Gate | Resultado | Evidencia / detalle |
|---|---:|---|
| Security stack (`scripts/verify-azure-security-stack.ps1`) | **25/25** | Reportes locales: `%TEMP%\azure-security-stack-01b8cbc.txt` (24/25 inicial) y `%TEMP%\azure-security-stack-01b8cbc-rerun.txt` (25/25) |
| Contrato público y health (16 URLs) | PASS 16/16 | Swagger triage/asistente y readiness sin API key |
| 401 sin key / con key inválida | PASS | `status=401`, cuerpo NFR-20 |
| 200 con key owner sobre paciente sintético | PASS | `status=200`. El fixture original ya no existía; se creó uno nuevo vía `POST /triage/pacientes` (`201`, `CRITICO`) y se reruneó el script con ese `PatientId`. |
| Auditoría de lectura PHI | PASS | 1 línea `PHI read ... keyId=owner`; nunca se registra el valor de la key |
| NetworkPolicies presentes | PASS | 8 objetos: `allow-dns-egress`, `clinical-assistant-service`, `default-deny-all`, `jaeger`, `kafka`, `kafka-topic-init`, `redis`, `triage-service` |
| Tag de imagen vs SHA desplegado | PASS | Ambos deployments usan `01b8cbce...` |
| Reviewer keys por nombre | PASS | Ambas `configured=true` |
| Reviewer keys ruta funcional | PASS | 200 en rutas de negocio, 403 en `/ops/*/prometheus` (sin scope `METRICS`); owner 200 en Prometheus |
| PostgreSQL `max_connections` | PASS (lectura) | `value=50`, `source=system-default` |
| R-06 (`scripts/verify-azure-r6.ps1`) | **13/13** | Reporte local: `%TEMP%\azure-r6-01b8cbc.txt`. Incluye SLA, RF-06 SSE, chat 5/5 y propagación de `traceparent` en el consumidor Kafka. El ítem «Jaeger in Azure» del script versionado verifica **presencia del workload** (`scripts/verify-azure-r6.ps1:149` aún espera Jaeger ausente); la traza compartida se verificó por separado en `docs/audits/20261129/azure-stage5-current-verification.md:42-47`. |
| Chat 7×5 (`scripts/verify-azure-chat-five-runs.ps1`) | **35/35** | Reporte local: `%TEMP%\azure-chat-01b8cbc.txt` |
| Row-level DB (`scripts/verify-azure-db-rowlevel.ps1`) | PASS | Reporte local: `%TEMP%\azure-db-rowlevel-01b8cbc.txt`. `0` filas `requiere_revision`; traza R-06 presente en outbox; transiciones/alerta consistentes. |
| Newman (colección sin secretos) | **70/70** | Reporte local: `%TEMP%\newman-01b8cbc-utf8-summary.txt`. `31/31 requests`, `70/70 assertions`, `0` fallos. |

Nota sobre el fixture: el `PatientId` del script (`16476d7d-...`) no existe en el recurso recreado. El rerun usó un paciente sintético recién creado (`03a7ab53-80f3-490c-b4f8-228a6be097ae`), sin datos reales de pacientes. No se modificó el script versionado.

Nota sobre Newman: las dos primeras corridas dieron `31/31 requests` y `69/70 assertions`, con el mismo fallo en `E5 · NO_URGENTE_2 (recetario)`. La causa fue una copia local de la colección en `%TEMP%` escrita con doble codificación (`RenovaciÃ³n` en lugar de `Renovación`) por `git show | Set-Content -Encoding utf8` en PowerShell 5.1. El caso aislado con el payload correcto clasificó `NO_URGENTE_2` 12/12. No hubo regresión del servicio: la tercera corrida, con la colección UTF-8 original del repo, pasó `31/31 requests` y `70/70 assertions`.

## Otros hallazgos

- **Cilium no presente en el clúster**: `az aks show -g vidacruz-rg -n vidacruz-aks` devuelve `networkDataplane=azure`, `networkPlugin=azure`, `networkPolicy=none`; no hay DaemonSet `cilium` en `kube-system` ni en otros namespaces. Por lo tanto, las 8 NetworkPolicies existen pero **no hay prueba de enforcement real**. El cambio de #227 no se aplicó al cluster existente (requiere ventana de mantenimiento/reimage).
- **Jaeger: traza compartida verificada después de la corrida inicial**: en la verificación original el Service era `ClusterIP` con puertos `16686/4317/4318` y las trazas consultadas correspondían a health checks y schedulers, sin spans de `POST /triage/pacientes` ni `POST /asistente/consulta`. Esa observación quedó **superada** por el rerun registrado en `docs/audits/20261129/azure-stage5-current-verification.md:42-47` (PR #257, mergeado en `develop` como `d54c852`): una traza R-06 con 14 spans y 2 servicios (`triage-service` con `triaje.eventos publish`, `clinical-assistant-service` con `triaje.eventos receive`). La UI sigue sin exponerse fuera del clúster y los tags no contienen credenciales ni datos de pacientes (`docs/audits/20261129/azure-stage5-current-verification.md:49-51`). No se modificó la configuración OTLP.
- `GET /triage/pacientes` devolvió `405` con key owner; no es un endpoint de listado, así que no sirve para confirmar si el paciente sintético existe.

## Trazabilidad CI/SHA

- Run vigente con CI de deploy verde para `01b8cbc`: [46324034190](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46324034190).
- Run previo verde para `464c2e31`: [46320980622](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46320980622), reemplazado.
- Gates ejecutados sobre `01b8cbc`: security stack 25/25, R-06 13/13, Chat 7×5 35/35, row-level DB PASS y Newman 70/70.
- La cobertura de trazas compartidas en Jaeger quedó registrada en `docs/audits/20261129/azure-stage5-current-verification.md:42-47` (PR #257, mergeado en `develop` como `d54c852`). No está incluida en los reportes crudos locales de esta acta.

## Límites / pendientes

- [x] Re-seed del paciente sintético y rerun del security stack: **25/25** sobre `01b8cbc`. Fixture usado: `03a7ab53-80f3-490c-b4f8-228a6be097ae`.
- [ ] Aplicar el cambio Cilium en ventana de mantenimiento y hacer smoke test allowed/denied antes de afirmar enforcement de NetworkPolicy.
- [x] Rerun R-06 (13/13), Chat 7×5 (35/35) y row-level DB (PASS) sobre `01b8cbc`.
- [x] Traza compartida R-06 verificada en Jaeger: 1 traza, 14 spans, 2 servicios (`docs/audits/20261129/azure-stage5-current-verification.md:42-47`). No fue necesario cambiar OTLP.
- [x] Cerrar Newman 70/70 con la colección UTF-8 original del repo.
- [x] Probar ruta funcional con reviewer keys sin exponer valores: 200 en negocio, 403 en Prometheus.
- [ ] Budget alerts 50%/80% y rotación/higiene real de secretos: verificar estado actual.
- [ ] Evidencia de workload reducido ADR-05 en AKS pendiente.
- [ ] ADR-05 y ADR-11 permanecen `Proposed`.

## Decisión / siguiente paso

- Esta acta se presenta como PR de documentación sobre `develop`, con issue [#258](https://github.com/Crispelinho/vidacruz-triage-platform/issues/258) (`status:approved`, `type:docs`).
- Todos los gates ejecutables sobre `01b8cbc` pasaron: security stack 25/25, R-06 13/13, Chat 35/35, row-level DB PASS, Newman 70/70 y reviewer keys funcionales. La traza compartida en Jaeger quedó verificada en `docs/audits/20261129/azure-stage5-current-verification.md:42-47`; sigue abierto Cilium/enforcement.
- No promover a `release/vX.Y.Z` ni a `main` mientras queden gates críticos abiertos.
