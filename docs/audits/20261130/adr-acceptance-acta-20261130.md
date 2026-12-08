# Acta de aceptación formal de ADR — reemisión 2026-11-30

**Fecha:** 2026-11-30
**Referencia de orden:** `docs/adr-roadmap.md` §3.3 (Order of acceptance)
**Regla aplicada:** D-ADR-FORMAL, `docs/audits/20261126/open-decisions-register-v2-20261126.md`
**Documento que corrige:** `docs/audits/20261127/adr-acceptance-acta-20261127.md` y su corrección del 2026-11-29. El acta anterior se conserva como registro histórico; no se reescribe su dictamen.

> D-ADR-FORMAL exige emitir el acta en el orden de §3.3 **sólo para ADRs con evidencia completa**. La regla **no autoriza** marcar ADRs como `Accepted` sin que pasen sus propias verificaciones.

Esta reemisión es un registro de evidencia, **no** un cambio de estado. Ningún ADR cambia de estado por este documento.

## 1. Filas corregidas

| ADR | Estado canónico vigente | Corrección aplicada |
|---|---|---|
| ADR-10 — Spring Boot platform and Java baseline | `Accepted — developer-approved baseline for evaluation scope (2026-11-27)` | El acta del 2026-11-27 lo registró como `Proposed` y «sin acta — bloqueado». El archivo canónico `docs/adr/ADR-10-spring-boot-platform-and-java-baseline.md:3,100` registra la aceptación formal por el developer. La línea 86 conserva la frase histórica de que R-02 no marcaba el ADR como Accepted; la línea 100 registra la aceptación posterior. Ambas se respetan: R-02 cerró la decisión de soporte y la aceptación formal llegó después. La aceptación es **sólo para el alcance de evaluación**, no una declaración de soporte OSS para producción. |
| ADR-16 — Lexical retrieval for the delivery | `Proposed` | El acta del 2026-11-27 no tenía esta fila, porque el ADR se registró el 2026-11-28. Se añade como fila 15, fuera del orden §3.3, con bloqueo nominal. No se promueve: `docs/adr/ADR-16-lexical-retrieval-for-delivery.md:3` lo condiciona a las compuertas abiertas de ADR-05. |

## 2. Dictamen por ADR en orden §3.3, con estados vigentes al 2026-11-30

| # | ADR | Estado del ADR | Evidencia vigente | Dictamen |
|---:|---|---|---|---|
| 1 | ADR-01 — Service decomposition | `Proposed` | G-01 sin cerrar; NFR-04/RF-04-B sin resultado ejecutado. TST-RXN pasó pero no cierra estas compuertas. | **Sin acta — bloqueado** |
| 2 | ADR-10 — Spring Boot platform and Java baseline | `Accepted` (alcance de evaluación) | R-02 aceptada por escrito; verificaciones del ADR tildadas; builds reproducibles de ambos servicios en verde (runs 46143013981 y 46153420758). | **ACTA EMITIDA** (§4) |
| 3 | ADR-14 — Database ownership | `Proposed` | Aislamiento Flyway y canal Kafka verificables estáticamente; falta la compuerta CI de revisión de esquema y el bloqueo de despliegue mixto. | **Sin acta — bloqueado** |
| 4 | ADR-03 — Transactional outbox | `Proposed` | XML de outbox sin fallos; abiertos lease concurrente, reclaim, transitorio vs persistente, backoff acotado, retención Kafka de 30 días, alerta NFR-07 y checklist G-T25. | **Sin acta — bloqueado** |
| 5 | ADR-02 — Assistant Kafka consumer | `Proposed` | CA-G-18/CA-G-11 sin aceptar; durabilidad Redis, timeout 60 s / pending-map 1000, CA-G-09, cinco tests DLT y retención ejecutable pendientes. | **Sin acta — bloqueado** |
| 6 | ADR-13 — SLA evaluation | `Proposed` | Abiertos G-06, G-T27, G-T28, T-11/T-12, TST-ESC y NFR-01. | **Sin acta — bloqueado** |
| 7 | ADR-07 — Authentication via API key | `Accepted` | D-ADR-07 cerrado; `X-API-Key` definitivo, JWT rechazado; contrato 401 implementado en ambos servicios. | **ACTA EMITIDA** (ver acta del 2026-11-27, § Acta emitida) |
| 8 | ADR-12 — Idempotency key | `Proposed` | Abiertos G-08/G-07/ADR-03, G-T03/04/05, TST-IDM, expiración 24 h con cleanup activo y T-07. | **Sin acta — bloqueado** |
| 9 | ADR-04 — pgvector JDBC isolation | `Proposed` | Cerradas localmente la carga p95 < 200 ms y la saturación con 503 y métricas; control negativo de BlockHound PASS. Abiertas la decisión del developer entre la Opción A y la implementación real, y las seis ADR previas de §3.3. | **Sin acta — bloqueado** |
| 10 | ADR-05 — Assistant LLM provider | `Proposed` | OD-16, TST-RAG, puerta Ollama de cinco ejecuciones a 15 s y puerta Gemini repetida sobre `develop` posterior al merge de #173 con evidencia ejecutada; costo con estimación de precio y facturación diferida. Abiertos OpenCode en vivo, spike completo de runtime y compuertas residuales de ADR-11. | **Sin acta — bloqueado** |
| 11 | ADR-09 — Circuit breaker / degraded mode | `Proposed` | Sin TST-RES ejecutado; frontera sin coincidencia y métricas pendientes. | **Sin acta — bloqueado** |
| 12 | ADR-08 — Urgency projection store | `ACCEPTED — AMENDED` | Aceptación acotada a Redis+Lua; TST-PJ, edge cases, 503 por Redis y métricas NFR-19 sin ejecutar. | **Sin acta de verificación — bloqueado** |
| 13 | ADR-06 — Notification channel | `Superseded` | ADR-15 (`Accepted`) supersede ambos borradores y prohíbe implementar el webhook. | **Sin acta — no elegible** |
| 14 | ADR-11 — Azure target | `Proposed` | Environment `azure` presente, trace compartido evidenciado, Cilium y R-06 en verde; secret hygiene, muestra de pico de conexiones y soak prolongado siguen abiertos. Debe quedarse al final del orden. | **Sin acta — bloqueado** |
| 15 | ADR-16 — Lexical retrieval (fuera de §3.3, registrado el 2026-11-28) | `Proposed` | Decisión B registrada; recall de paráfrasis 2/15 y un caso de protocolo erróneo por colisión de buckets; condiciones para revisar la Opción A sin cumplir. | **Sin acta — bloqueado** |

## 3. Evidencia cerrada desde el acta del 2026-11-27

- **ADR-04, carga local:** `docs/audits/20261129/pgvector-load.md`. p95 a 20 concurrentes por debajo de 200 ms para 3, 1.003, 1.503, 1.803, 2.003 y 10.003 fragmentos; V7 almacena los vectores inline y la consulta proyecta sólo las filas del `LIMIT`. La saturación devuelve 503 `RETRIEVAL_SATURATED` y aparece en `pgvector.jdbc.scheduler.*`. La cola quedó en 25 tareas por hilo, 104 en total. Medición local con Testcontainers, no Azure.
- **ADR-04, saturación observable:** `docs/audits/20261130/pgvector-saturation-grafana.md`. Cola en 100, 142.748 rechazos equivalentes a los 503 del cliente, alertas `PgvectorSchedulerBacklog` y `PgvectorRetrievalSaturated` en `firing` y luego inactivas. Stack Compose local; la serie de consultas 503 `RETRIEVAL_SATURATED` quedó en 0 porque la carga fue `/clinical/corpus/retrieve`, no `/asistente/consulta`.
- **ADR-11, enforcement de red:** `docs/audits/20261130/aks-networkpolicy-enforcement.md`. 8 NetworkPolicies reconciliadas, smoke con flujos permitidos y denegados, 25/25 PASS en la verificación de seguridad y R-06 13/13. El flujo `assistant → triage` quedó bloqueado, coherente con ADR-01.
- **ADR-11, deploy y traza:** `docs/audits/20261130/azure-deploy-52b9a6f-verification.md` y `docs/audits/20261130/azure-develop-52b9a6f-verification.md`. Deploy `46406069004` en `success` sobre `52b9a6f`; R-06 13/13 con la comprobación de Jaeger corregida; traza compartida de 7 spans en dos servicios. La verificación de Stage 5 sobre `8dd0bab` registró 14 spans en dos servicios (`docs/audits/20261129/azure-stage5-current-verification.md`). La instantánea de `pg_stat_activity` es una muestra puntual, no una serie de pico.
- **ADR-11, filas en base:** `docs/audits/20261130/azure-develop-52b9a6f-verification.md` y `docs/audits/20261129/azure-stage5-current-verification.md`. Estado `CRITICO` / `EN_CONSULTA`, eventos publicados con `intentos=0`, transiciones `REGISTRO`, `ESCALAMIENTO` y `ENTRADA_CONSULTA`, alerta `RESUELTA` y 0 filas que requieran revisión.
- **ADR-11, protección del environment:** `docs/audits/20261130/azure-environment-protection-verification.md`. Se cerró el gap del 2026-11-27 («sin environments configurados»): existe `azure` con `branch_policy`, 9 secretos y 4 variables con scope de environment. La foto de las 08:51Z no mostraba `reviewers` ni `wait_timer` y no pudo leer la lista de ramas; la relectura de las 13:34Z registrada en el addendum del mismo documento —y confirmada de nuevo con `gh api`— muestra `required_reviewers` (`Crispelinho`, `prevent_self_review=false`) y ramas permitidas `develop` y `main`. El `wait_timer` sigue sin valor y las 7 copias a nivel repositorio siguen presentes. Por eso la casilla de secret hygiene permanece sin tildar. Esta acta sólo lee ese estado; no modifica la configuración de GitHub.
- **ADR-05, puertas de chat:** la puerta de cinco ejecuciones de Gemini se repitió sobre `develop` posterior al merge de #173 (run 46161357217); el modelo Ollama configurado registró 5/5 a `rag.llm.timeout=15s` (`docs/audits/20261129/ollama-smaller-model-15s.md`). El costo de inferencia sigue siendo una estimación de precio, no una factura; la verificación de facturación está diferida en el issue #241.
- **Costos, categorías distintas:** infraestructura Azure medida en USD 4.0013; inferencia LLM estimada en USD 0.00. No se alega factura ni export de facturación para la segunda cifra.

## 4. Acta emitida — ADR-10

- **Estado:** `Accepted — developer-approved baseline for evaluation scope (2026-11-27)`. Estado preexistente, no modificado por esta reemisión.
- **Documento canónico:** `docs/adr/ADR-10-spring-boot-platform-and-java-baseline.md`. La aceptación se apoya en la decisión D-ADR-10 / R-02 y en la sección §Verification del propio ADR.
- **Alcance de la evidencia:** Gradle 8.14.8 y Java 21 en ambos servicios, Boot 3.5.16 fijado, CI con Java 21, notas de EOL y migración a Boot 4.1+, y builds reproducibles de ambos servicios en verde. No se alega soporte OSS de producción para Boot 3.5.x.
- **Límite:** esta acta no cierra ADR-11 ni autoriza despliegue, release o promoción de otros ADRs.

## 5. Bloqueos nominales actualizados (sin acta)

Los ADR restantes permanecen en su estado actual. Los bloqueos se registran por nombre, sin inventar resultados ni fechas:

- **G-01, NFR-04 y RF-04-B** (ADR-01).
- **Compuerta CI de revisión de esquema y bloqueo de despliegue mixto** (ADR-14).
- **Lease concurrente, reclaim, transitorio vs persistente, backoff acotado, retención de 30 días, alerta NFR-07 y checklist G-T25** (ADR-03).
- **CA-G-18/CA-G-11, durabilidad Redis, timeout 60 s / pending-map 1000, CA-G-09, cinco tests DLT y retención ejecutable** (ADR-02).
- **G-06, G-T27, G-T28, T-11/T-12, TST-ESC y NFR-01** (ADR-13).
- **G-08/G-07/ADR-03, G-T03/04/05, TST-IDM, expiración 24 h con cleanup activo y T-07** (ADR-12).
- **Decisión del developer sobre ADR-04 y cierre de las seis ADR previas de §3.3** (ADR-04). La carga p95 y la saturación ya tienen evidencia local; la implementación activa usa `PgvectorVectorStoreAdapter` + `VectorRepository` con `JdbcClient` y esquema Flyway, mientras la Opción A propone `PgVectorStore` de Spring AI. Sin esa decisión no se enmienda ni se promueve el ADR.
- **OpenCode en vivo, spike completo de runtime, facturación real (#241) y compuertas residuales de ADR-11** (ADR-05).
- **TST-RES, frontera sin coincidencia y métricas** (ADR-09).
- **TST-PJ, edge cases, cutover, 503 por Redis y métricas NFR-19** (ADR-08).
- **Conflicto ADR-15: no implementar webhook y no marcar ADR-06 como `Accepted`** (ADR-06).
- **Secret hygiene y evidencia operativa** (ADR-11): el environment tiene `required_reviewers` con `prevent_self_review=false` y ramas permitidas `develop`/`main`, pero no `wait_timer` y quedan 7 copias de secretos a nivel repositorio; con un único maintainer con acceso de escritura, la auto-revisión debe seguir permitida. Siguen abiertas la muestra puntual —no serie de pico— de `pg_stat_activity` y el soak prolongado antes de cortar una rama de release.
- **Compuertas de ADR-05** (ADR-16): mientras sigan abiertas, la decisión de retrieval léxico queda `Proposed`; `EMBEDDING_PROVIDER=gemini` continúa como opcional y el umbral operacional se mantiene en 0.20.

Los issues #221, #250 y #241 siguen abiertos. Las excepciones de Trivy registradas en `.trivyignore.yaml` (`CVE-2026-47890` y `CVE-2026-47892`) deben eliminarse antes del 2026-12-31.

## 6. Declaración final

- No se ha cambiado el estado de ningún ADR. ADR-04, ADR-05, ADR-11 y ADR-16 siguen `Proposed`; ADR-10 conserva su estado `Accepted` para el alcance de evaluación; ADR-07, ADR-08 y ADR-15 conservan los suyos.
- ADR-06 sigue `Superseded` y no se implementa el receiver webhook.
- No se ha tocado Azure ni GitHub: sin borrado de secretos, sin borrado de environments, sin cambio de `prevent_self_review`, sin deploy, sin release y sin merge.
- El spike `experiment/adr04-option-a` permanece aislado en su worktree; sus prototipos no están cableados y no forman parte de esta acta.
- Esta reemisión refleja la evidencia disponible al 2026-11-30. Si se cierran las compuertas pendientes, debe reemitirse en el mismo orden §3.3.
