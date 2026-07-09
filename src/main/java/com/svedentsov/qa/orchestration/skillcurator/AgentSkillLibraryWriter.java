package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillVersionRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.application.SkillService;
import com.svedentsov.qa.skills.application.SkillValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Единственная точка применения approved skill proposals к существующей библиотеке skills.
 *
 * <p>Writer не принимает кандидатов и не применяет proposal без статуса {@code APPROVED}. В dry-run
 * режиме он проверяет применимость и возвращает целевой идентификатор без записи.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentSkillLibraryWriter {

    private final SkillService skillService;
    private final SkillValidationService validationService;
    private final AgentSkillCuratorProperties properties;

    public Mono<SkillWriteResult> apply(AgentSkillProposal proposal, boolean dryRun) {
        if (proposal == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Proposal is required"));
        }
        if (proposal.status() != ProposalStatus.APPROVED) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Only APPROVED proposal can be applied"));
        }
        if (!dryRun && !properties.isWriterEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Agent Skill Curator writer is disabled"));
        }
        if (proposal.action() != ProposalAction.DEPRECATE) {
            SkillValidationService.SkillValidation validation = validationService.validateSkillMd(proposal.proposedSkillMd());
            if (validation.invalid()) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Proposed SKILL.md is invalid: " + validation.messages()));
            }
        }
        if (dryRun) {
            return Mono.just(new SkillWriteResult(
                    proposal.targetSkillId(),
                    proposal.targetSkillVersionId(),
                    true,
                    "dry_run_ok",
                    Map.of("action", proposal.action().name())
            ));
        }
        return switch (proposal.action()) {
            case CREATE -> create(proposal);
            case UPDATE, MERGE -> updateOrMerge(proposal);
            case DEPRECATE -> deprecate(proposal);
            case REJECT -> Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Rejected action cannot be applied"));
        };
    }

    private Mono<SkillWriteResult> create(AgentSkillProposal proposal) {
        String slug = validationService.slugify(proposal.title() + "-" + proposal.proposalId().toString().substring(0, 8));
        CreateSkillRequest request = new CreateSkillRequest(
                slug,
                proposal.title(),
                proposal.summary(),
                proposal.proposedSkillMd(),
                List.of()
        );
        return skillService.createSkill(request)
                .map(detail -> result(detail, false, "created"));
    }

    private Mono<SkillWriteResult> updateOrMerge(AgentSkillProposal proposal) {
        UUID targetSkillId = proposal.targetSkillId();
        if (targetSkillId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Target skill is required"));
        }
        return skillService.getSkill(targetSkillId)
                .flatMap(detail -> {
                    assertTargetVersionUnchanged(proposal, detail);
                    String current = detail.currentVersion() == null ? "" : detail.currentVersion().skillMd();
                    String next = proposal.action() == ProposalAction.MERGE
                            ? merge(current, proposal.proposedSkillMd(), proposal)
                            : proposal.proposedSkillMd();
                    CreateSkillVersionRequest request = new CreateSkillVersionRequest(
                            next,
                            List.of(),
                            "Agent Skill Curator proposal " + proposal.proposalId()
                    );
                    return skillService.createVersion(targetSkillId, request);
                })
                .map(detail -> result(detail, false, proposal.action() == ProposalAction.MERGE ? "merged" : "updated"));
    }

    private Mono<SkillWriteResult> deprecate(AgentSkillProposal proposal) {
        UUID targetSkillId = proposal.targetSkillId();
        if (targetSkillId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Target skill is required"));
        }
        return skillService.getSkill(targetSkillId)
                .doOnNext(detail -> assertTargetVersionUnchanged(proposal, detail))
                .then(skillService.archive(targetSkillId))
                .thenReturn(new SkillWriteResult(targetSkillId, null, false, "deprecated", Map.of("action", "DEPRECATE")));
    }

    private void assertTargetVersionUnchanged(AgentSkillProposal proposal, SkillDetailResponse detail) {
        UUID expectedVersionId = proposal.targetSkillVersionId();
        UUID currentVersionId = detail == null || detail.currentVersion() == null ? null : detail.currentVersion().id();
        if (expectedVersionId != null && currentVersionId != null && !expectedVersionId.equals(currentVersionId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Target skill version changed since proposal review");
        }
    }

    private String merge(String current, String proposed, AgentSkillProposal proposal) {
        String safeCurrent = current == null ? "" : current.trim();
        String safeProposed = proposed == null ? "" : proposed.trim();
        return safeCurrent
                + "\n\n---\n\n"
                + "## Curator merge proposal " + proposal.proposalId() + "\n\n"
                + safeProposed;
    }

    private SkillWriteResult result(SkillDetailResponse detail, boolean dryRun, String action) {
        UUID skillId = detail == null || detail.skill() == null ? null : detail.skill().id();
        UUID versionId = detail == null || detail.currentVersion() == null ? null : detail.currentVersion().id();
        return new SkillWriteResult(skillId, versionId, dryRun, action, Map.of("action", action));
    }

    /**
     * Хранит компактный набор данных Skill Write Result, передаваемый внутри контура куратора навыков агентов.
     */
    public record SkillWriteResult(
            UUID skillId,
            UUID skillVersionId,
            boolean dryRun,
            String action,
            Map<String, Object> metadata
    ) {
        public SkillWriteResult {
            metadata = SkillCuratorCollections.metadata(metadata);
        }
    }
}
