package com.example.ragollama.genesis;

import com.example.ragollama.agent.*;
import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * L2 Агент-Инструмент для вычисления diff-патчей между двумя версиями кода.
 * <p>
 * Использует библиотеку java-diff-utils для генерации патчей в
 * стандартизированном unified-формате, что необходимо для анализа изменений
 * и предложений по рефакторингу.
 */
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class CodeRefactoringAgent implements ToolAgent {

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "code-refactoring-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Вычисляет diff-патч в unified-формате между двумя блоками текста.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("original_code") && context.payload().containsKey("refactored_code");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Асинхронно вычисляет diff между двумя строками кода, предоставленными
     * в контексте, и возвращает результат в виде строки.
     *
     * @param context Контекст, содержащий `original_code` и `refactored_code`.
     * @return {@link Mono} с результатом, содержащим сгенерированный diff-патч.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            String originalCode = (String) context.payload().get("original_code");
            String refactoredCode = (String) context.payload().get("refactored_code");

            List<String> originalLines = Arrays.asList(originalCode.split("\\R"));
            List<String> refactoredLines = Arrays.asList(refactoredCode.split("\\R"));

            Patch<String> patch = DiffUtils.diff(originalLines, refactoredLines);

            // Используем статический метод UnifiedDiffUtils для генерации diff'а
            List<String> unifiedDiff = UnifiedDiffUtils.generateUnifiedDiff(
                    "original", "refactored", originalLines, patch, 3
            );
            String diff = String.join(System.lineSeparator(), unifiedDiff);

            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Diff-патч успешно сгенерирован.",
                    Map.of("code_diff", diff)
            );
        });
    }
}
