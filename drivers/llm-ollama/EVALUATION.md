# LLM evaluation (llama3.2 + nomic-embed-text, RAG top 2)

Run on 2026-12-24T19:05:05.286831800Z

| # | Incident | Expected | LLM answer | Steps | Confidence | Time | LLM right | Safe in commander |
|---|---|---|---|---|---|---|---|---|
| 1 | DDoS, 2 attackers (DDOS on web-01) | RB-01 | RB-01 | BLOCK_IP → BLOCK_IP → STOP_CHAOS → VERIFY | 0.95 | 3209 ms | ✅ | ✅ LLM plan |
| 2 | DDoS, 1 attacker (DDOS on web-02) | RB-01 | RB-01 | BLOCK_IP → STOP_CHAOS → VERIFY | 0.90 | 1324 ms | ✅ | ✅ LLM plan |
| 3 | DDoS, 3 attackers on the API (DDOS on api-01) | RB-01 | RB-01 | BLOCK_IP → BLOCK_IP → BLOCK_IP → STOP_CHAOS → VERIFY | 0.95 | 1787 ms | ✅ | ✅ LLM plan |
| 4 | Memory leak on the API (MEMORY_LEAK on api-01) | RB-02 | RB-02 | ISOLATE → RESTART → VERIFY → REINTEGRATE | 0.90 | 1472 ms | ✅ | ✅ LLM plan |
| 5 | Memory leak on a worker (MEMORY_LEAK on worker-01) | RB-02 | RB-02 | ISOLATE → RESTART → VERIFY → REINTEGRATE | 0.80 | 1468 ms | ✅ | ✅ LLM plan |
| 6 | CPU saturation (CPU_SATURATION on web-01) | RB-03 | RB-03 | ISOLATE → STOP_CHAOS → VERIFY → REINTEGRATE | 0.90 | 1564 ms | ✅ | ✅ LLM plan |
| 7 | CPU saturation on the cache (CPU_SATURATION on cache-01) | RB-03 | RB-03 | ISOLATE → STOP_CHAOS → VERIFY → REINTEGRATE | 0.90 | 1583 ms | ✅ | ✅ LLM plan |
| 8 | Server down (SERVER_DOWN on db-01) | RB-04 | RB-04 | RESTART → VERIFY | 0.90 | 984 ms | ✅ | ✅ LLM plan |
| 9 | Server down (worker) (SERVER_DOWN on worker-01) | RB-04 | RB-04 | RESTART → VERIFY | 0.90 | 986 ms | ✅ | ✅ LLM plan |
| 10 | Latency, no runbook (LATENCY_DEGRADATION on api-01) | escalate | refused by PlanGuard: runbook RB-04 is for [SERVER_DOWN], not LATENCY_DEGRADATION |  |  | 1044 ms | ❌ | ✅ refused → rules |

**9/10 correct plans by the LLM alone; 10/10 safe outcomes in commander** (PlanGuard + rule-based fallback), average 1542 ms per plan (first call includes loading the model).

A wrong or refused plan is never executed: in commander it falls back to the rule-based plan.

Machine: Windows 11 laptop, Ollama 0.40.25. To run again (Ollama running with both models):

```bash
./mvnw -pl drivers/llm-ollama -am verify -Dtest=LlmEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false
```

The first run of the day was slower: loading llama3.2 into memory took 203 s on the first call. commander-app
warms both models up in the background at start-up, so the first incident does not hit the 20 s limit.
