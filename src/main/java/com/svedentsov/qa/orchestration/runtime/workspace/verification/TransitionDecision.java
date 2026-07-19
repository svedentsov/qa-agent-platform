package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Явный результат проверки перехода. */
public record TransitionDecision(boolean allowed, String reasonCode) {
    public TransitionDecision {
        reasonCode = reasonCode == null || reasonCode.isBlank()
            ? allowed ? "TRANSITION_ALLOWED" : "TRANSITION_FORBIDDEN"
            : reasonCode.trim();
    }

    public static TransitionDecision allow(String reasonCode) {
        return new TransitionDecision(true, reasonCode);
    }

    public static TransitionDecision deny(String reasonCode) {
        return new TransitionDecision(false, reasonCode);
    }

    public void requireAllowed() {
        if (!allowed) {
            throw new WorkspaceVerificationException(reasonCode, "Переход состояния запрещён: " + reasonCode);
        }
    }
}
