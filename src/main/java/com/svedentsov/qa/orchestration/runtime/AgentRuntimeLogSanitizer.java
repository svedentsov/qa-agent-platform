package com.svedentsov.qa.orchestration.runtime;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Формирует безопасные для логов описания ошибок агентской среды без сырого пользовательского ввода.
 */
public final class AgentRuntimeLogSanitizer {

    private AgentRuntimeLogSanitizer() {
    }

    public static String errorSummary(Throwable error) {
        if (error == null) {
            return "неизвестная ошибка";
        }
        String type = error.getClass().getSimpleName();
        String diagnosticReference = diagnosticReference(error);
        return type + " [diagnostic=" + diagnosticReference + "]";
    }

    private static String diagnosticReference(Throwable error) {
        try {
            String seed = error.getClass().getName() + "|" + String.valueOf(error.getMessage());
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
            return "runtime-error-" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (Exception ignored) {
            return "runtime-error-unavailable";
        }
    }
}
