package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillVersionRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactEvaluationServiceTest {

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private ArtifactValidationResultRepository validationResultRepository;

    @Mock
    private ArtifactSkillVersionRepository skillVersionRepository;

    private ArtifactEvaluationService service;

    @BeforeEach
    void setUp() {
        service = new ArtifactEvaluationService(
                runRepository,
                artifactRepository,
                validationResultRepository,
                skillVersionRepository,
                new ArtifactJsonMapper(new ObjectMapper())
        );
    }

    @Test
    void compareRunsReturnsPayloadValidationAndQualityDeltas() {
        UUID fromRunId = UUID.randomUUID();
        UUID toRunId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID fromArtifactId = UUID.randomUUID();
        UUID toArtifactId = UUID.randomUUID();

        ArtifactRun fromRun = ArtifactRun.builder()
                .id(fromRunId)
                .templateId(templateId)
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .qualityStatus(ArtifactRun.QUALITY_PASS)
                .qualityScore(1.0)
                .tokenInput(100L)
                .tokenOutput(20L)
                .skillSnapshotJson(Json.of("[{\"key\":\"writer\",\"status\":\"STABLE\"}]"))
                .validatorSnapshotJson(Json.of("[{\"key\":\"required\",\"severity\":\"HIGH\"}]"))
                .build();
        ArtifactRun toRun = ArtifactRun.builder()
                .id(toRunId)
                .templateId(templateId)
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .qualityStatus(ArtifactRun.QUALITY_PASS_WITH_WARNINGS)
                .qualityScore(0.88)
                .tokenInput(125L)
                .tokenOutput(31L)
                .skillSnapshotJson(Json.of("[{\"key\":\"writer\",\"status\":\"EXPERIMENTAL\"}]"))
                .validatorSnapshotJson(Json.of("[{\"key\":\"required\",\"severity\":\"HIGH\"}]"))
                .build();
        Artifact fromArtifact = Artifact.builder()
                .id(fromArtifactId)
                .runId(fromRunId)
                .title("Описание таблицы")
                .payloadJson(Json.of("{\"tableName\":\"payments\"}"))
                .renderedMarkdown("# payments")
                .build();
        Artifact toArtifact = Artifact.builder()
                .id(toArtifactId)
                .runId(toRunId)
                .title("Описание таблицы")
                .payloadJson(Json.of("{\"tableName\":\"payments\",\"sourceSystem\":\"billing\"}"))
                .renderedMarkdown("# payments\n\nsource")
                .build();

        when(runRepository.findById(fromRunId)).thenReturn(Mono.just(fromRun));
        when(runRepository.findById(toRunId)).thenReturn(Mono.just(toRun));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(fromRunId)).thenReturn(Mono.just(fromArtifact));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(toRunId)).thenReturn(Mono.just(toArtifact));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(fromRunId)).thenReturn(Flux.just(
                validation(fromRunId, fromArtifactId, "required", ArtifactValidationResult.STATUS_PASS, null)
        ));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(toRunId)).thenReturn(Flux.just(
                validation(toRunId, toArtifactId, "required", ArtifactValidationResult.STATUS_WARN, "columns")
        ));

        StepVerifier.create(service.compareRuns(fromRunId, toRunId))
                .assertNext(comparison -> {
                    assertThat(comparison.markdownChanged()).isTrue();
                    assertThat(comparison.payloadAddedKeys()).containsExactly("sourceSystem");
                    assertThat(comparison.validationChangedKeys()).containsExactlyInAnyOrder("required:", "required:columns");
                    assertThat(comparison.newValidationIssueKeys()).containsExactly("required:columns");
                    assertThat(comparison.skillSnapshotChangedKeys()).containsExactly("writer");
                    assertThat(comparison.summary()).containsEntry("tokenInputDelta", 25L);
                })
                .verifyComplete();
    }

    @Test
    void skillVersionReportComparesLatestTwoVersionsWhenQueryIsEmpty() {
        UUID skillId = UUID.randomUUID();
        ArtifactSkillVersion oldVersion = ArtifactSkillVersion.builder()
                .id(UUID.randomUUID())
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Старая инструкция")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .changelog("Начальная версия")
                .status("STABLE")
                .build();
        ArtifactSkillVersion newVersion = ArtifactSkillVersion.builder()
                .id(UUID.randomUUID())
                .skillId(skillId)
                .version("2.0.0")
                .instruction("Новая инструкция с уточнениями")
                .examplesJson(Json.of("[{\"input\":\"table\"}]"))
                .testsJson(Json.of("[]"))
                .changelog("Обновлены правила")
                .status("STABLE")
                .build();

        when(skillVersionRepository.findBySkillIdOrderByCreatedAtDesc(skillId)).thenReturn(Flux.just(newVersion, oldVersion));

        StepVerifier.create(service.skillVersionReport(skillId, null, null))
                .assertNext(report -> {
                    assertThat(report.fromVersion()).isEqualTo("1.0.0");
                    assertThat(report.toVersion()).isEqualTo("2.0.0");
                    assertThat(report.instructionChanged()).isTrue();
                    assertThat(report.examplesChanged()).isTrue();
                    assertThat(report.changeCategories()).containsExactly("INSTRUCTION", "EXAMPLES", "CHANGELOG");
                    assertThat(report.summary()).containsEntry("exampleCountDelta", 1);
                })
                .verifyComplete();
    }

    private ArtifactValidationResult validation(
            UUID runId,
            UUID artifactId,
            String validatorKey,
            String status,
            String fieldPath) {

        return ArtifactValidationResult.builder()
                .runId(runId)
                .artifactId(artifactId)
                .validatorKey(validatorKey)
                .status(status)
                .severity(ArtifactValidationResult.SEVERITY_MEDIUM)
                .fieldPath(fieldPath)
                .build();
    }
}
