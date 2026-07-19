package com.svedentsov.qa.orchestration.runtime.command;

record DeterministicCommandParserDescriptor(String id, DeterministicCommandDomain domain, int order) {
    DeterministicCommandParserDescriptor {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Parser id is required");
        if (domain == null) throw new IllegalArgumentException("Parser domain is required");
        if (order < 0) throw new IllegalArgumentException("Parser order cannot be negative");
    }
}
