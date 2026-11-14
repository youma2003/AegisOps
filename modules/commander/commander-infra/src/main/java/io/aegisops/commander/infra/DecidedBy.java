package io.aegisops.commander.infra;

/** Who planned the remediation: the LLM, or the rule-based fallback when the LLM is down. */
public enum DecidedBy {
    LLM, FALLBACK
}
