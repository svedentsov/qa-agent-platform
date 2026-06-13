package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactAgentFeatureFlag;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactReview;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.dto.AgentTemplateDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactAgentFeatureFlagDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactCitationDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactContractDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRevisionDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunEventDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillVersionDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidationResultDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidatorDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ArtifactDtoMapper {

    private final ArtifactJsonMapper jsonMapper;

    public AgentTemplateDto toDto(AgentTemplate template) {
        return toDto(template, List.of(), List.of());
    }

    public AgentTemplateDto toDto(AgentTemplate template, List<String> skillKeys, List<String> validatorKeys) {
        return new AgentTemplateDto(
                template.getId(),
                template.getKey(),
                template.getName(),
                template.getDescription(),
                template.getArtifactType(),
                jsonMapper.toMap(template.getInputPolicyJson()),
                template.getArtifactContractId(),
                jsonMapper.toMap(template.getReviewPolicyJson()),
                jsonMapper.toMap(template.getPublishPolicyJson()),
                skillKeys == null ? List.of() : skillKeys,
                validatorKeys == null ? List.of() : validatorKeys,
                template.getEnabled(),
                template.getScopeType(),
                template.getSpaceId(),
                template.getProjectId(),
                template.getCreatedBy(),
                template.getCreatedAt(),
                template.getUpdatedAt()
        );
    }

    public ArtifactAgentFeatureFlagDto toDto(ArtifactAgentFeatureFlag flag) {
        return new ArtifactAgentFeatureFlagDto(
                flag.getKey(),
                flag.getEnabled(),
                flag.getDescription(),
                jsonMapper.toMap(flag.getMetadataJson()),
                flag.getUpdatedAt()
        );
    }

    public ArtifactContractDto toDto(ArtifactContract contract) {
        return new ArtifactContractDto(
                contract.getId(),
                contract.getArtifactType(),
                contract.getSchemaVersion(),
                jsonMapper.toMap(contract.getJsonSchemaJson()),
                contract.getRenderTemplate(),
                jsonMapper.toObject(contract.getExamplesJson()),
                contract.getStatus(),
                contract.getCreatedAt(),
                contract.getUpdatedAt()
        );
    }

    public ArtifactSkillDto toDto(ArtifactSkill skill) {
        return toDto(skill, null);
    }

    public ArtifactSkillDto toDto(ArtifactSkill skill, ArtifactSkillVersion latestVersion) {
        return new ArtifactSkillDto(
                skill.getId(),
                skill.getKey(),
                skill.getName(),
                skill.getDescription(),
                skill.getSkillType(),
                jsonMapper.toMap(skill.getInputContractJson()),
                jsonMapper.toMap(skill.getOutputContractJson()),
                skill.getStatus(),
                skill.getScopeType(),
                skill.getSpaceId(),
                skill.getProjectId(),
                latestVersion == null ? null : toDto(latestVersion),
                skill.getCreatedAt(),
                skill.getUpdatedAt()
        );
    }

    public ArtifactSkillVersionDto toDto(ArtifactSkillVersion version) {
        return new ArtifactSkillVersionDto(
                version.getId(),
                version.getSkillId(),
                version.getVersion(),
                version.getInstruction(),
                jsonMapper.toObject(version.getExamplesJson()),
                jsonMapper.toObject(version.getTestsJson()),
                version.getChangelog(),
                version.getStatus(),
                version.getCreatedAt(),
                version.getUpdatedAt()
        );
    }

    public ArtifactValidatorDto toDto(ArtifactValidator validator) {
        var ruleConfig = jsonMapper.toMap(validator.getRuleConfigJson());
        return new ArtifactValidatorDto(
                validator.getId(),
                validator.getKey(),
                validator.getName(),
                validator.getDescription(),
                validator.getValidatorType(),
                validator.getSeverity(),
                validator.getBlocking(),
                ArtifactValidationGatePolicy.profile(
                        validator.getKey(),
                        ruleConfig,
                        Boolean.TRUE.equals(validator.getBlocking())),
                ruleConfig,
                jsonMapper.toMap(validator.getInputContractJson()),
                validator.getStatus(),
                validator.getScopeType(),
                validator.getSpaceId(),
                validator.getProjectId(),
                validator.getCreatedAt(),
                validator.getUpdatedAt()
        );
    }

    public ArtifactRunDto toDto(ArtifactRun run) {
        return new ArtifactRunDto(
                run.getId(),
                run.getTemplateId(),
                run.getArtifactType(),
                run.getIdempotencyKey(),
                jsonMapper.toObject(run.getSourceRefsJson()),
                jsonMapper.toObject(run.getDecompositionRunIdsJson()),
                jsonMapper.toObject(run.getSelectedFragmentIdsJson()),
                jsonMapper.toObject(run.getSkillSnapshotJson()),
                jsonMapper.toObject(run.getValidatorSnapshotJson()),
                jsonMapper.toMap(run.getContractSnapshotJson()),
                jsonMapper.toMap(run.getRequestOptionsJson()),
                run.getStatus(),
                run.getQualityStatus(),
                run.getQualityScore(),
                run.getTokenInput(),
                run.getTokenOutput(),
                run.getCostEstimate(),
                run.getErrorMessage(),
                run.getStartedAt(),
                run.getCompletedAt(),
                run.getRequestedBy(),
                run.getCreatedAt(),
                run.getUpdatedAt()
        );
    }

    public ArtifactDto toDto(Artifact artifact) {
        return new ArtifactDto(
                artifact.getId(),
                artifact.getRunId(),
                artifact.getTemplateId(),
                artifact.getArtifactType(),
                artifact.getTitle(),
                artifact.getStatus(),
                jsonMapper.toMap(artifact.getPayloadJson()),
                artifact.getRenderedMarkdown(),
                artifact.getTargetKnowledgePageId(),
                artifact.getCreatedBy(),
                artifact.getCreatedAt(),
                artifact.getUpdatedAt()
        );
    }

    public ArtifactCitationDto toDto(ArtifactCitation citation) {
        return new ArtifactCitationDto(
                citation.getId(),
                citation.getArtifactId(),
                citation.getArtifactFieldPath(),
                citation.getSourceType(),
                citation.getSourcePageId(),
                citation.getSourceFileId(),
                citation.getAnalysisFragmentId(),
                citation.getSourceFragmentKey(),
                citation.getSourcePath(),
                citation.getSourceSnippet(),
                citation.getConfidence(),
                citation.getCreatedAt()
        );
    }

    public ArtifactValidationResultDto toDto(ArtifactValidationResult result) {
        return new ArtifactValidationResultDto(
                result.getId(),
                result.getRunId(),
                result.getArtifactId(),
                result.getValidatorKey(),
                result.getStatus(),
                result.getSeverity(),
                result.getBlocking(),
                result.getFieldPath(),
                result.getMessage(),
                result.getSuggestedFix(),
                jsonMapper.toMap(result.getEvidenceJson()),
                jsonMapper.toMap(result.getMetadataJson()),
                result.getCreatedAt()
        );
    }

    public ArtifactRunEventDto toDto(ArtifactRunEvent event) {
        return new ArtifactRunEventDto(
                event.getId(),
                event.getRunId(),
                event.getStage(),
                event.getStatus(),
                event.getMessage(),
                jsonMapper.toMap(event.getPayloadJson()),
                event.getCreatedAt()
        );
    }

    public ArtifactReviewDto toDto(ArtifactReview review) {
        return new ArtifactReviewDto(
                review.getId(),
                review.getArtifactId(),
                review.getRunId(),
                review.getReviewStatus(),
                review.getReviewer(),
                review.getComment(),
                jsonMapper.toMap(review.getMetadataJson()),
                review.getCreatedAt()
        );
    }

    public ArtifactRevisionDto toDto(ArtifactRevision revision) {
        return new ArtifactRevisionDto(
                revision.getId(),
                revision.getArtifactId(),
                revision.getRunId(),
                revision.getRevisionNumber(),
                revision.getChangeType(),
                revision.getTitle(),
                jsonMapper.toMap(revision.getPayloadJson()),
                revision.getRenderedMarkdown(),
                jsonMapper.toMap(revision.getDiffSummaryJson()),
                revision.getCreatedBy(),
                revision.getCreatedAt()
        );
    }
}
