package com.svedentsov.qa.schedule.dto;

public record PageMeta(
        long total,
        int page,
        int size,
        long offset
) {}
