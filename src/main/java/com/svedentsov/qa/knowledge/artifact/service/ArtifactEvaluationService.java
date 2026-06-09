package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunComparisonDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillVersionChangeReportDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillVersionRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactEvaluationService {

    private final ArtifactRunRepository runRepository;
    private final ArtifactRepository artifactRepository;
    private final ArtifactValidationResultRepository validationResultRepository;
    private final ArtifactSkillVersionRepository skillVersionRepository;
    private final ArtifactJsonMapper jsonMapper;

    public Mono<ArtifactRunComparisonDto> compareRuns(UUID fromRunId, UUID toRunId) {
        if (fromRunId == null || toRunId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать fromRunId и toRunId."));
        }
        return Mono.zip(loadSnapshot(fromRunId), loadSnapshot(toRunId))
                .map(tuple -> toRunComparison(tuple.getT1(), tuple.getT2()));
    }

    public Mono<ArtifactSkillVersionChangeReportDto> skillVersionReport(
            UUID skillId,
            String fromVersion,
            String toVersion) {

        if (skillId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать skillId."));
        }
        if (hasText(fromVersion) && hasText(toVersion)) {
            return Mono.zip(
                            skillVersionRepository.findBySkillIdAndVersion(skillId, fromVersion.trim())
                                    .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                            "Версия навыка не найдена: " + skillId + " / " + fromVersion))),
                            skillVersionRepository.findBySkillIdAndVersion(skillId, toVersion.trim())
                                    .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                            "Версия навыка не найдена: " + skillId + " / " + toVersion))))
                    .map(tuple -> toSkillVersionReport(tuple.getT1(), tuple.getT2()));
        }
        return skillVersionRepository.findBySkillIdOrderByCreatedAtDesc(skillId)
                .collectList()
                .flatMap(versions -> {
                    if (versions.size() < 2) {
                        return Mono.error(new ResourceNotFoundException(
                                "Для отчета нужны минимум две версии навыка: " + skillId));
                    }
                    return Mono.just(toSkillVersionReport(versions.get(1), versions.get(0)));
                });
    }

    private Mono<RunSnapshot> loadSnapshot(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск артефактного агента не найден: " + runId)))
                .flatMap(run -> Mono.zip(
                                artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)
                                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Артефакт для запуска не найден: " + runId))),
                                validationResultRepository.findByRunIdOrderByCreatedAtAsc(runId).collectList()
                        )
                        .map(tuple -> new RunSnapshot(run, tuple.getT1(), tuple.getT2())));
    }

    private ArtifactRunComparisonDto toRunComparison(RunSnapshot from, RunSnapshot to) {
        Map<String, Object> fromPayload = jsonMapper.toMap(from.artifact().getPayloadJson());
        Map<String, Object> toPayload = jsonMapper.toMap(to.artifact().getPayloadJson());
        PayloadKeyDiff payloadDiff = diffPayloadKeys(fromPayload, toPayload);
        List<String> validationChangedKeys = changedValidationKeys(from.validationResults(), to.validationResults());
        List<String> newValidationIssues = newValidationIssueKeys(from.validationResults(), to.validationResults());
        List<String> resolvedValidationIssues = newValidationIssueKeys(to.validationResults(), from.validationResults());
        List<String> skillChanges = changedSnapshotKeys(
                jsonMapper.toList(from.run().getSkillSnapshotJson()),
                jsonMapper.toList(to.run().getSkillSnapshotJson()));
        List<String> validatorChanges = changedSnapshotKeys(
                jsonMapper.toList(from.run().getValidatorSnapshotJson()),
                jsonMapper.toList(to.run().getValidatorSnapshotJson()));

        boolean titleChanged = !Objects.equals(defaultString(from.artifact().getTitle()), defaultString(to.artifact().getTitle()));
        boolean markdownChanged = !Objects.equals(
                defaultString(from.artifact().getRenderedMarkdown()),
                defaultString(to.artifact().getRenderedMarkdown()));
        int changeCount = payloadDiff.changeCount()
                + validationChangedKeys.size()
                + skillChanges.size()
                + validatorChanges.size()
                + (titleChanged ? 1 : 0)
                + (markdownChanged ? 1 : 0);

        return new ArtifactRunComparisonDto(
                from.run().getId(),
                to.run().getId(),
                from.artifact().getId(),
                to.artifact().getId(),
                titleChanged,
                markdownChanged,
                payloadDiff.added(),
                payloadDiff.removed(),
                payloadDiff.changed(),
                validationChangedKeys,
                newValidationIssues,
                resolvedValidationIssues,
                skillChanges,
                validatorChanges,
                Map.of(
                        "fromStatus", defaultString(from.run().getStatus()),
                        "toStatus", defaultString(to.run().getStatus()),
                        "fromQualityStatus", defaultString(from.run().getQualityStatus()),
                        "toQualityStatus", defaultString(to.run().getQualityStatus()),
                        "qualityScoreDelta", safeDouble(to.run().getQualityScore()) - safeDouble(from.run().getQualityScore()),
                        "tokenInputDelta", safeLong(to.run().getTokenInput()) - safeLong(from.run().getTokenInput()),
                        "tokenOutputDelta", safeLong(to.run().getTokenOutput()) - safeLong(from.run().getTokenOutput()),
                        "changeCount", changeCount
                )
        );
    }

    private ArtifactSkillVersionChangeReportDto toSkillVersionReport(
            ArtifactSkillVersion from,
            ArtifactSkillVersion to) {

        Object fromExamples = jsonMapper.toObject(from.getExamplesJson());
        Object toExamples = jsonMapper.toObject(to.getExamplesJson());
        Object fromTests = jsonMapper.toObject(from.getTestsJson());
        Object toTests = jsonMapper.toObject(to.getTestsJson());

        boolean instructionChanged = !Objects.equals(defaultString(from.getInstruction()), defaultString(to.getInstruction()));
        boolean examplesChanged = !Objects.equals(fromExamples, toExamples);
        boolean testsChanged = !Objects.equals(fromTests, toTests);
        boolean statusChanged = !Objects.equals(defaultString(from.getStatus()), defaultString(to.getStatus()));
        boolean changelogChanged = !Objects.equals(defaultString(from.getChangelog()), defaultString(to.getChangelog()));

        List<String> categories = new ArrayList<>();
        addCategory(categories, instructionChanged, "INSTRUCTION");
        addCategory(categories, examplesChanged, "EXAMPLES");
        addCategory(categories, testsChanged, "TESTS");
        addCategory(categories, statusChanged, "STATUS");
        addCategory(categories, changelogChanged, "CHANGELOG");

        return new ArtifactSkillVersionChangeReportDto(
                to.getSkillId(),
                from.getId(),
                to.getId(),
                from.getVersion(),
                to.getVersion(),
                instructionChanged,
                examplesChanged,
                testsChanged,
                statusChanged,
                changelogChanged,
                categories,
                Map.of(
                        "instructionLengthDelta", defaultString(to.getInstruction()).length() - defaultString(from.getInstruction()).length(),
                        "exampleCountDelta", collectionSize(toExamples) - collectionSize(fromExamples),
                        "testCountDelta", collectionSize(toTests) - collectionSize(fromTests),
                        "fromStatus", defaultString(from.getStatus()),
                        "toStatus", defaultString(to.getStatus()),
                        "changeCount", categories.size()
                )
        );
    }

    private void addCategory(List<String> categories, boolean changed, String category) {
        if (changed) {
            categories.add(category);
        }
    }

    private List<String> changedValidationKeys(
            List<ArtifactValidationResult> fromResults,
            List<ArtifactValidationResult> toResults) {

        Map<String, String> fromStatuses = validationStatuses(fromResults);
        Map<String, String> toStatuses = validationStatuses(toResults);
        Set<String> keys = new LinkedHashSet<>(fromStatuses.keySet());
        keys.addAll(toStatuses.keySet());
        return keys.stream()
                .filter(key -> !Objects.equals(fromStatuses.get(key), toStatuses.get(key)))
                .toList();
    }

    private List<String> newValidationIssueKeys(
            List<ArtifactValidationResult> baseline,
            List<ArtifactValidationResult> candidate) {

        Set<String> baselineIssues = issueKeys(baseline);
        return issueKeys(candidate).stream()
                .filter(key -> !baselineIssues.contains(key))
                .toList();
    }

    private Map<String, String> validationStatuses(List<ArtifactValidationResult> results) {
        Map<String, String> statuses = new LinkedHashMap<>();
        for (ArtifactValidationResult result : results) {
            statuses.put(validationKey(result), defaultString(result.getStatus()));
        }
        return statuses;
    }

    private Set<String> issueKeys(List<ArtifactValidationResult> results) {
        Set<String> keys = new LinkedHashSet<>();
        for (ArtifactValidationResult result : results) {
            if (!"PASS".equals(result.getStatus()) && !"SKIPPED".equals(result.getStatus())) {
                keys.add(validationKey(result));
            }
        }
        return keys;
    }

    private String validationKey(ArtifactValidationResult result) {
        return defaultString(result.getValidatorKey()) + ":" + defaultString(result.getFieldPath());
    }

    private List<String> changedSnapshotKeys(List<Object> fromSnapshot, List<Object> toSnapshot) {
        Map<String, Map<String, Object>> fromByKey = snapshotByKey(fromSnapshot);
        Map<String, Map<String, Object>> toByKey = snapshotByKey(toSnapshot);
        Set<String> keys = new LinkedHashSet<>(fromByKey.keySet());
        keys.addAll(toByKey.keySet());
        return keys.stream()
                .filter(key -> !Objects.equals(fromByKey.get(key), toByKey.get(key)))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Map<String, Object>> snapshotByKey(List<Object> snapshot) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        for (Object item : snapshot) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                continue;
            }
            Map<String, Object> map = (Map<String, Object>) rawMap;
            String key = valueAsString(map.get("key"));
            if (hasText(key)) {
                result.put(key, map);
            }
        }
        return result;
    }

    private PayloadKeyDiff diffPayloadKeys(Map<String, Object> fromPayload, Map<String, Object> toPayload) {
        Set<String> fromKeys = new LinkedHashSet<>(fromPayload.keySet());
        Set<String> toKeys = new LinkedHashSet<>(toPayload.keySet());

        List<String> added = new ArrayList<>(toKeys);
        added.removeAll(fromKeys);
        List<String> removed = new ArrayList<>(fromKeys);
        removed.removeAll(toKeys);
        List<String> changed = fromKeys.stream()
                .filter(toKeys::contains)
                .filter(key -> !Objects.equals(fromPayload.get(key), toPayload.get(key)))
                .toList();

        return new PayloadKeyDiff(added, removed, changed);
    }

    private int collectionSize(Object value) {
        if (value instanceof List<?> list) {
            return list.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        return value == null ? 0 : 1;
    }

    private double safeDouble(Double value) {
        return value == null ? 0.0 : value;
    }

    private long safeLong(Long value) {
        return value == null ? 0L : value;
    }

    private String valueAsString(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record RunSnapshot(
            ArtifactRun run,
            Artifact artifact,
            List<ArtifactValidationResult> validationResults
    ) {
    }

    private record PayloadKeyDiff(
            List<String> added,
            List<String> removed,
            List<String> changed
    ) {
        int changeCount() {
            return added.size() + removed.size() + changed.size();
        }
    }
}
