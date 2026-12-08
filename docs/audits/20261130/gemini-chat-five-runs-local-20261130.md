# Gate 5 (Gemini chat, cinco ejecuciones) — repetición local, 2026-11-30

Estado: **PASS** en el código de la rama `claude/adr05-gemini-gate5-028592` (base `24cc06a`). Este informe no cambia el estado de ADR-05, que sigue en **Proposed**.

## Qué se ejecutó

- **Test:** `GeminiChatVerificationTest` (`clinical-assistant-service/src/test/java/com/vidacruz/clinical/integration/GeminiChatVerificationTest.java`), el mismo test del gate del 28 de noviembre (run 46138624850 y repetición 46161357217).
- **Protocolo:** PROTO-001, PROTO-002 y PROTO-003, 5 ejecuciones por pregunta, regla 5/5 por pregunta. Además, una mutación determinista de cita inválida y dos preguntas negativas que no deben llamar al LLM.
- **Modelo:** `gemini-3.5-flash-lite` (valor por defecto del test), transporte Spring AI `GoogleGenAiChatModel` por `SpringAIChatAdapter`.
- **Recuperación:** léxica local, `top-k=4`, umbral 0.20. Sin llamada externa de embeddings.
- **Entorno:** `GEMINI_API_KEY` presente en la sesión local. Testcontainers con `pgvector/pgvector:pg17`. Java 17 y Gradle wrapper del módulo. La clave no se escribió en ningún fichero del repo ni en este informe.
- **Ejecución:** `./gradlew test --tests "*GeminiChatVerificationTest"` desde una copia del módulo en `C:\tmp\gate5` (ver incidencia 1). Inicio 2026-11-30T16:35 UTC aprox., fin 16:35:41 UTC según `finishedAt`.

## Resultados

| Pregunta | Protocolo | Runs que pasan | Latencia (ms) | Modelo usado |
|---|---|---|---|---|
| ¿Cuáles son las medidas iniciales ante una crisis hipertensiva? | PROTO-001 | 5/5 | 3734, 869, 799, 794, 939 | `gemini/gemini-3.5-flash-lite` |
| ¿Cuándo se administra el primer antibiótico en sepsis? | PROTO-002 | 5/5 | 640, 818, 767, 745, 648 | `gemini/gemini-3.5-flash-lite` |
| ¿Cómo se clasifica y rehidrata la deshidratación pediátrica? | PROTO-003 | 5/5 | 1430, 1229, 1039, 1189, 1186 | `gemini/gemini-3.5-flash-lite` |

- Cada ejecución positiva devolvió la cita del protocolo esperado (`citationCount=1`, `evidenceProtocol` igual al protocolo de la pregunta).
- **Cita inválida (mutación determinista):** rechazada con `InvalidCitationException`. El LLM sí fue llamado y la respuesta cruda se pudo parsear.
- **Negativas (2/2):** `noEvidence=true`, aviso fijo, `llmCalled=false`.
- **Llamadas al LLM totales:** 16 (15 positivas + 1 mutación).
- **Coste:** no medido. No se consultó ninguna API de facturación.
- La primera ejecución de PROTO-001 (3734 ms) incluye el arranque en frío de la primera llamada. El resto de latencias están entre 640 y 1430 ms.

Artefacto: [`gemini-chat-five-runs-local-20261130-results.json`](gemini-chat-five-runs-local-20261130-results.json). No contiene texto de preguntas ni respuestas, ni la clave (comprobado: 0 coincidencias con el valor de `GEMINI_API_KEY`).

## Incidencias del intento

1. **Primer y segundo intento fallaron por ruta, no por el gate.** Gradle lanzó `ClassNotFoundException` al cargar clases de test existentes (`CorpusControllerTest`, `CorrelationHeaderHandlingTest`, etc.), y `GeminiChatVerificationTest` ni llegó a ejecutarse. Tras `gradlew clean` el fallo se repitió. El repositorio está en una ruta con acentos (`Pruebas técnicas`), y el classpath de Gradle aparece URL-codificado en esa ruta. La hipótesis es probable pero **no está confirmada como causa raíz**: se comprobó solo que el mismo test pasa desde una copia en ruta ASCII. No se ha probado si el suite completo falla igual en esa ruta.
2. **Workaround usado:** copia del módulo (sin `build/` ni `.gradle/`) en `C:\tmp\gate5`, y ejecución allí. No se modificó ningún fichero del repo.

## Qué no cubre este informe

- Esta ejecución es **local**, no en GitHub Actions. El gate del 28 de noviembre se ejecutó en Actions con el secreto del entorno `azure`. La evidencia es equivalente en protocolo, pero es otro entorno de ejecución.
- No cubre la ruta `WebClient` legacy ni la del `OpenRouter`.
- Ollama y OpenCode siguen sin evidencia de cinco ejecuciones con proveedor real.
- Coste medido: pendiente (billing deferido).
- El runtime spike completo y ADR-11 siguen abiertos.

## Pendientes

- Decidir si el gate local cuenta para ADR-05 o si hay que repetirlo en Actions sobre `develop` tras merge (la nota de ADR-05 ya pide validar el workflow `gemini-chat-verification.yml` desde la rama por defecto).
- Investigar la causa de la incidencia de ruta con acentos en Gradle (¿afecta al pipeline de CI local o solo a esta máquina?).
- Actualizar el estado de ADR-05 solo con aprobación explícita; este informe no lo modifica.
