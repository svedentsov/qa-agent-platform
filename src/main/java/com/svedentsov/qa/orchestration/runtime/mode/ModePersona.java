package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Описывает поведенческую роль режима без выдачи дополнительных полномочий.
 *
 * <p>Persona является подсказкой для prompt layer: она помогает planner выбирать стиль
 * рассуждения, но не считается security boundary. Реальные границы задаются decision,
 * capability, approval и delegation policy.</p>
 */
public record ModePersona(
    String role,
    String behaviorPrompt,
    boolean readOnlyByDefault
) {

    public ModePersona {
        role = clean(role, "runtime agent");
        behaviorPrompt = clean(behaviorPrompt, "");
    }

    public static ModePersona of(String role, String behaviorPrompt, boolean readOnlyByDefault) {
        return new ModePersona(role, behaviorPrompt, readOnlyByDefault);
    }

    private static String clean(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
