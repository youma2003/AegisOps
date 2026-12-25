# Niche technology integration — M3: an AI incident commander (LangChain4j + Ollama)

**Owner:** M3 (commander). **Code:** `drivers/llm-ollama/` (the driver), `extensions/llm-service-api/` (the contract),
`drivers/llm-rules/` (the fallback), wired in `apps/commander-app`.

## 1. What it does

When shield-engine raises a critical alert, commander opens an incident and needs a **remediation plan**: which runbook
applies, and its steps for *this* incident (which IPs to block, which server to isolate or restart, then verify).

Without the niche technology, a fixed table maps the anomaly type to a runbook (`llm-rules`). With it, a **local
language model** reads the incident and the most relevant runbooks, explains the root cause, picks the runbook and
writes the steps. Nothing leaves the machine: the model runs in Ollama.

```
CriticalAnomalyDetectedEvent ──► commander ──► RemediationPlanner (extension API)
                                                  │
                         ┌────────────────────────┴──────────────────────────┐
                         ▼                                                   ▼
              ResilientPlanner (llm-ollama)                       RuleBasedPlanner (llm-rules)
      time limit 20 s + circuit breaker  ── any failure ──►          table: type → runbook
                         │
          RunbookRetriever (RAG)  ──►  OllamaRemediationPlanner  ──►  PlanGuard  ──►  Plan
   nomic-embed-text + pgvector          llama3.2, JSON schema          safety rules
```

## 2. Technologies and versions

| Piece | Choice | Why |
|---|---|---|
| LLM framework | **LangChain4j 1.25.0** (`langchain4j`, `langchain4j-ollama`, BOM in the root pom) | the Java standard; chat models, embeddings, document splitters, vector stores behind interfaces |
| Model server | **Ollama** (tested with 0.40.25), local, `http://localhost:11434` | free, offline, no API key, no data sent outside |
| Chat model | **llama3.2** (3B, 2 GB) | small enough for a laptop CPU, good at structured answers |
| Embedding model | **nomic-embed-text** (768 dimensions) | small (274 MB), made for retrieval |
| Vector store | **pgvector** in commander's own PostgreSQL (`langchain4j-pgvector` 1.25.0-beta35) | no extra server: the `pgvector/pgvector:pg16` image is already the team's database |
| Resilience | **Resilience4j 2.4.0** circuit breaker + a time limit on a virtual thread | "LLM down → rule-based fallback" is a project requirement |
| Metrics | Micrometer → Prometheus → Grafana | see §7 |

## 3. How it fits the Pyramid (extension + driver)

The whitepaper's own example of an *extension* is a language model with interchangeable *drivers*:

- `extensions/llm-service-api`: `RemediationPlanner.plan(PlanRequest) → Plan`. Plain Java, no LangChain4j.
- `drivers/llm-rules`: the rule-based driver (always present, bean `ruleBasedPlanner`).
- `drivers/llm-ollama`: the LLM driver. Its `OllamaPlannerConfiguration` only exists when
  `aegis.llm.ollama.enabled=true`; it then registers `ResilientPlanner` as the `@Primary` planner, which wraps the
  rule-based one as its fallback.

`commander-service-impl` only knows the extension API. This is **checked by ArchUnit** on every build
(`architecture-tests`: `commanderUsesThePlannerOnlyThroughTheExtensionApi`, `theExtensionApiKnowsNoDriver`). Turning the
LLM off is one property; replacing Ollama by another provider is a new driver, with no change in commander.

## 4. The pipeline, step by step

### 4.1 RAG: find the runbooks that matter (`RunbookRetriever`)

1. **Indexing (lazy, incremental).** Each runbook (markdown, in `commander_db.runbook`) is cut by
   `DocumentSplitters.recursive(500, 50)` into chunks, embedded by nomic-embed-text and stored in the table
   `runbook_chunk` (created by Flyway `V6__runbook_chunk.sql`: `embedding vector(768)`, `text`, `metadata JSON`).
   The metadata keeps the runbook code, its title and a **SHA-256 of its content**: a runbook is re-indexed only when
   its text changed (old chunks removed first). A runbook added through the REST API is picked up at the next incident.
2. **Search.** The incident (type, server, severity, suspect IPs) becomes a query; pgvector returns the closest chunks
   (cosine); the best chunk per runbook is kept, and the **2 best runbooks** go into the prompt with their excerpt.

### 4.2 Ask the model for a structured plan (`OllamaRemediationPlanner`)

- A system prompt states the rules (only the given runbook codes, only the allowed actions, one BLOCK_IP per suspect
  IP, VERIFY at the end, "NONE" if nothing fits).
- The answer is forced into a **JSON schema** (Ollama structured outputs): `runbookCode` is an *enum* of the given codes
  + `NONE`, `action` an enum of the allowed actions (UNBLOCK_IP is not offered), `target` an enum of the suspect IPs +
  the server. The model physically cannot answer free text or invent an IP.
- Temperature 0, no retries: same incident → same plan.
- The JSON is read with Jackson; `NONE` means "escalate to a human"; the confidence is clamped to [0, 1].

### 4.3 Never trust the model: `PlanGuard`

Even inside the schema a plan can be wrong. `PlanGuard.check` refuses a plan (→ `InvalidPlanException` → fallback) when:

| Rule | Example it stops |
|---|---|
| the runbook is one of those given | an invented `RB-99` |
| the runbook applies to this anomaly type (its `When: anomaly type X` line) | "server down" runbook for a latency problem (found by the evaluation, see §6) |
| 1 to 12 steps, no duplicates | an empty or looping plan |
| no UNBLOCK_IP | undoing the protection |
| BLOCK_IP only on an IP of the alert | blocking an innocent address |
| every other action on the incident's server | restarting the database for a web-01 problem |
| REINTEGRATE only after ISOLATE | putting back a server that was never removed |
| a VERIFY step | closing without checking |

### 4.4 Resilience: `ResilientPlanner`

- **Time limit:** 20 s (`aegis.llm.ollama.timeout`), the call runs on a virtual thread.
- **Circuit breaker:** over the last 4 calls, ≥ 50 % failures → OPEN for 30 s: every incident goes straight to the rules
  (no waiting on a dead Ollama), then one test call (HALF-OPEN).
- **Fallback:** the rule-based plan, marked `fallbackUsed=true`; the `ai_decision.raw_json` keeps the reason
  (`timeout`, `error`, `invalid-plan`, `circuit-open`, `interrupted`) and the detail, shown on the dashboard.
- **Warm-up:** at start-up both models are loaded in the background (a cold llama3.2 took 203 s on its first answer).
- **Human in the loop stays:** a CRITICAL incident whose plan confidence is < 0.7 waits for an SRE's approval
  (role SRE, JWT). The rules' confidence is 0.6, so a fallback plan for a critical incident always asks a human.

## 5. Configuration

```properties
aegis.llm.ollama.enabled=${AEGIS_LLM_ENABLED:false}       # off by default: CI and laptops without Ollama
aegis.llm.ollama.base-url=${OLLAMA_BASE_URL:http://localhost:11434}
aegis.llm.ollama.chat-model=${OLLAMA_MODEL:llama3.2}
aegis.llm.ollama.embedding-model=${OLLAMA_EMBEDDING_MODEL:nomic-embed-text}
aegis.llm.ollama.timeout=20s
# also: top-runbooks=2, failure-rate=50, window=4, open-for=30s
```

Set-up once: install Ollama, then `ollama pull llama3.2` and `ollama pull nomic-embed-text`.
Run: `AEGIS_LLM_ENABLED=true bash docs/demo/start-demo.sh start` (or `--aegis.llm.ollama.enabled=true`).

## 6. Evaluation (real model, not mocked)

`LlmEvaluationTest` sends 10 incidents to the real llama3.2 (it is skipped when Ollama is not running, e.g. on CI) and
writes `target/llm-evaluation.md`. Result kept in [`drivers/llm-ollama/EVALUATION.md`](../drivers/llm-ollama/EVALUATION.md):

- **9/10 correct plans by the LLM alone**, about 1.5 s per plan once the model is loaded.
- The 10th case (a latency problem with no runbook) got the "server down" runbook with confidence 0.90. This led to the
  PlanGuard "applies to this anomaly type" rule: now refused → rules → escalated to a human.
- **10/10 safe outcomes in commander**: no wrong plan gets through. The test asserts both numbers (≥ 7/10 correct,
  10/10 safe), so a model or prompt change that makes things unsafe fails the build.

The same case happened again in the live chain (shield-engine raised a LATENCY_DEGRADATION alert): log
`LLM not used (invalid-plan: runbook RB-04 is for [SERVER_DOWN], not LATENCY_DEGRADATION), rule-based plan instead`,
incident ESCALATED, metric `aegis_llm_fallback_total{reason="invalid-plan"}` = 1.

## 7. Observability of the AI

| Metric | Meaning |
|---|---|
| `aegis_llm_plan_seconds` (histogram, tag `source=llm|fallback`) | plan latency, p95 in Grafana |
| `aegis_llm_fallback_total` (tag `reason`) | how often and why the rules took over |
| `aegis_llm_circuit_state` | 0 CLOSED, 1 OPEN, 2 HALF-OPEN |
| `aegis_incidents_opened_total`, `aegis_incidents_closed_total` (tag `outcome`), `aegis_incident_duration_seconds` | incidents and MTTR |

Dashboard **"AegisOps overview"** (`deploy/grafana/dashboards/aegisops-overview.json`), started with
`docker compose -f deploy/docker-compose.yml --profile monitoring up -d` → http://localhost:3000.

## 8. Tests

| Test | What it proves | Needs |
|---|---|---|
| `PlanGuardTest` (7) | every safety rule | nothing |
| `OllamaRemediationPlannerTest` (5) | prompt contains the retrieved runbooks, schema enums, JSON parsing, NONE → escalate | fake chat model |
| `ResilientPlannerTest` (5) | timeout, error, invalid plan and open circuit all fall back, with the right metric | fakes |
| `LlmPlannerWiringTest` (2, commander-app) | with Ollama unreachable the app still plans DDoS with RB-01 (fallback); pgvector round trip on the Flyway table | Docker (Testcontainers) |
| `LlmEvaluationTest` | quality on 10 real cases | Ollama + both models |

## 9. Limits (said honestly)

- A 3B model on CPU: good on these 4 runbooks, not a general SRE. PlanGuard and the human approval are what make it safe.
- Indexing runs at the first incident after a runbook change; with two commander replicas at the same time, both could
  index (harmless duplicates are removed at the next change). One replica is the deployment target.
- The confidence is the model's own estimate, not a calibrated probability.
