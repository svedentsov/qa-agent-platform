package com.svedentsov.qa.orchestration.runtime.loop;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.regex.Pattern;

/** Shared immutable limits and compiled patterns used by narrow decision components. */
final class DecisionRuleConstants {

    static final Pattern NAMED_SCALAR_ARGUMENT = Pattern.compile(
        "(?:^|[\\s,;])([A-Za-z][A-Za-z0-9_.-]*)\\s*[:=]\\s*(\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'|true|false|null|-?\\d+(?:\\.\\d+)?|[A-Za-z0-9_.-]+)",
        Pattern.CASE_INSENSITIVE
    );
    static final Pattern SHORT_TMS_TEST_CASE_ID = Pattern.compile("\\bTC-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern SHORT_TMS_REQUIREMENT_ID = Pattern.compile("\\bREQ-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern MISTYPED_TMS_TEST_CASE_ID = Pattern.compile("\\bTC[OО0]-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);

    static final String UNTRUSTED_SOURCE_CONTENT = "UNTRUSTED_SOURCE_CONTENT";
    static final int MAX_AGENT_EVIDENCE_ITEMS = 5;
    static final int MAX_AGENT_EVIDENCE_EXCERPT_CHARACTERS = 4_000;

    static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
}
