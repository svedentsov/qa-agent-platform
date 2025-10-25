package com.example.ragollama.genesis.dto;

/**
 * DTO для входящего запроса на анализ от IDE-Симбиота.
 *
 * @param codeContent Фрагмент кода, который анализируется.
 * @param project     Имя проекта.
 * @param module      Имя модуля/пакета.
 * @param layer       Архитектурный слой, которому принадлежит код.
 */
public record AdherenceAnalysisRequest(
        String codeContent,
        String project,
        String module,
        String layer
) {
}
