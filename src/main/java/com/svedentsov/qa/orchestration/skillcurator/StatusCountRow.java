package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Проекция агрегированного количества записей по статусу.
 */
public record StatusCountRow(String status, Long count) {
}
