package io.aegisops.commander.llm.ollama;

import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The planner commander actually uses when the LLM is on: the LLM first, the rules when the LLM cannot answer.
 * <pre>
 * circuit OPEN?  ──yes──▶ rule-based plan at once ("circuit open")
 *     │ no
 * LLM plan within the time limit (20 s)? ──no (timeout, Ollama down, bad JSON, forbidden step)──▶ rule-based plan
 *     │ yes
 * the LLM's plan
 * </pre>
 * Circuit breaker (Resilience4j): when half of the last 4 calls failed, the circuit opens and, for 30 s, every incident
 * goes straight to the rules without waiting for a dead LLM; then one call tries the LLM again (half-open).
 * <p>
 * A fallback plan keeps {@code fallbackUsed=true} and says why in its raw JSON, so the post-mortem shows it.
 * Metrics: {@code aegis.llm.plan} (timer, tag {@code source=llm|fallback}), {@code aegis.llm.fallback} (counter,
 * tag {@code reason}), {@code aegis.llm.circuit.state} (0 closed, 1 open, 2 half-open).
 */
public final class ResilientPlanner implements RemediationPlanner, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ResilientPlanner.class);

    private final RemediationPlanner llm;
    private final RemediationPlanner rules;
    private final long timeoutMs;
    private final CircuitBreaker circuit;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final MeterRegistry meters;
    private final Timer llmTimer;
    private final Timer fallbackTimer;

    public ResilientPlanner(RemediationPlanner llm, RemediationPlanner rules, OllamaProperties settings, MeterRegistry meters) {
        this.llm = llm;
        this.rules = rules;
        this.timeoutMs = settings.timeout().toMillis();
        this.circuit = CircuitBreaker.of("llm-planner", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.window())
                .minimumNumberOfCalls(settings.window())
                .failureRateThreshold(settings.failureRate())
                .waitDurationInOpenState(settings.openFor())
                .permittedNumberOfCallsInHalfOpenState(1)
                .build());
        this.meters = meters == null ? new SimpleMeterRegistry() : meters;
        this.llmTimer = Timer.builder("aegis.llm.plan").tag("source", "llm")
                .description("Time to get a remediation plan").publishPercentileHistogram().register(this.meters);
        this.fallbackTimer = Timer.builder("aegis.llm.plan").tag("source", "fallback")
                .description("Time to get a remediation plan").publishPercentileHistogram().register(this.meters);
        Gauge.builder("aegis.llm.circuit.state", circuit, c -> switch (c.getState()) {
                    case CLOSED -> 0;
                    case OPEN, FORCED_OPEN -> 1;
                    default -> 2;
                }).description("LLM circuit breaker: 0 closed, 1 open, 2 half-open").register(this.meters);
        circuit.getEventPublisher().onStateTransition(e ->
                log.warn("LLM circuit breaker: {}", e.getStateTransition()));
    }

    @Override
    public Plan plan(PlanRequest request) {
        if (!circuit.tryAcquirePermission()) {
            return fallback(request, "circuit-open", "the LLM failed repeatedly: circuit open, rules used directly");
        }
        long start = System.nanoTime();
        Future<Plan> call = executor.submit(() -> llm.plan(request));
        try {
            Plan plan = call.get(timeoutMs, TimeUnit.MILLISECONDS);
            long took = System.nanoTime() - start;
            circuit.onSuccess(took, TimeUnit.NANOSECONDS);
            llmTimer.record(took, TimeUnit.NANOSECONDS);
            log.info("Incident {}: plan by the LLM ({} ms): {} ", request.incident().id(), took / 1_000_000,
                    plan.runbookCode() == null ? "escalate" : plan.runbookCode());
            return plan;
        } catch (TimeoutException e) {
            call.cancel(true);
            circuit.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, e);
            return fallback(request, "timeout", "no answer from the LLM within " + timeoutMs + " ms");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            circuit.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, cause);
            String reason = cause instanceof InvalidPlanException ? "invalid-plan" : "error";
            return fallback(request, reason, cause.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            call.cancel(true);
            return fallback(request, "interrupted", "interrupted while waiting for the LLM");
        }
    }

    /** The rule-based plan, marked as a fallback with the reason (kept in raw_json for the post-mortem). */
    private Plan fallback(PlanRequest request, String reason, String detail) {
        long start = System.nanoTime();
        Counter.builder("aegis.llm.fallback").tag("reason", reason)
                .description("Incidents planned by the rules because the LLM could not").register(meters).increment();
        Plan plan = rules.plan(request);
        fallbackTimer.record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        log.warn("Incident {}: LLM not used ({}: {}), rule-based plan instead", request.incident().id(), reason, detail);
        String raw = "{\"fallbackReason\":\"" + reason + "\",\"detail\":" + quote(detail)
                + ",\"rules\":" + (plan.rawJson() == null ? "null" : plan.rawJson()) + "}";
        return new Plan(plan.runbookCode(), plan.rootCause(), plan.confidence(), plan.steps(), plan.model(), true, raw);
    }

    CircuitBreaker.State circuitState() {
        return circuit.getState();
    }

    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> b.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return b.append('"').toString();
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
