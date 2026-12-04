package io.aegisops.commander.llm.api;

/**
 * The LLM extension (docs/architecture.md, section 3): reads an incident and the runbooks, and proposes a plan.
 *
 * <p>Drivers: {@code llm-rules} (rule-based mapping, the fallback when the LLM is down) and, later,
 * {@code llm-ollama} (LangChain4j + Ollama with RAG over the runbooks). A planner only PROPOSES: it never executes
 * anything; the saga executes the steps, and only actions of {@link io.aegisops.commander.infra.ActionType}.
 */
public interface RemediationPlanner {

    Plan plan(PlanRequest request);
}
