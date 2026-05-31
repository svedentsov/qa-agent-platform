package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.api.dto.*;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сервис для экспорта и импорта тест-кейсов в различных форматах.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseImportExportService {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseMapper mapper;
    private final ObjectMapper objectMapper;

    private static final int EXPECTED_CSV_COLUMNS = 11;
    private static final int LEGACY_CSV_COLUMNS = 11;
    private static final int MODERN_CSV_COLUMNS = 12;

    private static final int CSV_COLUMN_ID = 0;
    private static final int CSV_COLUMN_TITLE = 1;
    private static final int CSV_COLUMN_DESCRIPTION = 2;
    private static final int CSV_COLUMN_TYPE = 3;
    private static final int CSV_COLUMN_PRIORITY = 4;
    private static final int CSV_COLUMN_STATUS = 5;
    private static final int CSV_COLUMN_PRECONDITIONS = 6;
    private static final int CSV_COLUMN_STEPS = 7;
    private static final int CSV_COLUMN_EXPECTED_RESULT = 8;
    private static final int CSV_COLUMN_TAGS_LEGACY = 9;
    private static final int CSV_COLUMN_AUTOMATED_LEGACY = 10;
    private static final int CSV_COLUMN_AUTOMATED_MODERN = 9;

    // ==================== EXPORT METHODS ====================

    /**
     * Экспортирует тест-кейсы проекта в указанном формате.
     */
    public Mono<ExportResult> exportTestCases(UUID projectId, ExportFormat format) {
        log.info("Экспорт тест-кейсов проекта {} в формат {}", projectId, format);

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .map(testCases -> {
                    List<TestCaseResponse> responses = testCases.stream()
                            .map(mapper::toTestCaseResponse)
                            .toList();
                    return convertToFormat(responses, format);
                });
    }

    /**
     * Экспортирует конкретные тест-кейсы по их ID.
     */
    public Mono<ExportResult> exportTestCasesByIds(List<UUID> testCaseIds, ExportFormat format) {
        log.info("Экспорт {} тест-кейсов в формат {}", testCaseIds.size(), format);

        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseRepository::findById)
                .collectList()
                .map(testCases -> {
                    List<TestCaseResponse> responses = testCases.stream()
                            .map(mapper::toTestCaseResponse)
                            .toList();
                    return convertToFormat(responses, format);
                });
    }

    /**
     * Конвертирует список тест-кейсов в указанный формат.
     */
    private ExportResult convertToFormat(List<TestCaseResponse> testCases, ExportFormat format) {
        return switch (format) {
            case CSV -> exportToCsv(testCases);
            case JSON -> exportToJson(testCases);
            case XML -> exportToXml(testCases);
        };
    }

    /**
     * Экспорт в CSV формат.
     */
    private ExportResult exportToCsv(List<TestCaseResponse> testCases) {
        StringWriter writer = new StringWriter();

        // Р—аголовки CSV
        writer.write("ID,Title,Description,Type,Priority,Status,Preconditions,Steps,ExpectedResult,Automated,CreatedBy,CreatedAt\n");

        // Данные
        for (TestCaseResponse tc : testCases) {
            // Сериализуем шаги в JSON для CSV
            String stepsJson = "";
            if (tc.steps() != null && !tc.steps().isEmpty()) {
                try {
                    stepsJson = objectMapper.writeValueAsString(tc.steps());
                } catch (JsonProcessingException e) {
                    log.warn("Ошибка сериализации шагов в CSV", e);
                }
            }

            writer.write(String.format("%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n",
                    escapeCsv(tc.id().toString()),
                    escapeCsv(tc.title()),
                    escapeCsv(tc.description()),
                    tc.type(),
                    tc.priority(),
                    tc.status(),
                    escapeCsv(tc.preconditions()),
                    escapeCsv(stepsJson),
                    escapeCsv(tc.expectedResult()),
                    tc.automated(),
                    escapeCsv(tc.createdBy()),
                    tc.createdAt()
            ));
        }

        return new ExportResult(
                writer.toString().getBytes(StandardCharsets.UTF_8),
                ExportFormat.CSV.getContentType(),
                "test-cases.csv"
        );
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        // Экранируем кавычки и оборачиваем в кавычки если есть спецсимволы
        String escaped = value.replace("\"", "\"\"");
        if (escaped.contains(",") || escaped.contains("\n") || escaped.contains("\"")) {
            escaped = "\"" + escaped + "\"";
        }
        return escaped;
    }

    /**
     * Экспорт в JSON формат.
     */
    private ExportResult exportToJson(List<TestCaseResponse> testCases) {
        try {
            ObjectMapper prettyMapper = new ObjectMapper()
                    .enable(SerializationFeature.INDENT_OUTPUT)
                    .findAndRegisterModules();

            String json = prettyMapper.writeValueAsString(testCases);

            return new ExportResult(
                    json.getBytes(StandardCharsets.UTF_8),
                    ExportFormat.JSON.getContentType(),
                    "test-cases.json"
            );
        } catch (JsonProcessingException e) {
            log.error("Ошибка при экспорте в JSON", e);
            throw new RuntimeException("Failed to export to JSON", e);
        }
    }

    /**
     * Экспорт в XML формат.
     */
    private ExportResult exportToXml(List<TestCaseResponse> testCases) {
        try {
            XmlMapper xmlMapper = new XmlMapper();
            xmlMapper.enable(SerializationFeature.INDENT_OUTPUT);
            xmlMapper.findAndRegisterModules();

            TestCaseImportExportService.TestCaseExportWrapper wrapper = new TestCaseImportExportService.TestCaseExportWrapper(testCases);
            String xml = xmlMapper.writeValueAsString(wrapper);

            // Добавляем XML declaration
            xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + xml;

            return new ExportResult(
                    xml.getBytes(StandardCharsets.UTF_8),
                    ExportFormat.XML.getContentType(),
                    "test-cases.xml"
            );
        } catch (JsonProcessingException e) {
            log.error("Ошибка при экспорте в XML", e);
            throw new RuntimeException("Failed to export to XML", e);
        }
    }

    // ==================== IMPORT METHODS ====================

    /**
     * Импортирует тест-кейсы из указанного формата.
     */
    public Mono<ImportTestCasesResponse> importTestCases(ImportTestCasesRequest request, String importedBy) {
        log.info("Импорт тест-кейсов в проект {} из формата {}", request.projectId(), request.format());

        List<TestCaseImportDto> importDtos = parseImportData(request);

        return processImport(importDtos, request, importedBy);
    }

    /**
     * Парсит данные импорта в зависимости от формата.
     */
    private List<TestCaseImportDto> parseImportData(ImportTestCasesRequest request) {
        return switch (request.format()) {
            case CSV -> parseCsv(request.content());
            case JSON -> parseJson(request.content());
            case XML -> parseXml(request.content());
        };
    }

    /**
     * Парсит CSV данные.
     */
    private List<TestCaseImportDto> parseCsv(String content) {
        List<TestCaseImportDto> result = new ArrayList<>();
        String[] lines = content.split("\\n");

        // Пропускаем заголовок
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;

            String[] columns = parseCsvLine(line);
            boolean isModernFormat = columns.length >= MODERN_CSV_COLUMNS;
            int expectedColumns = isModernFormat ? MODERN_CSV_COLUMNS : LEGACY_CSV_COLUMNS;

            if (columns.length < expectedColumns) {
                throw new IllegalArgumentException(String.format(
                        "Invalid CSV row %d: expected at least %d columns, got %d",
                        i + 1,
                        expectedColumns,
                        columns.length
                ));
            }

            try {
                TestCaseImportDto dto = new TestCaseImportDto();
                dto.setTitle(unescapeCsv(columns[CSV_COLUMN_TITLE]));
                dto.setDescription(unescapeCsv(columns[CSV_COLUMN_DESCRIPTION]));
                dto.setType(parseTypeFromCsv(unescapeCsv(columns[CSV_COLUMN_TYPE])));
                dto.setPriority(parsePriorityFromCsv(unescapeCsv(columns[CSV_COLUMN_PRIORITY])));
                dto.setStatus(parseStatusFromCsv(unescapeCsv(columns[CSV_COLUMN_STATUS])));
                dto.setPreconditions(unescapeCsv(columns[CSV_COLUMN_PRECONDITIONS]));
                dto.setSteps(parseStepsFromCsv(columns[CSV_COLUMN_STEPS]));
                dto.setExpectedResult(unescapeCsv(columns[CSV_COLUMN_EXPECTED_RESULT]));
                dto.setTags(isModernFormat ? List.of() : parseList(columns[CSV_COLUMN_TAGS_LEGACY], "; "));
                dto.setAutomated(parseAutomatedFromCsv(
                        columns[isModernFormat ? CSV_COLUMN_AUTOMATED_MODERN : CSV_COLUMN_AUTOMATED_LEGACY],
                        isModernFormat ? "CSV modern format" : "CSV legacy format"
                ));

                result.add(dto);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(String.format("Invalid CSV row %d: %s", i + 1, e.getMessage()), e);
            }
        }

        return result;
    }
    private List<TestCaseStep> parseStepsFromCsv(String stepsData) {
        if (stepsData == null || stepsData.isBlank()) {
            return List.of();
        }

        String unescaped = unescapeCsv(stepsData);
        if (unescaped == null || unescaped.isBlank()) {
            return List.of();
        }

        // Пробуем распарсить как JSON (новый формат)
        if (unescaped.trim().startsWith("[")) {
            try {
        return objectMapper.readValue(unescaped, new TypeReference<List<TestCaseStep>>() {
                });
            } catch (JsonProcessingException e) {
                log.warn("Не удалось распарсить шаги как JSON, пробуем как строку: {}", e.getMessage());
            }
        }

        // Старый формат: разделенные точкой с запятой строки
        List<String> stepsList = parseList(unescaped, "; ");
        List<TestCaseStep> result = new ArrayList<>();
        for (String step : stepsList) {
            result.add(new TestCaseStep(step));
        }
        return result;
    }

    private String[] parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++; // skip next quote
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                result.add(current.toString());
                current = new StringBuilder();
            } else {
                current.append(c);
            }
        }
        result.add(current.toString());

        return result.toArray(new String[0]);
    }

    private String unescapeCsv(String value) {
        if (value == null || value.isEmpty()) return null;
        if (value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        return value.replace("\"\"", "\"");
    }

    /**
     * Парсит JSON данные.
     */
    private List<TestCaseImportDto> parseJson(String content) {
        try {
            return objectMapper.readValue(content, new TypeReference<List<TestCaseImportDto>>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Ошибка парсинга JSON", e);
            throw new RuntimeException("Failed to parse JSON", e);
        }
    }

    /**
     * Парсит XML данные.
     */
    private List<TestCaseImportDto> parseXml(String content) {
        try {
            XmlMapper xmlMapper = new XmlMapper();
            TestCaseImportWrapper wrapper = xmlMapper.readValue(content, TestCaseImportWrapper.class);
            return wrapper.getTestCases();
        } catch (JsonProcessingException e) {
            log.error("Ошибка парсинга XML", e);
            throw new RuntimeException("Failed to parse XML", e);
        }
    }

    /**
     * Обрабатывает импорт тест-кейсов.
     */
    private Mono<ImportTestCasesResponse> processImport(
            List<TestCaseImportDto> importDtos,
            ImportTestCasesRequest request,
            String importedBy) {

        ImportTestCasesRequest.ImportOptions options = request.options() != null
                ? request.options()
                : new ImportTestCasesRequest.ImportOptions(false, false, TestCaseStatus.DRAFT, Priority.MEDIUM);

        List<ImportTestCasesResponse.ImportError> errors = new ArrayList<>();
        List<UUID> importedIds = new ArrayList<>();
        int[] stats = {0, 0, 0}; // imported, updated, skipped

        return Flux.fromIterable(importDtos)
                .index()
                .concatMap(tuple -> {
                    long index = tuple.getT1();
                    TestCaseImportDto dto = tuple.getT2();

                    return processSingleImport(dto, request, options, importedBy)
                            .doOnSuccess(id -> {
                                importedIds.add(id);
                                stats[0]++;
                            })
                            .doOnError(error -> {
                                errors.add(new ImportTestCasesResponse.ImportError(
                                        (int) index + 1,
                                        dto.getTitle(),
                                        error.getMessage()
                                ));
                            })
                            .onErrorResume(e -> Mono.empty());
                })
                .collectList()
                .map(ids -> new ImportTestCasesResponse(
                        errors.isEmpty(),
                        importDtos.size(),
                        stats[0],
                        stats[1],
                        stats[2],
                        errors.size(),
                        errors,
                        importedIds
                ));
    }

    /**
     * Обрабатывает импорт одного тест-кейса.
     */
    private Mono<UUID> processSingleImport(
            TestCaseImportDto dto,
            ImportTestCasesRequest request,
            ImportTestCasesRequest.ImportOptions options,
            String importedBy) {

        // Проверяем обязательные поля
        if (dto.getTitle() == null || dto.getTitle().isBlank()) {
            return Mono.error(new IllegalArgumentException("Title is required"));
        }

        // Проверяем на документы
        return testCaseRepository.findByTitleAndProjectId(dto.getTitle(), request.projectId())
                .flatMap(existing -> {
                    if (options.skipDuplicates()) {
                        return Mono.error(new IllegalStateException("Test case with this title already exists"));
                    }
                    if (options.updateExisting()) {
                        // Обновляем существующий
                        updateTestCaseFromDto(existing, dto, options);
                        return testCaseRepository.save(existing)
                                .map(TestCase::getId);
                    }
                    return Mono.error(new IllegalStateException("Test case with this title already exists"));
                })
                .switchIfEmpty(Mono.defer(() -> {
                    // Создаем новый
                    TestCase newTestCase = createTestCaseFromDto(dto, request, options, importedBy);
                    return testCaseRepository.save(newTestCase)
                            .map(TestCase::getId);
                }));
    }

    private TestCase createTestCaseFromDto(
            TestCaseImportDto dto,
            ImportTestCasesRequest request,
            ImportTestCasesRequest.ImportOptions options,
            String importedBy) {

        return TestCase.builder()
                .id(UUID.randomUUID())
                .projectId(request.projectId())
                .sourceId(request.sourceId())
                .title(dto.getTitle())
                .description(dto.getDescription())
                .type(dto.getType() != null ? dto.getType() : TestType.POSITIVE)
                .priority(dto.getPriority() != null ? dto.getPriority() : options.defaultPriority())
                .status(options.defaultStatus())
                .preconditions(dto.getPreconditions())
                .stepsJson(toJson(dto.getSteps()))
                .expectedResult(dto.getExpectedResult())
                .automated(dto.isAutomated())
                .createdBy(importedBy)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    private void updateTestCaseFromDto(TestCase testCase, TestCaseImportDto dto, ImportTestCasesRequest.ImportOptions options) {
        testCase.setTitle(dto.getTitle());
        testCase.setDescription(dto.getDescription());
        if (dto.getType() != null) testCase.setType(dto.getType());
        if (dto.getPriority() != null) testCase.setPriority(dto.getPriority());
        testCase.setPreconditions(dto.getPreconditions());
        if (dto.getSteps() != null) testCase.setStepsJson(toJson(dto.getSteps()));
        testCase.setExpectedResult(dto.getExpectedResult());
        testCase.setAutomated(dto.isAutomated());
        testCase.setUpdatedAt(OffsetDateTime.now());
    }

    private Json toJson(Object value) {
        if (value == null) return null;
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            return Json.of("[]");
        }
    }

    private String[] listToTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) return null;
        return tags.toArray(new String[0]);
    }

    private TestType parseTypeFromCsv(String value) {
        try {
            if (value == null || value.isBlank()) {
                return null;
            }
            return TestCaseParsingUtil.parseTestTypeStrict(value);
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }

    private Priority parsePriorityFromCsv(String value) {
        try {
            if (value == null || value.isBlank()) {
                return null;
            }
            return TestCaseParsingUtil.parsePriorityStrict(value);
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }

    private TestCaseStatus parseStatusFromCsv(String value) {
        try {
            if (value == null || value.isBlank()) {
                return null;
            }
            return TestCaseParsingUtil.parseTestStatus(value);
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }

    private boolean parseAutomatedFromCsv(String value, String format) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Automated flag is required for " + format);
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "true", "1", "yes", "y" -> true;
            case "false", "0", "no", "n" -> false;
            default -> throw new IllegalArgumentException("Invalid automated flag value: " + value);
        };
    }

    private List<String> parseList(String value, String delimiter) {
        if (value == null || value.isBlank()) return List.of();
        return Arrays.stream(value.split(delimiter))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    // ==================== DTOs for Import/Export ====================

    public record ExportResult(
            byte[] content,
            String contentType,
            String filename
    ) {
    }

    public static class TestCaseImportDto {
        private String title;
        private String description;
        private TestType type;
        private Priority priority;
        private TestCaseStatus status;
        private String preconditions;
        private List<TestCaseStep> steps;
        private String expectedResult;
        private List<String> tags;
        private boolean automated;

        // Getters and Setters
        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public TestType getType() {
            return type;
        }

        public void setType(TestType type) {
            this.type = type;
        }

        public Priority getPriority() {
            return priority;
        }

        public void setPriority(Priority priority) {
            this.priority = priority;
        }

        public TestCaseStatus getStatus() {
            return status;
        }

        public void setStatus(TestCaseStatus status) {
            this.status = status;
        }

        public String getPreconditions() {
            return preconditions;
        }

        public void setPreconditions(String preconditions) {
            this.preconditions = preconditions;
        }

        public List<TestCaseStep> getSteps() {
            return steps;
        }

        public void setSteps(List<TestCaseStep> steps) {
            this.steps = steps;
        }

        public String getExpectedResult() {
            return expectedResult;
        }

        public void setExpectedResult(String expectedResult) {
            this.expectedResult = expectedResult;
        }

        public List<String> getTags() {
            return tags;
        }

        public void setTags(List<String> tags) {
            this.tags = tags;
        }

        public boolean isAutomated() {
            return automated;
        }

        public void setAutomated(boolean automated) {
            this.automated = automated;
        }
    }

    public static class TestCaseExportWrapper {
        private List<TestCaseResponse> testCases;

        public TestCaseExportWrapper() {
        }

        public TestCaseExportWrapper(List<TestCaseResponse> testCases) {
            this.testCases = testCases;
        }

        public List<TestCaseResponse> getTestCases() {
            return testCases;
        }

        public void setTestCases(List<TestCaseResponse> testCases) {
            this.testCases = testCases;
        }
    }

    public static class TestCaseImportWrapper {
        private List<TestCaseImportDto> testCases;

        public List<TestCaseImportDto> getTestCases() {
            return testCases;
        }

        public void setTestCases(List<TestCaseImportDto> testCases) {
            this.testCases = testCases;
        }
    }
}

