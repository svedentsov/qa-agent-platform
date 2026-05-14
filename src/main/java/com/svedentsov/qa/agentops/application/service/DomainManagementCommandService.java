package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.DomainManagementDomainRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementFormulaSettingsRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementMetricRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileCreateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DomainManagementCommandService {

    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final EvaluationModelCommandService evaluationModelCommandService;
    private final DomainProfileCommandService domainProfileCommandService;
    private final DomainManagementMatrixService matrixService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsAuditService auditService;

    public Mono<DomainManagementMatrixResponse> createDomain(DomainManagementDomainRequest request) {
        if (request == null || isBlank(request.name())) {
            return Mono.error(new IllegalArgumentException("Название домена обязательно"));
        }
        String code = normalize(firstNonBlank(request.code(), request.name()));
        return domainRepository.findByCode(code)
                .flatMap(existing -> Mono.<AgentOpsEvaluationDomain>error(new IllegalArgumentException("Домен уже существует: " + code)))
                .switchIfEmpty(actorResolver.resolve(request.updatedBy())
                        .flatMap(actor -> {
                            AgentOpsEvaluationDomain domain = AgentOpsEvaluationDomain.builder()
                                    .code(code)
                                    .name(request.name().trim())
                                    .description(blankToNull(request.description()))
                                    .parentCode(blankToNull(request.parentCode()))
                                    .domainType(normalizeDomainType(request.domainType(), code))
                                    .sortOrder(request.sortOrder() == null ? 0 : request.sortOrder())
                                    .status(firstNonBlank(request.status(), "active"))
                                    .build();
                            return domainRepository.save(domain)
                                    .flatMap(saved -> auditService.record(
                                                    request.projectId(),
                                                    "evaluation_domain",
                                                    saved.getId(),
                                                    "create",
                                                    actor,
                                                    Map.of("domainCode", saved.getCode())
                                            )
                                            .thenReturn(saved));
                        }))
                .flatMap(saved -> maybeCreateProfile(saved, request)
                        .flatMap(profileId -> matrixService.getMatrix(
                                request.projectId(),
                                saved.getCode(),
                                profileId.orElse(null),
                                null,
                                null,
                                null,
                                false
                        )));
    }

    public Mono<DomainManagementMatrixResponse> updateDomain(String domainCode, DomainManagementDomainRequest request) {
        String normalizedCode = normalize(domainCode);
        if (normalizedCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("Код домена обязателен"));
        }
        return domainRepository.findByCode(normalizedCode)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Домен не найден: " + normalizedCode)))
                .flatMap(domain -> actorResolver.resolve(request == null ? null : request.updatedBy())
                        .flatMap(actor -> {
                            if (request != null) {
                                if (!isBlank(request.name())) {
                                    domain.setName(request.name().trim());
                                }
                                domain.setDescription(blankToNull(request.description()));
                                domain.setParentCode(blankToNull(request.parentCode()));
                                if (!isBlank(request.domainType())) {
                                    domain.setDomainType(normalizeDomainType(request.domainType(), domain.getCode()));
                                }
                                if (request.sortOrder() != null) {
                                    domain.setSortOrder(request.sortOrder());
                                }
                                if (!isBlank(request.status())) {
                                    domain.setStatus(request.status().trim().toLowerCase(Locale.ROOT));
                                }
                            }
                            return domainRepository.save(domain)
                                    .flatMap(saved -> auditService.record(
                                                    request == null ? null : request.projectId(),
                                                    "evaluation_domain",
                                                    saved.getId(),
                                                    "update",
                                                    actor,
                                                    Map.of("domainCode", saved.getCode())
                                            )
                                            .thenReturn(saved));
                        }))
                .flatMap(saved -> matrixService.getMatrix(
                        request == null ? null : request.projectId(),
                        saved.getCode(),
                        null,
                        null,
                        null,
                        null,
                        false
                ));
    }

    public Mono<DomainManagementMatrixResponse> updateProfileGroupRules(
            UUID profileId,
            DomainManagementGroupRulesUpdateRequest request
    ) {
        if (request == null || request.groupRules() == null) {
            return Mono.error(new IllegalArgumentException("Список правил групп обязателен"));
        }
        return modelRepository.findById(profileId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль домена не найден: " + profileId)))
                .flatMap(profile -> {
                    UUID versionId = editableVersionId(profile);
                    if (versionId == null) {
                        return Mono.error(new IllegalArgumentException("У профиля нет версии для редактирования: " + profileId));
                    }
                    EvaluationModelGroupRulesUpdateRequest delegateRequest = EvaluationModelGroupRulesUpdateRequest.builder()
                            .groupRules(request.groupRules())
                            .updatedBy(request.updatedBy())
                            .build();
                    return evaluationModelCommandService.updateGroupRules(versionId, delegateRequest)
                            .then(matrixService.getMatrix(
                                    request.projectId(),
                                    profile.getDomainCode(),
                                    profileId,
                                    request.environment(),
                                    null,
                                    null,
                                    false
                            ));
                });
    }

    public Mono<DomainManagementMatrixResponse> updateProfileMetricRules(
            UUID profileId,
            DomainManagementMetricRulesUpdateRequest request
    ) {
        if (request == null || request.rules() == null) {
            return Mono.error(new IllegalArgumentException("Список правил метрик обязателен"));
        }
        return modelRepository.findById(profileId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль домена не найден: " + profileId)))
                .flatMap(profile -> {
                    UUID versionId = editableVersionId(profile);
                    if (versionId == null) {
                        return Mono.error(new IllegalArgumentException("У профиля нет версии для редактирования: " + profileId));
                    }
                    EvaluationModelRulesUpdateRequest delegateRequest = EvaluationModelRulesUpdateRequest.builder()
                            .rules(request.rules())
                            .updatedBy(request.updatedBy())
                            .build();
                    return evaluationModelCommandService.updateRules(versionId, delegateRequest)
                            .then(matrixService.getMatrix(
                                    request.projectId(),
                                    profile.getDomainCode(),
                                    profileId,
                                    request.environment(),
                                    null,
                                    null,
                                    false
                            ));
                });
    }

    public Mono<DomainManagementMatrixResponse> updateProfileAgentTypes(
            UUID profileId,
            DomainProfileAgentTypesUpdateRequest request
    ) {
        return modelRepository.findById(profileId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль домена не найден: " + profileId)))
                .flatMap(profile -> {
                    if (editableVersionId(profile) == null) {
                        return Mono.error(new IllegalArgumentException("У профиля нет черновой версии для редактирования: " + profileId));
                    }
                    return domainProfileCommandService.updateAgentTypes(profileId, request)
                        .then(matrixService.getMatrix(
                                profile.getProjectId(),
                                profile.getDomainCode(),
                                profileId,
                                null,
                                null,
                                null,
                                false
                        ));
                });
    }

    public Mono<DomainManagementMatrixResponse> upsertEnvironmentOverride(
            UUID modelVersionId,
            DomainProfileEnvironmentOverrideRequest request
    ) {
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля не найдена: " + modelVersionId)))
                .flatMap(version -> modelRepository.findById(version.getModelId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль не найден: " + version.getModelId())))
                        .flatMap(profile -> {
                            if (!modelVersionId.equals(editableVersionId(profile))) {
                                return Mono.error(new IllegalArgumentException("Переопределения окружения можно менять только в черновой версии профиля: " + profile.getId()));
                            }
                            return domainProfileCommandService.upsertEnvironmentOverride(modelVersionId, request)
                                .then(matrixService.getMatrix(
                                        profile.getProjectId(),
                                        profile.getDomainCode(),
                                        profile.getId(),
                                        request == null ? null : request.environment(),
                                        null,
                                        null,
                                        false
                                ));
                        }));
    }

    public Mono<EvaluationModelVersionResponse> updateFormulaSettings(
            UUID modelVersionId,
            DomainManagementFormulaSettingsRequest request
    ) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Параметры формулы обязательны"));
        }
        EvaluationModelVersionUpdateRequest delegateRequest = EvaluationModelVersionUpdateRequest.builder()
                .formula(request.formula())
                .verdictPassThreshold(request.verdictPassThreshold())
                .verdictWarnThreshold(request.verdictWarnThreshold())
                .verdictFailThreshold(request.verdictFailThreshold())
                .verdictTargetThreshold(request.verdictTargetThreshold())
                .verdictExcellentThreshold(request.verdictExcellentThreshold())
                .normalizationConfig(request.normalizationConfig())
                .updatedBy(request.updatedBy())
                .build();
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля не найдена: " + modelVersionId)))
                .flatMap(version -> modelRepository.findById(version.getModelId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль не найден: " + version.getModelId())))
                        .flatMap(profile -> {
                            if (!modelVersionId.equals(editableVersionId(profile))) {
                                return Mono.error(new IllegalArgumentException("Формулу и пороги можно менять только в черновой версии профиля: " + profile.getId()));
                            }
                            return evaluationModelCommandService.updateVersion(modelVersionId, delegateRequest);
                        }));
    }

    private UUID editableVersionId(AgentOpsEvaluationModel profile) {
        return profile.getDraftVersionId();
    }

    private Mono<Optional<UUID>> maybeCreateProfile(
            AgentOpsEvaluationDomain domain,
            DomainManagementDomainRequest request
    ) {
        if (!Boolean.TRUE.equals(request.createProfile())) {
            return Mono.just(Optional.empty());
        }
        DomainProfileCreateRequest profileRequest = DomainProfileCreateRequest.builder()
                .projectId(request.projectId())
                .domainCode(domain.getCode())
                .profileCode(request.profileCode())
                .name(firstNonBlank(request.profileName(), domain.getName() + " Quality"))
                .description(firstNonBlank(request.profileDescription(), domain.getDescription()))
                .inheritsFromModelId(request.inheritsFromModelId())
                .baseProfile(Boolean.TRUE.equals(request.baseProfile()))
                .supportedAgentTypes(request.supportedAgentTypes())
                .createdBy(request.updatedBy())
                .build();
        return domainProfileCommandService.createProfile(profileRequest)
                .map(workspace -> Optional.ofNullable(profileId(workspace)));
    }

    private UUID profileId(DomainProfilesWorkspaceResponse workspace) {
        if (workspace == null) {
            return null;
        }
        if (workspace.selectedProfileId() != null) {
            return workspace.selectedProfileId();
        }
        if (workspace.inspector() != null && workspace.inspector().profile() != null) {
            return workspace.inspector().profile().id();
        }
        return null;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "-")
                .replaceAll("(^-|-$)", "");
    }

    private String normalizeDomainType(String value, String domainCode) {
        String normalized = isBlank(value) ? "business" : value.trim().toLowerCase(Locale.ROOT);
        if (!"business".equals(normalized) && !"technical".equals(normalized) && !"internal".equals(normalized)) {
            throw new IllegalArgumentException("Недопустимый тип домена: " + value);
        }
        return normalized;
    }

    private String firstNonBlank(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
