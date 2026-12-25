package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The LLM planner (LangChain4j + Ollama): finds the closest runbooks (RAG), asks the model for a plan in a fixed JSON
 * shape, reads it and runs it through {@link PlanGuard}. It never executes anything: the saga does, after a human
 * approves when needed. Any problem (Ollama down, bad JSON, a forbidden step) is thrown; {@link ResilientPlanner}
 * then uses the rule-based plan.
 * <p>
 * Structured output: the JSON schema sent with the request lists the only runbook codes, actions and targets allowed,
 * so Ollama constrains the model's answer to them; PlanGuard checks again anyway.
 */
final class OllamaRemediationPlanner implements RemediationPlanner {

    static final String NO_RUNBOOK = "NONE";

    static final String SYSTEM = """
            You are the incident commander of AegisOps, a self-healing server fleet.
            Given an incident and the runbooks that may apply, choose ONE runbook and list its steps for THIS incident.
            Rules:
            - Use only the runbook codes given. If none fits, answer runbookCode "NONE" and no steps.
            - Use only these actions: BLOCK_IP, ISOLATE, REINTEGRATE, RESTART, STOP_CHAOS, VERIFY.
            - BLOCK_IP targets one suspect IP of the alert (one step per IP). Every other action targets the incident's server.
            - Follow the runbook's order, and include a VERIFY step.
            - rootCause: one short sentence. confidence: between 0 and 1, how sure you are of this plan.
            Answer with the JSON object only.""";

    private static final List<String> ACTIONS = Arrays.stream(ActionType.values())
            .filter(a -> a != ActionType.UNBLOCK_IP).map(Enum::name).toList();

    private final ChatModel chat;
    private final RunbookRetriever retriever;
    private final String model;
    private final int topRunbooks;
    private final JsonMapper json = JsonMapper.builder().build();

    OllamaRemediationPlanner(ChatModel chat, RunbookRetriever retriever, String model, int topRunbooks) {
        this.chat = chat;
        this.retriever = retriever;
        this.model = model;
        this.topRunbooks = topRunbooks;
    }

    @Override
    public Plan plan(PlanRequest request) {
        Incident incident = request.incident();
        List<RunbookRetriever.Match> matches = retriever.closest(describe(request), request.runbooks(), topRunbooks);
        ChatRequest chatRequest = ChatRequest.builder()
                .messages(SystemMessage.from(SYSTEM), UserMessage.from(prompt(request, matches)))
                .responseFormat(format(request, matches))
                .build();
        String answer = chat.chat(chatRequest).aiMessage().text();
        return PlanGuard.check(read(answer, incident), request);
    }

    /** What the RAG search looks for: the incident in words. */
    static String describe(PlanRequest request) {
        Incident i = request.incident();
        return i.type() + " incident on server " + i.serverKey() + ", severity " + i.severity()
                + (request.suspectIps().isEmpty() ? "" : ", suspect IPs " + String.join(", ", request.suspectIps()));
    }

    static String prompt(PlanRequest request, List<RunbookRetriever.Match> matches) {
        Incident i = request.incident();
        StringBuilder p = new StringBuilder();
        p.append("Incident: ").append(i.type()).append(" on server ").append(i.serverKey())
                .append(", severity ").append(i.severity()).append('\n');
        p.append("Suspect IPs from the alert: ")
                .append(request.suspectIps().isEmpty() ? "none" : String.join(", ", request.suspectIps())).append("\n\n");
        p.append("Runbooks that may apply, closest first:\n");
        for (RunbookRetriever.Match m : matches) {
            Runbook r = m.runbook();
            p.append("--- ").append(r.code()).append(": ").append(r.title())
                    .append(String.format(" (similarity %.2f)%n", m.score())).append(r.content().strip()).append("\n\n");
        }
        if (matches.isEmpty()) {
            p.append("(none found)\n");
        }
        return p.toString();
    }

    /** The JSON shape of the answer, with the allowed values of this request only. */
    private ResponseFormat format(PlanRequest request, List<RunbookRetriever.Match> matches) {
        List<String> codes = Stream.concat(matches.stream().map(m -> m.runbook().code()), Stream.of(NO_RUNBOOK))
                .distinct().toList();
        List<String> targets = Stream.concat(request.suspectIps().stream(), Stream.of(request.incident().serverKey()))
                .distinct().toList();
        JsonObjectSchema step = JsonObjectSchema.builder()
                .addEnumProperty("action", ACTIONS)
                .addEnumProperty("target", targets)
                .required("action", "target")
                .build();
        JsonObjectSchema root = JsonObjectSchema.builder()
                .addEnumProperty("runbookCode", codes)
                .addStringProperty("rootCause")
                .addNumberProperty("confidence")
                .addProperty("steps", JsonArraySchema.builder().items(step).build())
                .required("runbookCode", "rootCause", "confidence", "steps")
                .build();
        return ResponseFormat.builder().type(ResponseFormatType.JSON)
                .jsonSchema(JsonSchema.builder().name("RemediationPlan").rootElement(root).build())
                .build();
    }

    /** The model's JSON → a Plan (not yet checked). */
    Plan read(String answer, Incident incident) {
        JsonNode root;
        try {
            root = json.readTree(answer == null ? "" : answer);
        } catch (JacksonException e) {
            throw new InvalidPlanException("the model did not answer JSON: " + abbreviate(answer), e);
        }
        if (root == null || !root.isObject()) {
            throw new InvalidPlanException("the model did not answer a JSON object: " + abbreviate(answer));
        }
        String code = text(root, "runbookCode");
        String rootCause = text(root, "rootCause");
        if (rootCause == null || rootCause.isBlank()) {
            rootCause = incident.type() + " on " + incident.serverKey();
        }
        double confidence = Math.max(0, Math.min(1, root.path("confidence").asDouble(0)));
        if (code == null || code.isBlank() || NO_RUNBOOK.equals(code)) {
            return Plan.escalate(rootCause, model, false);
        }
        List<PlannedStep> steps = new ArrayList<>();
        for (JsonNode s : root.path("steps")) {
            String action = text(s, "action");
            String target = text(s, "target");
            try {
                steps.add(new PlannedStep(ActionType.valueOf(action), target));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new InvalidPlanException("invalid step " + s, e);
            }
        }
        return new Plan(code, rootCause, confidence, steps, model, false, answer);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static String abbreviate(String s) {
        return s == null ? "null" : s.length() <= 200 ? s : s.substring(0, 200) + "…";
    }

    @Override
    public String toString() {
        return "OllamaRemediationPlanner[" + model + ", actions " + ACTIONS.stream().collect(Collectors.joining(",")) + "]";
    }
}
