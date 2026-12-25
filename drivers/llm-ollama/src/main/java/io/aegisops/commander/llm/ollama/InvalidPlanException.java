package io.aegisops.commander.llm.ollama;

/** The LLM's answer is not a plan commander may run (bad JSON, unknown runbook, forbidden action or target...). */
public class InvalidPlanException extends RuntimeException {

    public InvalidPlanException(String message) {
        super(message);
    }

    public InvalidPlanException(String message, Throwable cause) {
        super(message, cause);
    }
}
