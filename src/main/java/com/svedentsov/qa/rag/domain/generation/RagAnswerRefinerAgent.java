package com.svedentsov.qa.rag.domain.generation;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.evaluation.model.ValidationReport;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"rag", "answer-refinement", "self-correction", "generation"})
@RequiredArgsConstructor
public class RagAnswerRefinerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "rag-answer-refiner";
    }

    @Override
    public String getDescription() {
        return "Исправляет сгенерированный ответ на основе замечаний валидатора (AI-Критика).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("ragFlowContext");
    }

    public Mono<RagAnswer> refine(RagAnswer originalAnswer, String question, List<Document> documents) {
        ValidationReport report = originalAnswer.validationReport();
        if (report == null || report.isValid()) {
            return Mono.just(originalAnswer);
        }
        log.info("Запуск процедуры самокоррекции (Self-Correction) для ответа. Найдено проблем: {}", report.findings().size());
        String contextStr = documents.stream()
                .map(doc -> String.format("<doc id=\"%s\">%s</doc>", doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));
        String findingsStr = report.findings().stream()
                .map(f -> String.format("- [%s] %s", f.type(), f.description()))
                .collect(Collectors.joining("\n"));
        return promptService.renderAsync("ragAnswerRefinementPrompt", Map.of(
                        "question", question,
                        "context", contextStr,
                        "draft_answer", originalAnswer.answer(),
                        "validation_report", findingsStr
                ))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE))
                .map(tuple -> {
                    String refinedText = tuple.getT1();
                    log.info("Ответ успешно переписан 'Редактором'.");
                    return new RagAnswer(
                            refinedText,
                            originalAnswer.sourceCitations(),
                            originalAnswer.queryFormationHistory(),
                            originalAnswer.finalPrompt(),
                            originalAnswer.trustScoreReport(),
                            new ValidationReport(true, List.of())
                    );
                });
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        if (context.payload().containsKey("ragFlowContext")) {
            Map<String, Object> ragFlowContext = toMap(context.payload().get("ragFlowContext"));
            String question = String.valueOf(ragFlowContext.getOrDefault("question", ""));
            String draftAnswer = String.valueOf(ragFlowContext.getOrDefault("draftAnswer",
                    ragFlowContext.getOrDefault("answer", "")));

            ValidationReport validationReport = new ValidationReport(false, toFindings(ragFlowContext.get("validationFindings")));
            RagAnswer originalAnswer = new RagAnswer(draftAnswer, List.of(), List.of(), "", null, validationReport);

            return refine(originalAnswer, question, toDocuments(ragFlowContext.get("documents")))
                    .map(refinedAnswer -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "RAG answer refinement completed.",
                            Map.of("refinedAnswer", refinedAnswer)
                    ));
        }
        return Mono.error(new UnsupportedOperationException("Используйте типизированный метод refine()"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private List<ValidationReport.ValidationFinding> toFindings(Object rawFindings) {
        if (!(rawFindings instanceof List<?> findings) || findings.isEmpty()) {
            return List.of(new ValidationReport.ValidationFinding(
                    ValidationReport.FindingType.INCOMPLETE_ANSWER,
                    "The draft answer needs refinement."));
        }
        return findings.stream()
                .map(this::toFinding)
                .toList();
    }

    private ValidationReport.ValidationFinding toFinding(Object rawFinding) {
        Map<String, Object> findingMap = toMap(rawFinding);
        String typeName = String.valueOf(findingMap.getOrDefault("type", "INCOMPLETE_ANSWER"));
        ValidationReport.FindingType type;
        try {
            type = ValidationReport.FindingType.valueOf(typeName);
        } catch (IllegalArgumentException e) {
            type = ValidationReport.FindingType.INCOMPLETE_ANSWER;
        }
        return new ValidationReport.ValidationFinding(
                type,
                String.valueOf(findingMap.getOrDefault("description", "The draft answer needs refinement."))
        );
    }

    private List<Document> toDocuments(Object rawDocuments) {
        if (!(rawDocuments instanceof List<?> documents)) {
            return List.of();
        }
        return documents.stream()
                .map(this::toDocument)
                .toList();
    }

    private Document toDocument(Object rawDocument) {
        Map<String, Object> documentMap = toMap(rawDocument);
        String text = String.valueOf(documentMap.getOrDefault("text", documentMap.getOrDefault("content", "")));
        String chunkId = String.valueOf(documentMap.getOrDefault("chunkId", documentMap.getOrDefault("id", "ui-doc")));
        return new Document(text, Map.of("chunkId", chunkId));
    }
}
