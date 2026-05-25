package com.svedentsov.qa.agentops.application.service;

/**
 * Единый словарь runtime-сигналов, которые мониторинг использует для прогресса прогона.
 */
final class RunMonitoringSignalCodes {

    static final String PROCESSED_ITEMS = "processed_items";
    static final String TOTAL_ITEMS = "total_items";
    static final String CURRENT_BATCH_INDEX = "current_batch_index";
    static final String TOTAL_BATCHES = "total_batches";
    static final String CURRENT_STEP_PERCENT = "current_step_percent";
    static final String ESTIMATED_REMAINING_MS = "estimated_remaining_ms";
    static final String FORMAT_ERROR_COUNT = "format_error_count";
    static final String FORMAT_WARNING_COUNT = "format_warning_count";
    static final String MATCHING_QUALITY_SCORE = "matching_quality_score";
    static final String MATCHING_QUALITY_DELTA_PERCENT = "matching_quality_delta_percent";
    static final String JSON_FORMAT_VALID = "json_format_valid";
    static final String SCHEMA_VALIDATION_SCORE = "schema_validation_score";
    static final String SCHEMA_VIOLATION_COUNT = "schema_violation_count";

    static final String[] PROCESSED_ITEMS_ALIASES = {PROCESSED_ITEMS, "processed_count", "current_item"};
    static final String[] TOTAL_ITEMS_ALIASES = {TOTAL_ITEMS, "total_count", "dataset_records", "record_count"};
    static final String[] CURRENT_STEP_PERCENT_ALIASES = {CURRENT_STEP_PERCENT, "progress_percent", "progress"};
    static final String[] ESTIMATED_REMAINING_MS_ALIASES = {ESTIMATED_REMAINING_MS, "eta_ms", "remaining_ms"};
    static final String[] FORMAT_ERROR_COUNT_ALIASES = {FORMAT_ERROR_COUNT, "format_errors"};
    static final String[] FORMAT_WARNING_COUNT_ALIASES = {FORMAT_WARNING_COUNT, "format_warnings"};
    static final String[] MATCHING_QUALITY_SCORE_ALIASES = {MATCHING_QUALITY_SCORE, "quality_score", "confidence_score"};
    static final String[] JSON_FORMAT_VALID_ALIASES = {JSON_FORMAT_VALID, "json_valid", "json_format_score"};
    static final String[] SCHEMA_VALIDATION_SCORE_ALIASES = {SCHEMA_VALIDATION_SCORE, "schema_score", "schema_valid"};
    static final String[] SCHEMA_VIOLATION_COUNT_ALIASES = {SCHEMA_VIOLATION_COUNT, "schema_errors", "schema_violations"};
    static final String[] MATCHING_QUALITY_DELTA_PERCENT_ALIASES = {
            MATCHING_QUALITY_DELTA_PERCENT,
            "quality_delta_percent",
            "baseline_delta_percent"
    };

    private RunMonitoringSignalCodes() {
    }
}
