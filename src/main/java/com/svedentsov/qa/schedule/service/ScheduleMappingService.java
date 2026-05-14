package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.RelatedScheduleMapping;
import com.svedentsov.qa.schedule.dto.ScheduleMappingDetail;
import com.svedentsov.qa.schedule.dto.ScheduleMappingExecution;
import com.svedentsov.qa.schedule.dto.ScheduleMappingFilter;
import com.svedentsov.qa.schedule.dto.ScheduleMappingRow;
import com.svedentsov.qa.schedule.dto.ScheduleMappingValidationResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class ScheduleMappingService {

    private static final int DEFAULT_SIZE = 50;
    private static final int MAX_SIZE = 200;

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobHandlerRegistry jobHandlerRegistry;
    private final AgentRegistryService agentRegistryService;
    private final PipelineRegistryService pipelineRegistryService;
    private final ScheduleService scheduleService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ScheduleMappingService(ScheduledJobRepository scheduledJobRepository,
                                  JobExecutionRepository jobExecutionRepository,
                                  JobHandlerRegistry jobHandlerRegistry,
                                  AgentRegistryService agentRegistryService,
                                  PipelineRegistryService pipelineRegistryService,
                                  ScheduleService scheduleService,
                                  ObjectMapper objectMapper,
                                  Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobHandlerRegistry = jobHandlerRegistry;
        this.agentRegistryService = agentRegistryService;
        this.pipelineRegistryService = pipelineRegistryService;
        this.scheduleService = scheduleService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public Flux<ScheduleMappingRow> listMappings(ScheduleMappingFilter filter) {
        int page = Math.max(0, filter.page());
        int size = normalizeSize(filter.size());
        return scheduledJobRepository.findAll()
                .map(this::row)
                .filter(row -> matches(row, filter))
                .collectList()
                .map(rows -> rows.stream()
                        .sorted(comparator(filter.sort()))
                        .skip((long) page * size)
                        .limit(size)
                        .toList())
                .flatMapMany(Flux::fromIterable);
    }

    public Mono<ScheduleMappingDetail> getMapping(Long jobId) {
        return scheduledJobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(notFound(jobId)))
                .flatMap(job -> Mono.zip(
                                relatedSchedules(job).collectList(),
                                recentExecutions(job.getId()).collectList()
                        )
                        .map(tuple -> detail(job, tuple.getT1(), tuple.getT2())));
    }

    public Mono<ScheduleMappingDetail> enableMapping(Long jobId) {
        return scheduleService.enableJob(jobId).then(getMapping(jobId));
    }

    public Mono<ScheduleMappingDetail> disableMapping(Long jobId) {
        return scheduleService.disableJob(jobId).then(getMapping(jobId));
    }

    public Mono<ScheduleMappingValidationResponse> validateMapping(Long jobId) {
        return scheduledJobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(notFound(jobId)))
                .flatMap(job -> {
                    ValidationOutcome outcome = validate(job);
                    Instant validatedAt = clock.instant();
                    job.setLastValidationAt(validatedAt);
                    job.setLastValidationStatus(outcome.status());
                    job.setLastValidationMessage(outcome.message());
                    return scheduledJobRepository.save(job)
                            .map(saved -> new ScheduleMappingValidationResponse(
                                    saved.getId(),
                                    outcome.status(),
                                    outcome.message(),
                                    validatedAt,
                                    outcome.missingInputs()
                            ));
                });
    }

    private ScheduleMappingDetail detail(ScheduledJob job,
                                         List<RelatedScheduleMapping> relatedSchedules,
                                         List<ScheduleMappingExecution> recentExecutions) {
        Optional<ScheduledJobHandlerDescriptor> descriptor = jobHandlerRegistry.findByClassName(job.getHandlerClass());
        ValidationOutcome outcome = validate(job);
        return new ScheduleMappingDetail(
                row(job),
                descriptor.orElse(null),
                descriptor.map(ScheduledJobHandlerDescriptor::jsonSchema).orElse(null),
                descriptor.map(ScheduledJobHandlerDescriptor::samplePayload).orElse(null),
                requiredInputs(job, descriptor.orElse(null)),
                outcome.missingInputs(),
                relatedSchedules,
                recentExecutions
        );
    }

    private ScheduleMappingRow row(ScheduledJob job) {
        ScheduledJobHandlerDescriptor descriptor = jobHandlerRegistry.findByClassName(job.getHandlerClass()).orElse(null);
        ScheduleTargetType targetType = effectiveTargetType(job, descriptor);
        String targetName = effectiveTargetName(job, descriptor);
        ScheduleMappingLevel level = job.getMappingLevel() != null
                ? job.getMappingLevel()
                : descriptor == null ? ScheduleMappingLevel.INFO : descriptor.level();
        String owner = firstNonBlank(job.getOwner(), descriptor == null ? null : descriptor.owner(), "platform");
        String schemaId = firstNonBlank(job.getParameterSchemaId(), descriptor == null ? null : descriptor.schemaId());
        return new ScheduleMappingRow(
                job.getId(),
                job.getName(),
                job.getDescription(),
                job.getHandlerClass(),
                targetType,
                targetName,
                targetDisplayName(targetType, targetName),
                level,
                schemaId,
                requiredInputs(job, descriptor).size(),
                job.getLastValidationAt(),
                job.getLastValidationStatus() == null ? ScheduleValidationStatus.UNKNOWN : job.getLastValidationStatus(),
                job.getLastValidationMessage(),
                owner,
                job.isEnabled(),
                job.getStatus()
        );
    }

    private ValidationOutcome validate(ScheduledJob job) {
        ScheduledJobHandlerDescriptor descriptor = jobHandlerRegistry.findByClassName(job.getHandlerClass()).orElse(null);
        if (descriptor == null) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Обработчик не зарегистрирован: " + job.getHandlerClass(), List.of());
        }
        if (!descriptor.enabled()) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Обработчик отключён: " + job.getHandlerClass(), List.of());
        }

        ScheduleTargetType targetType = effectiveTargetType(job, descriptor);
        String targetName = effectiveTargetName(job, descriptor);
        if (targetType == null) {
            return new ValidationOutcome(ScheduleValidationStatus.WARNING, "Цель не настроена; разрешён запуск только обработчика", missingInputs(job, descriptor));
        }
        if (targetName == null || targetName.isBlank()) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Для типа цели \"" + targetTypeLabel(targetType) + "\" нужно указать имя цели", List.of());
        }
        if (targetType == ScheduleTargetType.AGENT && agentRegistryService.getAgent(targetName).isEmpty()) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Агент не найден: " + targetName, List.of());
        }
        if (targetType == ScheduleTargetType.PIPELINE && !pipelineRegistryService.exists(targetName)) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Пайплайн не найден: " + targetName, List.of());
        }

        List<String> missingInputs = missingInputs(job, descriptor);
        if (!missingInputs.isEmpty()) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, "Не заполнены обязательные входные данные: " + String.join(", ", missingInputs), missingInputs);
        }
        Optional<String> typeError = firstTypeError(job, descriptor);
        if (typeError.isPresent()) {
            return new ValidationOutcome(ScheduleValidationStatus.ERROR, typeError.get(), List.of());
        }
        return new ValidationOutcome(ScheduleValidationStatus.SUCCESS, "Сопоставление успешно прошло проверку", List.of());
    }

    private List<String> missingInputs(ScheduledJob job, ScheduledJobHandlerDescriptor descriptor) {
        List<String> requiredInputs = requiredInputs(job, descriptor);
        if (requiredInputs.isEmpty()) {
            return List.of();
        }
        JsonNode parameters = parameters(job);
        return requiredInputs.stream()
                .filter(input -> parameters == null || !parameters.has(input) || parameters.get(input).isNull())
                .toList();
    }

    private Optional<String> firstTypeError(ScheduledJob job, ScheduledJobHandlerDescriptor descriptor) {
        if (descriptor == null || descriptor.parameterSchema().isEmpty()) {
            return Optional.empty();
        }
        JsonNode parameters = parameters(job);
        if (parameters == null) {
            return job.getParameters() == null || job.getParameters().isBlank()
                    ? Optional.empty()
                    : Optional.of("Параметры должны быть корректным JSON-объектом");
        }
        for (ParameterSchemaField field : descriptor.parameterSchema()) {
            JsonNode value = parameters.get(field.name());
            if (value == null || value.isNull()) {
                continue;
            }
            if (!matchesType(value, field.type())) {
                return Optional.of("Параметр " + field.name() + " должен иметь тип " + parameterTypeLabel(field.type()));
            }
        }
        return Optional.empty();
    }

    private boolean matchesType(JsonNode value, String type) {
        if (type == null || type.isBlank()) {
            return true;
        }
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            default -> true;
        };
    }

    private JsonNode parameters(ScheduledJob job) {
        if (job.getParameters() == null || job.getParameters().isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(job.getParameters());
            return node.isObject() ? node : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private Flux<RelatedScheduleMapping> relatedSchedules(ScheduledJob job) {
        ScheduledJobHandlerDescriptor descriptor = jobHandlerRegistry.findByClassName(job.getHandlerClass()).orElse(null);
        ScheduleTargetType targetType = effectiveTargetType(job, descriptor);
        String targetName = effectiveTargetName(job, descriptor);
        return scheduledJobRepository.findAll()
                .filter(candidate -> !candidate.getId().equals(job.getId()))
                .filter(candidate -> sameHandler(candidate, job) || sameTarget(candidate, targetType, targetName))
                .map(candidate -> new RelatedScheduleMapping(
                        candidate.getId(),
                        candidate.getName(),
                        candidate.getCronExpression(),
                        candidate.getTimeZone(),
                        candidate.isEnabled(),
                        candidate.getStatus()
                ));
    }

    private Flux<ScheduleMappingExecution> recentExecutions(Long jobId) {
        return jobExecutionRepository.findHistory(jobId, null, null, null, 5, 0)
                .map(this::execution);
    }

    private ScheduleMappingExecution execution(JobExecution execution) {
        return new ScheduleMappingExecution(
                execution.getId(),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getTriggerSource(),
                execution.getErrorMessage()
        );
    }

    private boolean sameHandler(ScheduledJob candidate, ScheduledJob job) {
        return candidate.getHandlerClass() != null && candidate.getHandlerClass().equals(job.getHandlerClass());
    }

    private boolean sameTarget(ScheduledJob candidate, ScheduleTargetType targetType, String targetName) {
        if (targetType == null || targetName == null) {
            return false;
        }
        ScheduledJobHandlerDescriptor descriptor = jobHandlerRegistry.findByClassName(candidate.getHandlerClass()).orElse(null);
        return targetType == effectiveTargetType(candidate, descriptor) && targetName.equals(effectiveTargetName(candidate, descriptor));
    }

    private List<String> requiredInputs(ScheduledJob job, ScheduledJobHandlerDescriptor descriptor) {
        if (descriptor == null) {
            return List.of();
        }
        if (!descriptor.requiredInputs().isEmpty()) {
            return descriptor.requiredInputs();
        }
        return descriptor.parameterSchema().stream()
                .filter(ParameterSchemaField::required)
                .map(ParameterSchemaField::name)
                .toList();
    }

    private ScheduleTargetType effectiveTargetType(ScheduledJob job, ScheduledJobHandlerDescriptor descriptor) {
        if (job.getTargetType() != null) {
            return job.getTargetType();
        }
        if (descriptor != null && descriptor.targetType() != null) {
            return descriptor.targetType();
        }
        if (job.getPipelineName() != null && !job.getPipelineName().isBlank()) {
            return ScheduleTargetType.PIPELINE;
        }
        return null;
    }

    private String effectiveTargetName(ScheduledJob job, ScheduledJobHandlerDescriptor descriptor) {
        String targetName = firstNonBlank(job.getTargetName(), descriptor == null ? null : descriptor.targetName());
        if (targetName != null) {
            return targetName;
        }
        return firstNonBlank(job.getPipelineName());
    }

    private String targetDisplayName(ScheduleTargetType targetType, String targetName) {
        if (targetType == null || targetName == null) {
            return null;
        }
        if (targetType == ScheduleTargetType.AGENT) {
            return agentRegistryService.getAllAgents().stream()
                    .filter(agent -> agent.name().equals(targetName))
                    .findFirst()
                    .map(AgentDefinition::description)
                    .orElse(targetName);
        }
        return pipelineRegistryService.getPipelineDefinitions().getOrDefault(targetName,
                new PipelineRegistryService.PipelineDefinition(targetName, targetName, List.of())).description();
    }

    private boolean matches(ScheduleMappingRow row, ScheduleMappingFilter filter) {
        if (filter.targetType() != null && row.targetType() != filter.targetType()) {
            return false;
        }
        if (filter.level() != null && row.level() != filter.level()) {
            return false;
        }
        if (filter.enabled() != null && row.enabled() != filter.enabled()) {
            return false;
        }
        if (filter.status() != null && row.status() != filter.status()) {
            return false;
        }
        if (filter.validationStatus() != null && row.lastValidationStatus() != filter.validationStatus()) {
            return false;
        }
        if (filter.owner() != null && !filter.owner().isBlank()
                && (row.owner() == null || !row.owner().equalsIgnoreCase(filter.owner().trim()))) {
            return false;
        }
        if (filter.query() == null || filter.query().isBlank()) {
            return true;
        }
        String query = filter.query().toLowerCase(Locale.ROOT);
        return contains(row.jobName(), query)
                || contains(row.description(), query)
                || contains(row.handlerClass(), query)
                || contains(row.targetName(), query)
                || contains(row.targetDisplayName(), query);
    }

    private Comparator<ScheduleMappingRow> comparator(String sort) {
        String normalized = sort == null ? "jobName,asc" : sort.toLowerCase(Locale.ROOT);
        Comparator<ScheduleMappingRow> comparator;
        if (normalized.startsWith("targettype")) {
            comparator = Comparator.comparing(row -> stringValue(row.targetType()));
        } else if (normalized.startsWith("level")) {
            comparator = Comparator.comparing(row -> stringValue(row.level()));
        } else if (normalized.startsWith("lastvalidationat")) {
            comparator = Comparator.comparing(ScheduleMappingRow::lastValidationAt, Comparator.nullsLast(Comparator.naturalOrder()));
        } else if (normalized.startsWith("status")) {
            comparator = Comparator.comparing(row -> stringValue(row.status()));
        } else {
            comparator = Comparator.comparing(row -> stringValue(row.jobName()));
        }
        return normalized.contains("desc") ? comparator.reversed() : comparator;
    }

    private int normalizeSize(int size) {
        if (size <= 0) {
            return DEFAULT_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private String targetTypeLabel(ScheduleTargetType targetType) {
        return switch (targetType) {
            case AGENT -> "Агент";
            case PIPELINE -> "Пайплайн";
            case TMS -> "TMS";
            case KNOWLEDGE -> "База знаний";
            case MAINTENANCE -> "Обслуживание";
            case INTEGRATION -> "Интеграция";
        };
    }

    private String parameterTypeLabel(String type) {
        if (type == null || type.isBlank()) {
            return "строка";
        }
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "integer" -> "целое число";
            case "number" -> "число";
            case "boolean" -> "логический";
            case "object" -> "объект";
            case "array" -> "массив";
            default -> "строка";
        };
    }

    private MappingNotFoundException notFound(Long jobId) {
        return new MappingNotFoundException("Сопоставление расписания не найдено: " + jobId);
    }

    private record ValidationOutcome(ScheduleValidationStatus status, String message, List<String> missingInputs) {
        private ValidationOutcome {
            missingInputs = missingInputs == null ? List.of() : List.copyOf(missingInputs);
        }
    }

    public static class MappingNotFoundException extends RuntimeException {
        public MappingNotFoundException(String message) {
            super(message);
        }
    }
}
