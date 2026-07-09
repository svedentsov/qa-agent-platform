package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Управляет тем, как режим отображается в trace, diagnostics и replay.
 *
 * <p>Для production-режимов fingerprint должен быть включен: он связывает provider schema,
 * catalog snapshot и executor-проверки с одной immutable политикой.</p>
 */
public record ModeTracePolicy(
    boolean emitModeSelectedEvent,
    boolean emitDeniedByModeEvents,
    boolean includeFingerprint,
    boolean includePolicySummary
) {

    public static ModeTracePolicy standard() {
        return new ModeTracePolicy(true, true, true, true);
    }
}
