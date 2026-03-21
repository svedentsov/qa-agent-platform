package com.example.ragollama.agent.datageneration.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.datageneration.impl.TestDataBindingAgent;
import com.example.ragollama.agent.datageneration.impl.TestDataConversationalAgent;
import com.example.ragollama.agent.datageneration.model.ConversationalAgentResponse;
import com.example.ragollama.agent.datageneration.model.ConversationalDataSession;
import com.example.ragollama.tms.infrastructure.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * REST API для конверсационной генерации тестовых данных.
 * <p>
 * Предоставляет endpoints для:
 * - Создания сессии генерации
 * - Диалога с AI-агентом
 * - Генерации полного датасета
 * - Связывания данных с тест-кейсами
 * - Экспорта данных
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/test-data/conversational")
@RequiredArgsConstructor
@Tag(name = "Conversational Data Generation", description = "API для генерации тестовых данных через диалог")
public class ConversationalDataController {

    private final TestDataConversationalAgent conversationalAgent;
    private final TestDataBindingAgent bindingAgent;

    // Временное хранилище сессий (в продакшене использовать Redis или БД)
    private final Map<UUID, ConversationalDataSession> sessions = new ConcurrentHashMap<>();

    /**
     * Создаёт новую сессию генерации.
     */
    @PostMapping("/sessions")
    @Operation(summary = "Создать новую сессию генерации",
            description = "Инициализирует сессию для конверсационной генерации тестовых данных")
    public Mono<ResponseEntity<SessionResponse>> createSession(
            @Parameter(hidden = true) @CurrentUser Long userId,
            @RequestBody(required = false) CreateSessionRequest request) {

        ConversationalDataSession session = ConversationalDataSession.builder()
                .sessionId(UUID.randomUUID())
                .userId(userId != null ? userId : 0L)
                .projectId(request != null ? request.getProjectId() : null)
                .status(ConversationalDataSession.SessionStatus.ACTIVE)
                .createdAt(java.time.Instant.now())
                .lastActivityAt(java.time.Instant.now())
                .build();

        sessions.put(session.getSessionId(), session);

        log.info("Создана сессия генерации: {}", session.getSessionId());

        return Mono.just(ResponseEntity.ok(SessionResponse.from(session)));
    }

    /**
     * Отправляет сообщение в диалоге.
     */
    @PostMapping("/sessions/{sessionId}/chat")
    @Operation(summary = "Отправить сообщение в диалоге",
            description = "Отправляет сообщение пользователя и получает ответ AI-агента")
    public Mono<ResponseEntity<ChatResponse>> chat(
            @PathVariable UUID sessionId,
            @Valid @RequestBody ChatRequest request) {

        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }

        AgentContext context = AgentContext.builder()
                .payload(Map.of(
                        "userMessage", request.getMessage(),
                        "session", session
                ))
                .build();

        return conversationalAgent.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        ConversationalDataSession updatedSession =
                                (ConversationalDataSession) result.data().get("session");
                        ConversationalAgentResponse response =
                                (ConversationalAgentResponse) result.data().get("response");

                        // Обновляем сессию
                        sessions.put(sessionId, updatedSession);

                        return ResponseEntity.ok(ChatResponse.from(response, updatedSession));
                    }
                    return ResponseEntity.<ChatResponse>internalServerError()
                            .body(ChatResponse.error(result.summary()));
                });
    }

    /**
     * Генерирует полный датасет.
     */
    @PostMapping("/sessions/{sessionId}/generate")
    @Operation(summary = "Сгенерировать полный датасет",
            description = "Выполняет генерацию данных на основе параметров сессии")
    public Mono<ResponseEntity<GenerationResponse>> generateDataset(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) GenerateRequest request) {

        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }

        if (!session.isReadyForGeneration()) {
            return Mono.just(ResponseEntity.badRequest()
                    .body(GenerationResponse.error("Сессия не готова к генерации. Уточните параметры.")));
        }

        // Обновляем количество записей если указано
        if (request != null && request.getRecordCount() != null) {
            session.updateParameters(Map.of("recordCount", request.getRecordCount()));
        }

        return conversationalAgent.generateFullDataset(session)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> data =
                                (List<Map<String, Object>>) result.data().get("data");
                        ConversationalDataSession updatedSession =
                                (ConversationalDataSession) result.data().get("session");

                        sessions.put(sessionId, updatedSession);

                        return ResponseEntity.ok(GenerationResponse.success(data, updatedSession));
                    }
                    return ResponseEntity.<GenerationResponse>internalServerError()
                            .body(GenerationResponse.error(result.summary()));
                });
    }

    /**
     * Привязывает данные к тест-кейсу.
     */
    @PostMapping("/sessions/{sessionId}/bind/{testCaseId}")
    @Operation(summary = "Привязать данные к тест-кейсу",
            description = "Связывает сгенерированные данные с указанным тест-кейсом")
    public Mono<ResponseEntity<BindingResponse>> bindToTestCase(
            @PathVariable UUID sessionId,
            @PathVariable UUID testCaseId,
            @RequestBody(required = false) BindingRequest request) {

        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }

        if (session.getGeneratedData() == null || session.getGeneratedData().isEmpty()) {
            return Mono.just(ResponseEntity.badRequest()
                    .body(BindingResponse.error("Нет сгенерированных данных для привязки")));
        }

        // Привязываем тест-кейс
        conversationalAgent.linkTestCase(session, testCaseId);

        // Анализируем связывание через binding agent
        Map<String, Object> testCase = request != null ? request.getTestCase() : Map.of("id", testCaseId);

        AgentContext context = AgentContext.builder()
                .payload(Map.of(
                        "testCaseId", testCaseId,
                        "testCase", testCase,
                        "existingDatasets", List.of(Map.of(
                                "datasetId", sessionId.toString(),
                                "name", "Generated Dataset",
                                "data", session.getGeneratedData()
                        ))
                ))
                .build();

        return bindingAgent.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        TestDataBindingAgent.DataBinding binding =
                                (TestDataBindingAgent.DataBinding) result.data().get("binding");
                        sessions.put(sessionId, session);
                        return ResponseEntity.ok(BindingResponse.success(binding));
                    }
                    return ResponseEntity.<BindingResponse>internalServerError()
                            .body(BindingResponse.error(result.summary()));
                });
    }

    /**
     * Экспортирует данные.
     */
    @GetMapping("/sessions/{sessionId}/export")
    @Operation(summary = "Экспортировать данные",
            description = "Экспортирует сгенерированные данные в указанном формате")
    public Mono<ResponseEntity<?>> exportData(
            @PathVariable UUID sessionId,
            @RequestParam(defaultValue = "JSON") ExportFormat format) {

        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }

        if (session.getGeneratedData() == null || session.getGeneratedData().isEmpty()) {
            return Mono.just(ResponseEntity.badRequest()
                    .body(Map.of("error", "Нет данных для экспорта")));
        }

        return Mono.just(switch (format) {
            case JSON -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(session.getGeneratedData());
            case CSV -> ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/csv"))
                    .body(convertToCsv(session.getGeneratedData()));
            case SQL -> ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/sql"))
                    .body(convertToSql(session.getGeneratedData()));
        });
    }

    /**
     * Получает информацию о сессии.
     */
    @GetMapping("/sessions/{sessionId}")
    @Operation(summary = "Получить информацию о сессии")
    public Mono<ResponseEntity<SessionResponse>> getSession(@PathVariable UUID sessionId) {
        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }
        return Mono.just(ResponseEntity.ok(SessionResponse.from(session)));
    }

    /**
     * Получает превью данных.
     */
    @GetMapping("/sessions/{sessionId}/preview")
    @Operation(summary = "Получить превью данных")
    public Mono<ResponseEntity<DataPreviewResponse>> getPreview(
            @PathVariable UUID sessionId,
            @RequestParam(defaultValue = "10") int limit) {

        ConversationalDataSession session = sessions.get(sessionId);
        if (session == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }

        List<Map<String, Object>> preview = session.getDataPreview();
        if (preview == null) {
            preview = session.getGeneratedData();
        }

        if (preview == null) {
            return Mono.just(ResponseEntity.ok(DataPreviewResponse.empty()));
        }

        int actualLimit = Math.min(limit, preview.size());
        return Mono.just(ResponseEntity.ok(DataPreviewResponse.of(
                preview.subList(0, actualLimit),
                preview.size()
        )));
    }

    /**
     * Удаляет сессию.
     */
    @DeleteMapping("/sessions/{sessionId}")
    @Operation(summary = "Удалить сессию")
    public Mono<ResponseEntity<Void>> deleteSession(@PathVariable UUID sessionId) {
        ConversationalDataSession removed = sessions.remove(sessionId);
        if (removed == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }
        return Mono.just(ResponseEntity.noContent().build());
    }

    // ==================== Helper Methods ====================

    private String convertToCsv(List<Map<String, Object>> data) {
        if (data.isEmpty()) return "";

        StringBuilder csv = new StringBuilder();
        List<String> headers = new java.util.ArrayList<>(data.get(0).keySet());

        // Header
        csv.append(String.join(",", headers)).append("\n");

        // Data rows
        for (Map<String, Object> row : data) {
            List<String> values = headers.stream()
                    .map(h -> {
                        Object val = row.get(h);
                        if (val == null) return "";
                        String str = val.toString();
                        if (str.contains(",") || str.contains("\"") || str.contains("\n")) {
                            return "\"" + str.replace("\"", "\"\"") + "\"";
                        }
                        return str;
                    })
                    .toList();
            csv.append(String.join(",", values)).append("\n");
        }

        return csv.toString();
    }

    private String convertToSql(List<Map<String, Object>> data) {
        if (data.isEmpty()) return "";

        StringBuilder sql = new StringBuilder();
        List<String> columns = new java.util.ArrayList<>(data.get(0).keySet());

        for (Map<String, Object> row : data) {
            sql.append("INSERT INTO test_data (");
            sql.append(String.join(", ", columns));
            sql.append(") VALUES (");

            List<String> values = columns.stream()
                    .map(h -> {
                        Object val = row.get(h);
                        if (val == null) return "NULL";
                        if (val instanceof Number) return val.toString();
                        return "'" + val.toString().replace("'", "''") + "'";
                    })
                    .toList();

            sql.append(String.join(", ", values));
            sql.append(");\n");
        }

        return sql.toString();
    }

    // ==================== DTOs ====================

    public enum ExportFormat {
        JSON, CSV, SQL
    }

    @lombok.Data
    public static class CreateSessionRequest {
        private UUID projectId;
    }

    @lombok.Data
    public static class ChatRequest {
        @jakarta.validation.constraints.NotBlank
        private String message;
    }

    @lombok.Data
    public static class GenerateRequest {
        private Integer recordCount;
    }

    @lombok.Data
    public static class BindingRequest {
        private Map<String, Object> testCase;
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class SessionResponse {
        private UUID sessionId;
        private String status;
        private java.time.Instant createdAt;
        private java.time.Instant lastActivityAt;
        private boolean readyForGeneration;
        private Integer generatedCount;

        public static SessionResponse from(ConversationalDataSession session) {
            return SessionResponse.builder()
                    .sessionId(session.getSessionId())
                    .status(session.getStatus().name())
                    .createdAt(session.getCreatedAt())
                    .lastActivityAt(session.getLastActivityAt())
                    .readyForGeneration(session.isReadyForGeneration())
                    .generatedCount(session.getGeneratedCount())
                    .build();
        }
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class ChatResponse {
        private String action;
        private String message;
        private String understanding;
        private List<ConversationalAgentResponse.ClarifyingQuestion> clarifyingQuestions;
        private List<Map<String, Object>> dataPreview;
        private boolean readyForGeneration;
        private String error;

        public static ChatResponse from(ConversationalAgentResponse response, ConversationalDataSession session) {
            return ChatResponse.builder()
                    .action(response.getAction() != null ? response.getAction().name() : null)
                    .message(response.getMessage())
                    .understanding(response.getUnderstanding())
                    .clarifyingQuestions(response.getClarifyingQuestions())
                    .dataPreview(response.getDataPreview())
                    .readyForGeneration(Boolean.TRUE.equals(response.getReadyForGeneration()))
                    .build();
        }

        public static ChatResponse error(String error) {
            return ChatResponse.builder()
                    .error(error)
                    .message(error)
                    .build();
        }
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class GenerationResponse {
        private boolean success;
        private String message;
        private List<Map<String, Object>> data;
        private Integer count;
        private String error;

        public static GenerationResponse success(List<Map<String, Object>> data, ConversationalDataSession session) {
            return GenerationResponse.builder()
                    .success(true)
                    .message("Данные успешно сгенерированы")
                    .data(data)
                    .count(data.size())
                    .build();
        }

        public static GenerationResponse error(String error) {
            return GenerationResponse.builder()
                    .success(false)
                    .error(error)
                    .build();
        }
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class BindingResponse {
        private boolean success;
        private String message;
        private TestDataBindingAgent.DataBinding binding;
        private String error;

        public static BindingResponse success(TestDataBindingAgent.DataBinding binding) {
            return BindingResponse.builder()
                    .success(true)
                    .message(binding.getSummary())
                    .binding(binding)
                    .build();
        }

        public static BindingResponse error(String error) {
            return BindingResponse.builder()
                    .success(false)
                    .error(error)
                    .build();
        }
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DataPreviewResponse {
        private List<Map<String, Object>> data;
        private int total;

        public static DataPreviewResponse of(List<Map<String, Object>> data, int total) {
            return DataPreviewResponse.builder()
                    .data(data)
                    .total(total)
                    .build();
        }

        public static DataPreviewResponse empty() {
            return DataPreviewResponse.builder()
                    .data(List.of())
                    .total(0)
                    .build();
        }
    }
}