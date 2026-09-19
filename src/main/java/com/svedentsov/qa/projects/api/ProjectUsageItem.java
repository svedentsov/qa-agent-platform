package com.svedentsov.qa.projects.api;

import java.util.UUID;

/** Safe, module-level project usage read model. */
public record ProjectUsageItem(
        String module,
        String label,
        Long count,
        CountState countState,
        String href,
        boolean blocksDeletion,
        boolean visible
) {

    public enum CountState {
        AVAILABLE,
        NOT_AVAILABLE,
        FORBIDDEN,
        FAILED
    }

    public static ProjectUsageItem available(
            String module,
            String label,
            long count,
            UUID projectId,
            boolean blocksDeletion,
            boolean visible
    ) {
        return new ProjectUsageItem(
                module,
                label,
                count,
                CountState.AVAILABLE,
                href(module, projectId),
                blocksDeletion,
                visible
        );
    }

    public static ProjectUsageItem failed(
            String module,
            String label,
            UUID projectId,
            boolean visible
    ) {
        return new ProjectUsageItem(
                module,
                label,
                null,
                CountState.FAILED,
                href(module, projectId),
                true,
                visible
        );
    }

    private static String href(String module, UUID projectId) {
        if (projectId == null) {
            return null;
        }
        return switch (module) {
            case "TESTING" -> "/tms/projects/" + projectId;
            case "ISSUES" -> "/issues/projects/" + projectId;
            case "PUSH_QUALITY" ->
                    "/ai-agent-testing/push-quality?projectId=" + projectId;
            case "AUDIT" -> "/audit?projectId=" + projectId;
            default -> null;
        };
    }
}
