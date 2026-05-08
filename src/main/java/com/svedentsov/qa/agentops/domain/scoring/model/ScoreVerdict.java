package com.svedentsov.qa.agentops.domain.scoring.model;

public enum ScoreVerdict {
    PASS("pass"),
    CONDITIONAL_PASS("conditional_pass"),
    WARN("warn"),
    FAIL("fail"),
    BLOCKED("blocked"),
    NO_DATA("no_data");

    private final String code;

    ScoreVerdict(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
