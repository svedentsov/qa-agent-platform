package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Описывает worker-действия task board, разрешенные режиму.
 *
 * <p>Task-board actions являются служебной поверхностью исполнения. Они должны быть
 * доступны только режимам, созданным для фоновых worker-задач, и не должны попадать
 * в обычный пользовательский agent turn.</p>
 */
public record ModeTaskBoardPolicy(
    boolean heartbeatRequired,
    boolean allowHeartbeat,
    boolean allowComplete,
    boolean allowFail,
    boolean allowLinkResult
) {

    public static ModeTaskBoardPolicy disabled() {
        return new ModeTaskBoardPolicy(false, false, false, false, false);
    }

    public static ModeTaskBoardPolicy worker() {
        return new ModeTaskBoardPolicy(true, true, true, true, true);
    }
}
