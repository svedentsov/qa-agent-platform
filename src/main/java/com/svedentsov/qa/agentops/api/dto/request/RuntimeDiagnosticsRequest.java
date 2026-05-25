package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder(toBuilder = true)
public record RuntimeDiagnosticsRequest(
        UUID modelVersionId,
        UUID projectId,
        UUID baselineRunId,
        boolean includeTracePayload,
        String eventSource,
        String eventType,
        String eventStatus,
        String search,
        Integer page,
        Integer size,
        String sort
) {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 50;
    private static final int MAX_SIZE = 100;

    public RuntimeDiagnosticsRequest normalized() {
        int safePage = Math.max(0, page == null ? DEFAULT_PAGE : page);
        int safeSize = Math.max(1, Math.min(MAX_SIZE, size == null ? DEFAULT_SIZE : size));
        return toBuilder()
                .eventSource(blankToNull(eventSource))
                .eventType(blankToNull(eventType))
                .eventStatus(blankToNull(eventStatus))
                .search(blankToNull(search))
                .page(safePage)
                .size(safeSize)
                .sort(blankToNull(sort))
                .build();
    }

    public static RuntimeDiagnosticsRequest defaults() {
        return RuntimeDiagnosticsRequest.builder()
                .page(DEFAULT_PAGE)
                .size(DEFAULT_SIZE)
                .includeTracePayload(false)
                .build();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
