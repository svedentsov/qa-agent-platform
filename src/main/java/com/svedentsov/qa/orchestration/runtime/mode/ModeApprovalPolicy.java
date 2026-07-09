package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Задает дополнительные требования approval для режима исполнения.
 *
 * <p>Approval может разрешить только действие, которое режим уже допускает. Если действие
 * запрещено mode policy, подтверждение пользователя не должно превращать его в допустимое.</p>
 */
public record ModeApprovalPolicy(
    boolean requireApprovalForAnySideEffect,
    boolean requireApprovalForExternalIntegration,
    boolean requireApprovalForWriteScope,
    boolean requireApprovalForHighRisk,
    boolean allowApprovalBypassOnResume
) {

    public static ModeApprovalPolicy standardAgent() {
        return new ModeApprovalPolicy(false, true, true, true, true);
    }

    public static ModeApprovalPolicy denySideEffectsByDefault() {
        return new ModeApprovalPolicy(true, true, true, true, false);
    }
}
