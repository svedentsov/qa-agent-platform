package com.svedentsov.qa.pushquality.application.port.identity;

/**
 * Permission codes consumed by Push Quality application capabilities.
 */
public final class PushCapabilityCodes {

    public static final String PROFILE_READ = "PUSH_QUALITY_PROFILE_READ";
    public static final String PROFILE_EDIT = "PUSH_QUALITY_PROFILE_EDIT";
    public static final String PROFILE_PUBLISH = "PUSH_QUALITY_PROFILE_PUBLISH";
    public static final String LLM_TRACE_READ = "PUSH_QUALITY_LLM_TRACE_READ";
    public static final String EVALUATION_READ = "PUSH_QUALITY_EVALUATION_READ";
    public static final String DICTIONARY_EDIT = "PUSH_QUALITY_DICTIONARY_EDIT";
    public static final String PROMPT_EDIT = "PUSH_QUALITY_PROMPT_EDIT";
    public static final String EVALUATOR_CREATE = "PUSH_QUALITY_EVALUATOR_CREATE";
    public static final String EVALUATOR_EDIT = "PUSH_QUALITY_EVALUATOR_EDIT";
    public static final String EVALUATOR_ARCHIVE = "PUSH_QUALITY_EVALUATOR_ARCHIVE";
    public static final String EVALUATOR_RESTORE = "PUSH_QUALITY_EVALUATOR_RESTORE";
    public static final String EVALUATOR_DELETE = "PUSH_QUALITY_EVALUATOR_DELETE";
    public static final String ANNOTATE = "PUSH_QUALITY_ANNOTATE";

    private PushCapabilityCodes() {
    }
}
