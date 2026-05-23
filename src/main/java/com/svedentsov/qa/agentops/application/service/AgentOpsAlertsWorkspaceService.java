package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertRuleEnabledRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertRuleUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsEscalationChainUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAlertsWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AlertNotification;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertRuleMetadata;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationChain;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationStep;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AlertNotificationRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertRuleMetadataRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationChainRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationStepRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentOpsAlertsWorkspaceService {

    private static final String SOURCE_METRIC_RULE = "metric_rule";
    private static final String SOURCE_GROUP_RULE = "group_rule";
    private static final String SOURCE_SIGNAL_QUALITY_RULE = "signal_quality_rule";
    private static final String SOURCE_CUSTOM = "custom";

    private final EvaluationModelQueryService evaluationModelQueryService;
    private final AgentOpsSignalQualityRuleRepository signalQualityRuleRepository;
    private final AgentOpsAlertRuleMetadataRepository metadataRepository;
    private final AgentOpsEscalationChainRepository chainRepository;
    private final AgentOpsEscalationStepRepository stepRepository;
    private final AgentAlertRepository alertRepository;
    private final AlertNotificationRepository notificationRepository;
    private final AgentOpsAlertEventActionRepository actionRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<AgentOpsAlertsWorkspaceResponse> getWorkspace(
            UUID projectId,
            UUID modelVersionId,
            String query,
            String sourceType,
            String ruleSeverity,
            String ruleStatus,
            Boolean activeOnly,
            String agentName,
            String alertSeverity,
            String alertStatus,
            int offset,
            int limit
    ) {
        int normalizedOffset = Math.max(offset, 0);
        int normalizedLimit = Math.max(Math.min(limit, 100), 1);
        Mono<List<EvaluationModelSummaryResponse>> modelsMono = evaluationModelQueryService.getModels(projectId).collectList();
        Mono<List<AgentOpsAlertRuleMetadata>> metadataMono = metadataRepository.findForWorkspace(projectId).collectList();
        Mono<List<AgentOpsSignalQualityRule>> signalRulesMono = signalQualityRuleRepository.findAllByOrderByCodeAsc().collectList();

        return modelsMono.flatMap(models -> {
            UUID selectedVersionId = selectVersion(models, modelVersionId);
            Mono<List<EvaluationModelRuleResponse>> metricRulesMono = selectedVersionId == null
                    ? Mono.just(List.of())
                    : evaluationModelQueryService.getRules(selectedVersionId).collectList();
            Mono<List<EvaluationModelGroupRuleResponse>> groupRulesMono = selectedVersionId == null
                    ? Mono.just(List.of())
                    : evaluationModelQueryService.getGroupRules(selectedVersionId).collectList();
            Mono<List<AgentOpsAlertsWorkspaceResponse.EscalationChainDto>> chainsMono =
                    loadChains(projectId, selectedVersionId);
            Mono<List<AgentOpsAlertsWorkspaceResponse.RecentAlertDto>> alertsMono =
                    loadRecentAlerts(projectId, agentName, alertSeverity, alertStatus, 30);

            return Mono.zip(metricRulesMono, groupRulesMono, signalRulesMono, metadataMono, chainsMono, alertsMono)
                    .map(tuple -> {
                        List<EvaluationModelRuleResponse> metricRules = tuple.getT1();
                        List<EvaluationModelGroupRuleResponse> groupRules = tuple.getT2();
                        List<AgentOpsSignalQualityRule> signalRules = tuple.getT3();
                        List<AgentOpsAlertRuleMetadata> metadata = tuple.getT4();
                        List<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> chains = tuple.getT5();
                        List<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> alerts = tuple.getT6();

                        UUID defaultChainId = chains.stream()
                                .filter(AgentOpsAlertsWorkspaceResponse.EscalationChainDto::primary)
                                .findFirst()
                                .map(AgentOpsAlertsWorkspaceResponse.EscalationChainDto::id)
                                .orElse(chains.isEmpty() ? null : chains.get(0).id());
                        List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> allRules =
                                buildRuleRows(metricRules, groupRules, signalRules, metadata, defaultChainId);
                        List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> filteredRules = filterRules(
                                allRules, query, sourceType, ruleSeverity, ruleStatus, activeOnly
                        );
                        List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> page = filteredRules.stream()
                                .skip(normalizedOffset)
                                .limit(normalizedLimit)
                                .toList();

                        return AgentOpsAlertsWorkspaceResponse.builder()
                                .projectId(projectId)
                                .selectedModelVersionId(selectedVersionId)
                                .ruleSets(ruleSets(models, selectedVersionId))
                                .rules(page)
                                .escalationChains(chains)
                                .recentAlerts(alerts)
                                .summary(summary(allRules, chains, alerts))
                                .severities(facets(allRules, AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::severity))
                                .statuses(facets(allRules, AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::status))
                                .sourceTypes(facets(allRules, AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::sourceType))
                                .pageMeta(AgentOpsAlertsWorkspaceResponse.PageMetaDto.builder()
                                        .offset(normalizedOffset)
                                        .limit(normalizedLimit)
                                        .total(filteredRules.size())
                                        .hasMore(normalizedOffset + normalizedLimit < filteredRules.size())
                                        .build())
                                .build();
                    });
        });
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> createRule(AgentOpsAlertRuleUpsertRequest request) {
        return actorResolver.resolve(request == null ? null : request.actor())
                .flatMap(actor -> {
                    AgentOpsAlertRuleUpsertRequest actorRequest = withActor(request, actor);
                    AgentOpsAlertRuleMetadata metadata = new AgentOpsAlertRuleMetadata();
                    return saveMetadata(metadata, actorRequest)
                            .flatMap(saved -> auditService.record(
                                            actorRequest.projectId(),
                                            "agentops_alert_rule_metadata",
                                            saved.getId(),
                                            "created",
                                            actor,
                                            Map.of("sourceType", saved.getSourceType())
                                    )
                                    .thenReturn(toCustomRule(saved, saved.getEscalationChainId())));
                });
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> updateRule(UUID ruleId, AgentOpsAlertRuleUpsertRequest request) {
        if (actorResolver != null) {
            return actorResolver.resolve(request == null ? null : request.actor())
                    .flatMap(actor -> {
                        AgentOpsAlertRuleUpsertRequest actorRequest = withActor(request, actor);
                        return metadataRepository.findById(ruleId)
                                .switchIfEmpty(findMetadataBySource(actorRequest)
                                        .switchIfEmpty(Mono.error(new IllegalArgumentException("РњРµС‚Р°РґР°РЅРЅС‹Рµ РїСЂР°РІРёР»Р° Р°Р»РµСЂС‚Р° РЅРµ РЅР°Р№РґРµРЅС‹"))))
                                .flatMap(metadata -> saveMetadata(metadata, actorRequest))
                                .flatMap(saved -> auditService.record(
                                                actorRequest.projectId(),
                                                "agentops_alert_rule_metadata",
                                                saved.getId(),
                                                "updated",
                                                actor,
                                                Map.of("sourceType", saved.getSourceType())
                                        )
                                        .thenReturn(toCustomRule(saved, saved.getEscalationChainId())));
                    });
        }
        return metadataRepository.findById(ruleId)
                .switchIfEmpty(findMetadataBySource(request)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Метаданные правила алерта не найдены"))))
                .flatMap(metadata -> saveMetadata(metadata, request))
                .flatMap(saved -> auditService.record(
                                request.projectId(),
                                "agentops_alert_rule_metadata",
                                saved.getId(),
                                "updated",
                                request.actor(),
                                Map.of("sourceType", saved.getSourceType())
                        )
                        .thenReturn(toCustomRule(saved, saved.getEscalationChainId())));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> updateRuleEnabled(
            UUID ruleId,
            AgentOpsAlertRuleEnabledRequest request
    ) {
        if (actorResolver != null) {
            return actorResolver.resolve(request == null ? null : request.actor())
                    .flatMap(actor -> updateRuleEnabledResolved(ruleId, withActor(request, actor), actor));
        }
        Mono<AgentOpsAlertRuleMetadata> metadataMono = metadataRepository.findById(ruleId)
                .switchIfEmpty(findMetadataBySource(request)
                        .switchIfEmpty(Mono.defer(() -> {
                            AgentOpsAlertRuleMetadata created = new AgentOpsAlertRuleMetadata();
                            created.setProjectId(request.projectId());
                            created.setSourceType(normalizeSourceType(request.sourceType()));
                            created.setSourceRuleId(request.sourceRuleId() == null ? ruleId : request.sourceRuleId());
                            created.setSourceCode(blankToNull(request.sourceCode()));
                            created.setDisplayName(defaultString(request.displayName(), "Правило алерта"));
                            created.setSeverity("warning");
                            created.setEscalationDelayMinutes(30);
                            created.setNotificationChannels(jsonService.toJson(List.of()));
                            created.setActionCodes(jsonService.toJson(List.of()));
                            created.setCreatedBy(request.actor());
                            created.setCreatedAt(now());
                            return Mono.just(created);
                        })));

        return metadataMono
                .flatMap(metadata -> {
                    metadata.setActive(request.active());
                    metadata.setUpdatedBy(request.actor());
                    metadata.setUpdatedAt(now());
                    return metadataRepository.save(metadata);
                })
                .flatMap(saved -> auditService.record(
                                request.projectId(),
                                "agentops_alert_rule_metadata",
                                saved.getId(),
                                request.active() ? "enabled" : "disabled",
                                request.actor(),
                                Map.of("sourceType", saved.getSourceType())
                        )
                        .thenReturn(toCustomRule(saved, saved.getEscalationChainId())));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> updateRuleEnabledResolved(
            UUID ruleId,
            AgentOpsAlertRuleEnabledRequest request,
            String actor
    ) {
        Mono<AgentOpsAlertRuleMetadata> metadataMono = metadataRepository.findById(ruleId)
                .switchIfEmpty(findMetadataBySource(request)
                        .switchIfEmpty(Mono.defer(() -> {
                            AgentOpsAlertRuleMetadata created = new AgentOpsAlertRuleMetadata();
                            created.setProjectId(request.projectId());
                            created.setSourceType(normalizeSourceType(request.sourceType()));
                            created.setSourceRuleId(request.sourceRuleId() == null ? ruleId : request.sourceRuleId());
                            created.setSourceCode(blankToNull(request.sourceCode()));
                            created.setDisplayName(defaultString(request.displayName(), "РџСЂР°РІРёР»Рѕ Р°Р»РµСЂС‚Р°"));
                            created.setSeverity("warning");
                            created.setEscalationDelayMinutes(30);
                            created.setNotificationChannels(jsonService.toJson(List.of()));
                            created.setActionCodes(jsonService.toJson(List.of()));
                            created.setCreatedBy(actor);
                            created.setCreatedAt(now());
                            return Mono.just(created);
                        })));

        return metadataMono
                .flatMap(metadata -> {
                    metadata.setActive(request.active());
                    metadata.setUpdatedBy(actor);
                    metadata.setUpdatedAt(now());
                    return metadataRepository.save(metadata);
                })
                .flatMap(saved -> auditService.record(
                                request.projectId(),
                                "agentops_alert_rule_metadata",
                                saved.getId(),
                                request.active() ? "enabled" : "disabled",
                                actor,
                                Map.of("sourceType", saved.getSourceType())
                        )
                        .thenReturn(toCustomRule(saved, saved.getEscalationChainId())));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> acknowledgeAlert(UUID alertId, AgentOpsAlertActionRequest request) {
        return updateAlertStatus(alertId, request, "ACKNOWLEDGED", "acknowledged");
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> resolveAlert(UUID alertId, AgentOpsAlertActionRequest request) {
        return updateAlertStatus(alertId, request, "RESOLVED", "resolved");
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> assignAlert(UUID alertId, AgentOpsAlertActionRequest request) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        String assignee = blankToNull(safeRequest.assignee());
        if (assignee == null) {
            return Mono.error(new IllegalArgumentException("Исполнитель алерта обязателен"));
        }
        return alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Алерт не найден")))
                .flatMap(alert -> {
                    alert.setAssignedTo(assignee);
                    alert.setUpdatedAt(now());
                    return alertRepository.save(alert);
                })
                .flatMap(saved -> recordAlertAction(
                        saved,
                        safeRequest,
                        "assigned",
                        mapOfNonNull("assignedTo", assignee)
                ));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> snoozeAlert(UUID alertId, AgentOpsAlertActionRequest request) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        OffsetDateTime snoozeUntil = safeRequest.snoozeUntil();
        if (snoozeUntil == null) {
            return Mono.error(new IllegalArgumentException("Время отложенной эскалации обязательно"));
        }
        OffsetDateTime timestamp = now();
        if (!snoozeUntil.isAfter(timestamp)) {
            return Mono.error(new IllegalArgumentException("Время отложенной эскалации должно быть в будущем"));
        }
        return alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Алерт не найден")))
                .flatMap(alert -> {
                    alert.setSnoozedUntil(snoozeUntil);
                    if (alert.getNextEscalationAt() == null || alert.getNextEscalationAt().isBefore(snoozeUntil)) {
                        alert.setNextEscalationAt(snoozeUntil);
                    }
                    alert.setUpdatedAt(timestamp);
                    return alertRepository.save(alert);
                })
                .flatMap(saved -> recordAlertAction(
                        saved,
                        safeRequest,
                        "snoozed",
                        mapOfNonNull("snoozedUntil", snoozeUntil.toString())
                ));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> commentAlert(UUID alertId, AgentOpsAlertActionRequest request) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        String comment = blankToNull(safeRequest.comment());
        if (comment == null) {
            return Mono.error(new IllegalArgumentException("Комментарий алерта обязателен"));
        }
        return alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Алерт не найден")))
                .flatMap(alert -> {
                    alert.setUpdatedAt(now());
                    return alertRepository.save(alert);
                })
                .flatMap(saved -> recordAlertAction(
                        saved,
                        safeRequest,
                        "commented",
                        mapOfNonNull("commented", true)
                ));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> createChain(
            AgentOpsEscalationChainUpsertRequest request
    ) {
        if (actorResolver != null) {
            return actorResolver.resolve(request == null ? null : request.actor())
                    .flatMap(actor -> createChainResolved(withActor(request, actor), actor));
        }
        return Mono.defer(() -> {
                    validateChainRequest(request, true);
                    String code = normalizeCode(request.code());
                    return chainRepository.findByCode(code)
                            .flatMap(existing -> Mono.<AgentOpsEscalationChain>error(new IllegalArgumentException("Код эскалационной цепочки уже существует: " + code)))
                            .switchIfEmpty(Mono.defer(() -> {
                                OffsetDateTime timestamp = now();
                                AgentOpsEscalationChain chain = AgentOpsEscalationChain.builder()
                                        .code(code)
                                        .createdBy(request.actor())
                                        .createdAt(timestamp)
                                        .build();
                                return saveChain(chain, request, true);
                            }));
                })
                .flatMap(saved -> afterChainSaved(saved, request, "created"));
    }

    public Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> updateChain(
            UUID chainId,
            AgentOpsEscalationChainUpsertRequest request
    ) {
        if (actorResolver != null) {
            return actorResolver.resolve(request == null ? null : request.actor())
                    .flatMap(actor -> updateChainResolved(chainId, withActor(request, actor)));
        }
        return Mono.defer(() -> {
                    validateChainRequest(request, false);
                    return chainRepository.findById(chainId)
                            .switchIfEmpty(Mono.error(new IllegalArgumentException("Эскалационная цепочка не найдена")))
                            .flatMap(chain -> {
                                String requestedCode = normalizeCode(request.code());
                                Mono<Void> codeAvailable = requestedCode == null || requestedCode.equals(chain.getCode())
                                        ? Mono.empty()
                                        : chainRepository.findByCode(requestedCode)
                                        .flatMap(existing -> existing.getId().equals(chain.getId())
                                                ? Mono.<Void>empty()
                                                : Mono.error(new IllegalArgumentException("Код эскалационной цепочки уже существует: " + requestedCode)))
                                        .then();
                                return codeAvailable.then(saveChain(chain, request, false));
                            });
                })
                .flatMap(saved -> afterChainSaved(saved, request, "updated"));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> createChainResolved(
            AgentOpsEscalationChainUpsertRequest request,
            String actor
    ) {
        return Mono.defer(() -> {
                    validateChainRequest(request, true);
                    String code = normalizeCode(request.code());
                    return chainRepository.findByCode(code)
                            .flatMap(existing -> Mono.<AgentOpsEscalationChain>error(new IllegalArgumentException("РљРѕРґ СЌСЃРєР°Р»Р°С†РёРѕРЅРЅРѕР№ С†РµРїРѕС‡РєРё СѓР¶Рµ СЃСѓС‰РµСЃС‚РІСѓРµС‚: " + code)))
                            .switchIfEmpty(Mono.defer(() -> {
                                OffsetDateTime timestamp = now();
                                AgentOpsEscalationChain chain = AgentOpsEscalationChain.builder()
                                        .code(code)
                                        .createdBy(actor)
                                        .createdAt(timestamp)
                                        .build();
                                return saveChain(chain, request, true);
                            }));
                })
                .flatMap(saved -> afterChainSaved(saved, request, "created"));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> updateChainResolved(
            UUID chainId,
            AgentOpsEscalationChainUpsertRequest request
    ) {
        return Mono.defer(() -> {
                    validateChainRequest(request, false);
                    return chainRepository.findById(chainId)
                            .switchIfEmpty(Mono.error(new IllegalArgumentException("Р­СЃРєР°Р»Р°С†РёРѕРЅРЅР°СЏ С†РµРїРѕС‡РєР° РЅРµ РЅР°Р№РґРµРЅР°")))
                            .flatMap(chain -> {
                                String requestedCode = normalizeCode(request.code());
                                Mono<Void> codeAvailable = requestedCode == null || requestedCode.equals(chain.getCode())
                                        ? Mono.empty()
                                        : chainRepository.findByCode(requestedCode)
                                        .flatMap(existing -> existing.getId().equals(chain.getId())
                                                ? Mono.<Void>empty()
                                                : Mono.error(new IllegalArgumentException("РљРѕРґ СЌСЃРєР°Р»Р°С†РёРѕРЅРЅРѕР№ С†РµРїРѕС‡РєРё СѓР¶Рµ СЃСѓС‰РµСЃС‚РІСѓРµС‚: " + requestedCode)))
                                        .then();
                                return codeAvailable.then(saveChain(chain, request, false));
                            });
                })
                .flatMap(saved -> afterChainSaved(saved, request, "updated"));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> updateAlertStatus(
            UUID alertId,
            AgentOpsAlertActionRequest request,
            String status,
            String actionType
    ) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        if (actorResolver != null) {
            return actorResolver.resolve(safeRequest.actor())
                    .flatMap(actor -> updateAlertStatusResolved(alertId, withActor(safeRequest, actor), status, actionType, actor));
        }
        return alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Алерт не найден")))
                .flatMap(alert -> {
                    OffsetDateTime timestamp = now();
                    alert.setStatus(status);
                    alert.setUpdatedAt(timestamp);
                    if ("ACKNOWLEDGED".equals(status)) {
                        alert.setAcknowledgedAt(timestamp);
                        alert.setAcknowledgedBy(safeRequest.actor());
                    }
                    if ("RESOLVED".equals(status)) {
                        alert.setResolvedAt(timestamp);
                        alert.setResolvedBy(safeRequest.actor());
                        alert.setEscalationCompleted(true);
                        alert.setNextEscalationAt(null);
                    }
                    if ("ACKNOWLEDGED".equals(status) && safeRequest.assignee() != null) {
                        alert.setAssignedTo(blankToNull(safeRequest.assignee()));
                    }
                    alert.setSnoozedUntil(null);
                    return alertRepository.save(alert);
                })
                .flatMap(saved -> recordAlertAction(
                        saved,
                        safeRequest,
                        actionType,
                        mapOfNonNull("status", status, "assignedTo", saved.getAssignedTo())
                ));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> updateAlertStatusResolved(
            UUID alertId,
            AgentOpsAlertActionRequest safeRequest,
            String status,
            String actionType,
            String actor
    ) {
        return alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("РђР»РµСЂС‚ РЅРµ РЅР°Р№РґРµРЅ")))
                .flatMap(alert -> {
                    OffsetDateTime timestamp = now();
                    alert.setStatus(status);
                    alert.setUpdatedAt(timestamp);
                    if ("ACKNOWLEDGED".equals(status)) {
                        alert.setAcknowledgedAt(timestamp);
                        alert.setAcknowledgedBy(actor);
                    }
                    if ("RESOLVED".equals(status)) {
                        alert.setResolvedAt(timestamp);
                        alert.setResolvedBy(actor);
                        alert.setEscalationCompleted(true);
                        alert.setNextEscalationAt(null);
                    }
                    if ("ACKNOWLEDGED".equals(status) && safeRequest.assignee() != null) {
                        alert.setAssignedTo(blankToNull(safeRequest.assignee()));
                    }
                    alert.setSnoozedUntil(null);
                    return alertRepository.save(alert);
                })
                .flatMap(saved -> recordAlertAction(
                        saved,
                        safeRequest,
                        actionType,
                        mapOfNonNull("status", status, "assignedTo", saved.getAssignedTo())
                ));
    }

    private Mono<AgentOpsEscalationChain> saveChain(
            AgentOpsEscalationChain chain,
            AgentOpsEscalationChainUpsertRequest request,
            boolean isNew
    ) {
        OffsetDateTime timestamp = now();
        String requestedCode = normalizeCode(request.code());
        if (requestedCode != null) {
            chain.setCode(requestedCode);
        }
        chain.setName(defaultString(request.name(), chain.getName()));
        chain.setDescription(blankToNull(request.description()));
        chain.setProjectId(request.projectId());
        chain.setModelVersionId(request.modelVersionId());
        chain.setOwnerTeam(blankToNull(request.ownerTeam()));
        chain.setPrimaryChannel(blankToNull(request.primaryChannel()));
        boolean requestedPrimary = request.primary() == null ? !isNew && chain.isPrimary() : request.primary();
        chain.setPrimary(requestedPrimary);
        chain.setActive(request.active() == null ? isNew || chain.isActive() : request.active());
        chain.setUpdatedBy(request.actor());
        chain.setUpdatedAt(timestamp);

        Mono<Void> primaryPreparation = chain.isPrimary()
                ? (isNew
                ? chainRepository.clearPrimaryForScope(chain.getProjectId(), chain.getModelVersionId())
                : chainRepository.clearPrimaryExceptForScope(chain.getId(), chain.getProjectId(), chain.getModelVersionId()))
                : Mono.empty();
        return primaryPreparation.then(chainRepository.save(chain));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> afterChainSaved(
            AgentOpsEscalationChain saved,
            AgentOpsEscalationChainUpsertRequest request,
            String auditAction
    ) {
        return saveRequestedSteps(saved.getId(), request.steps())
                .then(auditService.record(
                        saved.getProjectId(),
                        "agentops_escalation_chain",
                        saved.getId(),
                        auditAction,
                        request.actor(),
                        Map.of("code", saved.getCode())
                ))
                .then(Mono.defer(() -> loadChain(saved)));
    }

    private Mono<List<AgentOpsAlertsWorkspaceResponse.EscalationChainDto>> loadChains(
            UUID projectId,
            UUID modelVersionId
    ) {
        return chainRepository.findActiveForScope(projectId, modelVersionId)
                .collectList()
                .flatMap(chains -> {
                    if (chains.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    UUID[] chainIds = chains.stream().map(AgentOpsEscalationChain::getId).toArray(UUID[]::new);
                    return stepRepository.findByChainIds(chainIds)
                            .collectList()
                            .map(steps -> mapChains(chains, steps));
                });
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> loadChain(AgentOpsEscalationChain chain) {
        return stepRepository.findByChainIdOrderBySortOrderAscStepNumberAsc(chain.getId())
                .collectList()
                .map(steps -> mapChain(chain, steps));
    }

    private Mono<List<AgentOpsAlertsWorkspaceResponse.RecentAlertDto>> loadRecentAlerts(
            UUID projectId,
            String agentName,
            String severity,
            String status,
            int limit
    ) {
        return alertRepository.findRecent(
                        blankToNull(agentName),
                        lowerOrNull(severity),
                        lowerOrNull(status),
                        projectId,
                        Math.max(limit, 1)
                )
                .collectList()
                .flatMap(alerts -> {
                    if (alerts.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    UUID[] alertIds = alerts.stream().map(AgentAlert::getId).toArray(UUID[]::new);
                    Mono<List<AlertNotification>> notificationsMono = notificationRepository.findByAlertIds(alertIds).collectList();
                    Mono<List<AgentOpsAlertEventAction>> actionsMono = actionRepository.findByAlertIds(alertIds).collectList();
                    return Mono.zip(notificationsMono, actionsMono)
                            .map(tuple -> mapAlerts(alerts, tuple.getT1(), tuple.getT2()));
                });
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> loadRecentAlert(AgentAlert alert) {
        Mono<List<AlertNotification>> notificationsMono = notificationRepository.findByAlertIdOrderBySentAtDesc(alert.getId()).collectList();
        Mono<List<AgentOpsAlertEventAction>> actionsMono = actionRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId()).collectList();
        return Mono.zip(notificationsMono, actionsMono)
                .map(tuple -> mapAlert(alert, tuple.getT1(), tuple.getT2()));
    }

    private Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> recordAlertAction(
            AgentAlert alert,
            AgentOpsAlertActionRequest request,
            String actionType,
            Map<String, Object> details
    ) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        Map<String, Object> safeDetails = details == null ? Map.of() : details;
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> actionRepository.save(AgentOpsAlertEventAction.builder()
                                .alertId(alert.getId())
                                .actionType(actionType)
                                .actionStatus("completed")
                                .actor(actor)
                                .comment(blankToNull(safeRequest.comment()))
                                .details(jsonService.toJson(safeDetails))
                                .createdAt(now())
                                .build())
                        .then(auditService.record(
                                safeRequest.projectId() == null ? alert.getProjectId() : safeRequest.projectId(),
                                "agent_alert",
                                alert.getId(),
                                actionType,
                                actor,
                                safeDetails
                        ))
                        .then(loadRecentAlert(alert)));
    }

    private Mono<Void> saveRequestedSteps(
            UUID chainId,
            List<AgentOpsEscalationChainUpsertRequest.EscalationStepRequest> requests
    ) {
        if (requests == null) {
            return Mono.empty();
        }
        return Flux.fromIterable(requests)
                .flatMap(request -> {
                    Mono<AgentOpsEscalationStep> existingMono = request.id() == null
                            ? Mono.just(new AgentOpsEscalationStep())
                            : stepRepository.findById(request.id()).defaultIfEmpty(new AgentOpsEscalationStep());
                    return existingMono.flatMap(step -> {
                        OffsetDateTime timestamp = now();
                        if (step.getCreatedAt() == null) {
                            step.setCreatedAt(timestamp);
                        }
                        step.setChainId(chainId);
                        step.setStepNumber(request.stepNumber());
                        step.setTitle(request.title().trim());
                        step.setTargetType(request.targetType().trim());
                        step.setTarget(blankToNull(request.target()));
                        step.setWaitMinutes(request.waitMinutes() == null ? 0 : Math.max(request.waitMinutes(), 0));
                        step.setActionType(request.actionType().trim());
                        step.setTerminal(Boolean.TRUE.equals(request.terminal()));
                        step.setSortOrder(request.sortOrder());
                        step.setUpdatedAt(timestamp);
                        return stepRepository.save(step);
                    });
                })
                .then();
    }

    private Mono<AgentOpsAlertRuleMetadata> saveMetadata(
            AgentOpsAlertRuleMetadata metadata,
            AgentOpsAlertRuleUpsertRequest request
    ) {
        return Mono.defer(() -> {
            validateRuleRequest(request);
            OffsetDateTime timestamp = now();
            boolean isNew = metadata.getId() == null;
            if (isNew) {
                metadata.setCreatedAt(timestamp);
                metadata.setCreatedBy(request.actor());
            }
            metadata.setProjectId(request.projectId());
            metadata.setSourceType(normalizeSourceType(request.sourceType()));
            metadata.setSourceRuleId(request.sourceRuleId());
            metadata.setSourceCode(blankToNull(request.sourceCode()));
            metadata.setDisplayName(defaultString(request.displayName(), "Правило алерта"));
            metadata.setDescription(blankToNull(request.description()));
            metadata.setConditionLabel(blankToNull(request.conditionLabel()));
            metadata.setSeverity(normalizeSeverity(request.severity(), "warning"));
            metadata.setRoutingTarget(blankToNull(request.routingTarget()));
            metadata.setConfirmationRequired(Boolean.TRUE.equals(request.confirmationRequired()));
            metadata.setEscalationDelayMinutes(request.escalationDelayMinutes() == null ? 30 : request.escalationDelayMinutes());
            metadata.setEscalationChainId(request.escalationChainId());
            metadata.setOwnerTeam(blankToNull(request.ownerTeam()));
            metadata.setNotificationChannels(jsonService.toJson(nonBlankList(request.notificationChannels())));
            metadata.setActionCodes(jsonService.toJson(nonBlankList(request.actionCodes())));
            metadata.setActive(request.active() == null || request.active());
            metadata.setUpdatedBy(request.actor());
            metadata.setUpdatedAt(timestamp);
            return metadataRepository.save(metadata);
        });
    }

    private void validateRuleRequest(AgentOpsAlertRuleUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Запрос правила алерта обязателен");
        }
        if (request.displayName() == null || request.displayName().isBlank()) {
            throw new IllegalArgumentException("Название правила алерта обязательно");
        }
        if (request.sourceRuleId() == null && (request.sourceCode() == null || request.sourceCode().isBlank())) {
            throw new IllegalArgumentException("Код правила алерта или идентификатор исходного правила обязателен");
        }
        if (request.escalationDelayMinutes() != null && request.escalationDelayMinutes() < 0) {
            throw new IllegalArgumentException("Задержка эскалации не может быть отрицательной");
        }
        String severity = normalizeSeverity(request.severity(), "warning");
        if ("critical".equals(severity)
                && request.escalationChainId() == null
                && (request.routingTarget() == null || request.routingTarget().isBlank())
                && (request.ownerTeam() == null || request.ownerTeam().isBlank())
                && !hasNonBlankValue(request.notificationChannels())) {
            throw new IllegalArgumentException("Для критического правила нужен маршрут, команда-владелец, канал уведомлений или эскалационная цепочка");
        }
    }

    private void validateChainRequest(AgentOpsEscalationChainUpsertRequest request, boolean create) {
        if (request == null) {
            throw new IllegalArgumentException("Запрос эскалационной цепочки обязателен");
        }
        if (create && normalizeCode(request.code()) == null) {
            throw new IllegalArgumentException("Код эскалационной цепочки обязателен");
        }
        if (create && (request.name() == null || request.name().isBlank())) {
            throw new IllegalArgumentException("Название эскалационной цепочки обязательно");
        }
        if (request.steps() == null) {
            return;
        }
        Set<Integer> stepNumbers = new LinkedHashSet<>();
        for (AgentOpsEscalationChainUpsertRequest.EscalationStepRequest step : request.steps()) {
            if (step.stepNumber() <= 0) {
                throw new IllegalArgumentException("Номер шага эскалации должен быть положительным");
            }
            if (!stepNumbers.add(step.stepNumber())) {
                throw new IllegalArgumentException("Номера шагов эскалации должны быть уникальными");
            }
            if (step.title() == null || step.title().isBlank()) {
                throw new IllegalArgumentException("Название шага эскалации обязательно");
            }
            if (step.targetType() == null || step.targetType().isBlank()) {
                throw new IllegalArgumentException("Тип получателя шага эскалации обязателен");
            }
            if (step.actionType() == null || step.actionType().isBlank()) {
                throw new IllegalArgumentException("Действие шага эскалации обязательно");
            }
            if (step.waitMinutes() != null && step.waitMinutes() < 0) {
                throw new IllegalArgumentException("Задержка шага эскалации не может быть отрицательной");
            }
        }
    }

    private Mono<AgentOpsAlertRuleMetadata> findMetadataBySource(AgentOpsAlertRuleUpsertRequest request) {
        String sourceType = normalizeSourceType(request.sourceType());
        if (request.sourceRuleId() != null) {
            return metadataRepository.findBySourceTypeAndSourceRuleId(sourceType, request.sourceRuleId());
        }
        if (request.sourceCode() != null && !request.sourceCode().isBlank()) {
            return metadataRepository.findBySourceTypeAndSourceCode(sourceType, request.sourceCode().trim());
        }
        return Mono.empty();
    }

    private Mono<AgentOpsAlertRuleMetadata> findMetadataBySource(AgentOpsAlertRuleEnabledRequest request) {
        String sourceType = normalizeSourceType(request.sourceType());
        UUID sourceRuleId = request.sourceRuleId();
        if (sourceRuleId != null) {
            return metadataRepository.findBySourceTypeAndSourceRuleId(sourceType, sourceRuleId);
        }
        if (request.sourceCode() != null && !request.sourceCode().isBlank()) {
            return metadataRepository.findBySourceTypeAndSourceCode(sourceType, request.sourceCode().trim());
        }
        return Mono.empty();
    }

    private List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> buildRuleRows(
            List<EvaluationModelRuleResponse> metricRules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            List<AgentOpsSignalQualityRule> signalRules,
            List<AgentOpsAlertRuleMetadata> metadata,
            UUID defaultChainId
    ) {
        Map<String, AgentOpsAlertRuleMetadata> metadataBySource = metadataBySource(metadata);
        Set<UUID> usedMetadataIds = new LinkedHashSet<>();
        List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> rows = new ArrayList<>();

        metricRules.stream()
                .map(rule -> {
                    AgentOpsAlertRuleMetadata meta = metadataBySource.get(sourceKey(SOURCE_METRIC_RULE, rule.id(), rule.metricCode()));
                    if (meta != null) {
                        usedMetadataIds.add(meta.getId());
                    }
                    return toMetricRule(rule, meta, defaultChainId);
                })
                .forEach(rows::add);
        groupRules.stream()
                .map(rule -> {
                    AgentOpsAlertRuleMetadata meta = metadataBySource.get(sourceKey(SOURCE_GROUP_RULE, rule.id(), rule.groupCode()));
                    if (meta != null) {
                        usedMetadataIds.add(meta.getId());
                    }
                    return toGroupRule(rule, meta, defaultChainId);
                })
                .forEach(rows::add);
        signalRules.stream()
                .map(rule -> {
                    AgentOpsAlertRuleMetadata meta = metadataBySource.get(sourceKey(SOURCE_SIGNAL_QUALITY_RULE, rule.getId(), rule.getCode()));
                    if (meta != null) {
                        usedMetadataIds.add(meta.getId());
                    }
                    return toSignalRule(rule, meta, defaultChainId);
                })
                .forEach(rows::add);
        metadata.stream()
                .filter(meta -> !usedMetadataIds.contains(meta.getId()))
                .filter(meta -> SOURCE_CUSTOM.equals(normalizeSourceType(meta.getSourceType()))
                        || meta.getSourceRuleId() == null)
                .map(meta -> toCustomRule(meta, meta.getEscalationChainId() == null ? defaultChainId : meta.getEscalationChainId()))
                .forEach(rows::add);

        return rows.stream()
                .sorted(Comparator.comparingInt(AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::sortOrder)
                        .thenComparing(AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::displayName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto toMetricRule(
            EvaluationModelRuleResponse rule,
            AgentOpsAlertRuleMetadata meta,
            UUID defaultChainId
    ) {
        String route = firstNonBlank(meta == null ? null : meta.getRoutingTarget(), rule.escalationTarget());
        boolean active = meta == null ? rule.included() : meta.isActive();
        return AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto.builder()
                .id(meta == null ? rule.id() : meta.getId())
                .metadataId(meta == null ? null : meta.getId())
                .sourceType(SOURCE_METRIC_RULE)
                .sourceRuleId(rule.id())
                .sourceCode(defaultString(meta == null ? null : meta.getSourceCode(), rule.metricCode()))
                .displayName(defaultString(meta == null ? null : meta.getDisplayName(), defaultString(rule.metricName(), rule.metricCode())))
                .technicalName(rule.metricCode())
                .description(defaultString(meta == null ? null : meta.getDescription(), rule.metricDescription()))
                .conditionLabel(defaultString(meta == null ? null : meta.getConditionLabel(), metricCondition(rule)))
                .severity(normalizeSeverity(meta == null ? null : meta.getSeverity(), rule.severity()))
                .routingTarget(route)
                .ownerTeam(defaultString(meta == null ? null : meta.getOwnerTeam(), rule.escalationTarget()))
                .confirmationRequired(meta == null ? rule.hardGate() : meta.isConfirmationRequired())
                .escalationDelayMinutes(delayMinutes(meta, rule.escalationSlaMinutes()))
                .escalationChainId(meta == null || meta.getEscalationChainId() == null ? defaultChainId : meta.getEscalationChainId())
                .notificationChannels(channels(meta, route))
                .actionCodes(actions(meta, actionFromRule(rule.hardGateAction())))
                .active(active)
                .status(active ? "active" : "paused")
                .weightPercent(rule.weightPercent())
                .sortOrder(rule.sortOrder())
                .updatedAt(meta == null ? null : meta.getUpdatedAt())
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto toGroupRule(
            EvaluationModelGroupRuleResponse rule,
            AgentOpsAlertRuleMetadata meta,
            UUID defaultChainId
    ) {
        String route = firstNonBlank(meta == null ? null : meta.getRoutingTarget(), rule.escalationTarget());
        boolean active = meta == null ? rule.included() : meta.isActive();
        return AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto.builder()
                .id(meta == null ? rule.id() : meta.getId())
                .metadataId(meta == null ? null : meta.getId())
                .sourceType(SOURCE_GROUP_RULE)
                .sourceRuleId(rule.id())
                .sourceCode(defaultString(meta == null ? null : meta.getSourceCode(), rule.groupCode()))
                .displayName(defaultString(meta == null ? null : meta.getDisplayName(), defaultString(rule.groupName(), rule.groupCode())))
                .technicalName(rule.groupCode())
                .description(defaultString(meta == null ? null : meta.getDescription(), rule.groupDescription()))
                .conditionLabel(defaultString(meta == null ? null : meta.getConditionLabel(), groupCondition(rule)))
                .severity(normalizeSeverity(meta == null ? null : meta.getSeverity(), rule.severity()))
                .routingTarget(route)
                .ownerTeam(defaultString(meta == null ? null : meta.getOwnerTeam(), rule.escalationTarget()))
                .confirmationRequired(meta == null ? rule.hardGate() : meta.isConfirmationRequired())
                .escalationDelayMinutes(delayMinutes(meta, rule.escalationSlaMinutes()))
                .escalationChainId(meta == null || meta.getEscalationChainId() == null ? defaultChainId : meta.getEscalationChainId())
                .notificationChannels(channels(meta, route))
                .actionCodes(actions(meta, actionFromRule(rule.hardGateAction())))
                .active(active)
                .status(active ? "active" : "paused")
                .weightPercent(rule.weightPercent())
                .sortOrder(rule.sortOrder())
                .updatedAt(meta == null ? null : meta.getUpdatedAt())
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto toSignalRule(
            AgentOpsSignalQualityRule rule,
            AgentOpsAlertRuleMetadata meta,
            UUID defaultChainId
    ) {
        String route = meta == null ? null : blankToNull(meta.getRoutingTarget());
        boolean active = meta == null ? rule.isEnabled() : meta.isActive();
        return AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto.builder()
                .id(meta == null ? rule.getId() : meta.getId())
                .metadataId(meta == null ? null : meta.getId())
                .sourceType(SOURCE_SIGNAL_QUALITY_RULE)
                .sourceRuleId(rule.getId())
                .sourceCode(defaultString(meta == null ? null : meta.getSourceCode(), rule.getCode()))
                .displayName(defaultString(meta == null ? null : meta.getDisplayName(), defaultString(rule.getName(), rule.getCode())))
                .technicalName(rule.getCode())
                .description(defaultString(meta == null ? null : meta.getDescription(), rule.getDescription()))
                .conditionLabel(defaultString(meta == null ? null : meta.getConditionLabel(), signalCondition(rule)))
                .severity(normalizeSeverity(meta == null ? null : meta.getSeverity(), rule.getSeverity()))
                .routingTarget(route)
                .ownerTeam(meta == null ? null : meta.getOwnerTeam())
                .confirmationRequired(meta != null && meta.isConfirmationRequired())
                .escalationDelayMinutes(delayMinutes(meta, 30))
                .escalationChainId(meta == null || meta.getEscalationChainId() == null ? defaultChainId : meta.getEscalationChainId())
                .notificationChannels(channels(meta, route))
                .actionCodes(actions(meta, actionFromRule(rule.getAction())))
                .active(active)
                .status(active ? "active" : "paused")
                .weightPercent(BigDecimal.ZERO)
                .sortOrder(5000)
                .updatedAt(meta == null ? rule.getUpdatedAt() : meta.getUpdatedAt())
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto toCustomRule(AgentOpsAlertRuleMetadata meta, UUID defaultChainId) {
        String route = blankToNull(meta.getRoutingTarget());
        boolean active = meta.isActive();
        return AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto.builder()
                .id(meta.getId())
                .metadataId(meta.getId())
                .sourceType(normalizeSourceType(meta.getSourceType()))
                .sourceRuleId(meta.getSourceRuleId())
                .sourceCode(meta.getSourceCode())
                .displayName(meta.getDisplayName())
                .technicalName(meta.getSourceCode())
                .description(meta.getDescription())
                .conditionLabel(meta.getConditionLabel())
                .severity(normalizeSeverity(meta.getSeverity(), "warning"))
                .routingTarget(route)
                .ownerTeam(meta.getOwnerTeam())
                .confirmationRequired(meta.isConfirmationRequired())
                .escalationDelayMinutes(meta.getEscalationDelayMinutes())
                .escalationChainId(meta.getEscalationChainId() == null ? defaultChainId : meta.getEscalationChainId())
                .notificationChannels(channels(meta, route))
                .actionCodes(actions(meta, List.of()))
                .active(active)
                .status(active ? "active" : "paused")
                .weightPercent(BigDecimal.ZERO)
                .sortOrder(9000)
                .updatedAt(meta.getUpdatedAt())
                .build();
    }

    private List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> filterRules(
            List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> rules,
            String query,
            String sourceType,
            String severity,
            String status,
            Boolean activeOnly
    ) {
        String normalizedQuery = lowerOrNull(query);
        String normalizedSource = normalizeOptional(sourceType);
        String normalizedSeverity = normalizeOptional(severity);
        String normalizedStatus = normalizeOptional(status);
        return rules.stream()
                .filter(rule -> normalizedQuery == null || contains(rule.displayName(), normalizedQuery)
                        || contains(rule.technicalName(), normalizedQuery)
                        || contains(rule.conditionLabel(), normalizedQuery)
                        || contains(rule.routingTarget(), normalizedQuery))
                .filter(rule -> normalizedSource == null || normalizedSource.equals(rule.sourceType()))
                .filter(rule -> normalizedSeverity == null || normalizedSeverity.equals(rule.severity()))
                .filter(rule -> normalizedStatus == null || normalizedStatus.equals(rule.status()))
                .filter(rule -> !Boolean.TRUE.equals(activeOnly) || rule.active())
                .toList();
    }

    private List<AgentOpsAlertsWorkspaceResponse.RuleSetDto> ruleSets(
            List<EvaluationModelSummaryResponse> models,
            UUID selectedVersionId
    ) {
        return models.stream()
                .map(model -> {
                    UUID versionId = model.publishedVersionId() == null ? model.draftVersionId() : model.publishedVersionId();
                    return AgentOpsAlertsWorkspaceResponse.RuleSetDto.builder()
                            .modelId(model.id())
                            .modelVersionId(versionId)
                            .name(model.name())
                            .status(model.status())
                            .profileCode(model.profileCode())
                            .domainCode(model.domainCode())
                            .selected(versionId != null && versionId.equals(selectedVersionId))
                            .build();
                })
                .filter(ruleSet -> ruleSet.modelVersionId() != null)
                .toList();
    }

    private List<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> mapChains(
            List<AgentOpsEscalationChain> chains,
            List<AgentOpsEscalationStep> steps
    ) {
        Map<UUID, List<AgentOpsEscalationStep>> stepsByChain = steps.stream()
                .collect(Collectors.groupingBy(AgentOpsEscalationStep::getChainId, LinkedHashMap::new, Collectors.toList()));
        return chains.stream()
                .map(chain -> mapChain(chain, stepsByChain.getOrDefault(chain.getId(), List.of())))
                .toList();
    }

    private AgentOpsAlertsWorkspaceResponse.EscalationChainDto mapChain(
            AgentOpsEscalationChain chain,
            List<AgentOpsEscalationStep> steps
    ) {
        return AgentOpsAlertsWorkspaceResponse.EscalationChainDto.builder()
                .id(chain.getId())
                .code(chain.getCode())
                .name(chain.getName())
                .description(chain.getDescription())
                .projectId(chain.getProjectId())
                .modelVersionId(chain.getModelVersionId())
                .ownerTeam(chain.getOwnerTeam())
                .primaryChannel(chain.getPrimaryChannel())
                .primary(chain.isPrimary())
                .active(chain.isActive())
                .steps(steps.stream()
                        .sorted(Comparator.comparingInt(AgentOpsEscalationStep::getSortOrder)
                                .thenComparingInt(AgentOpsEscalationStep::getStepNumber))
                        .map(this::mapStep)
                        .toList())
                .updatedAt(chain.getUpdatedAt())
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.EscalationStepDto mapStep(AgentOpsEscalationStep step) {
        return AgentOpsAlertsWorkspaceResponse.EscalationStepDto.builder()
                .id(step.getId())
                .stepNumber(step.getStepNumber())
                .title(step.getTitle())
                .targetType(step.getTargetType())
                .target(step.getTarget())
                .waitMinutes(step.getWaitMinutes())
                .actionType(step.getActionType())
                .terminal(step.isTerminal())
                .sortOrder(step.getSortOrder())
                .build();
    }

    private List<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> mapAlerts(
            List<AgentAlert> alerts,
            List<AlertNotification> notifications,
            List<AgentOpsAlertEventAction> actions
    ) {
        Map<UUID, List<AlertNotification>> notificationsByAlert = notifications.stream()
                .collect(Collectors.groupingBy(AlertNotification::getAlertId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsAlertEventAction>> actionsByAlert = actions.stream()
                .collect(Collectors.groupingBy(AgentOpsAlertEventAction::getAlertId, LinkedHashMap::new, Collectors.toList()));
        return alerts.stream()
                .map(alert -> mapAlert(
                        alert,
                        notificationsByAlert.getOrDefault(alert.getId(), List.of()),
                        actionsByAlert.getOrDefault(alert.getId(), List.of())
                ))
                .toList();
    }

    private AgentOpsAlertsWorkspaceResponse.RecentAlertDto mapAlert(
            AgentAlert alert,
            List<AlertNotification> notifications,
            List<AgentOpsAlertEventAction> actions
    ) {
        return AgentOpsAlertsWorkspaceResponse.RecentAlertDto.builder()
                .id(alert.getId())
                .alertType(alert.getAlertType())
                .severity(normalizeSeverity(alert.getSeverity(), "warning"))
                .projectId(alert.getProjectId())
                .modelVersionId(alert.getModelVersionId())
                .scorecardId(alert.getScorecardId())
                .runId(alert.getRunId())
                .sourceType(alert.getSourceType())
                .sourceRuleId(alert.getSourceRuleId())
                .sourceCode(alert.getSourceCode())
                .agentId(alert.getAgentId())
                .agentName(alert.getAgentName())
                .title(alert.getTitle())
                .message(alert.getMessage())
                .metricName(alert.getMetricName())
                .metricValue(alert.getMetricValue())
                .thresholdValue(alert.getThresholdValue())
                .status(lowerOrDefault(alert.getStatus(), "active"))
                .routingTarget(alert.getRoutingTarget())
                .ownerTeam(alert.getOwnerTeam())
                .assignedTo(alert.getAssignedTo())
                .escalationChainId(alert.getEscalationChainId())
                .escalationStepNumber(alert.getEscalationStepNumber())
                .nextEscalationAt(alert.getNextEscalationAt())
                .lastEscalatedAt(alert.getLastEscalatedAt())
                .escalationCompleted(alert.isEscalationCompleted())
                .snoozedUntil(alert.getSnoozedUntil())
                .triggeredAt(alert.getTriggeredAt())
                .acknowledgedAt(alert.getAcknowledgedAt())
                .acknowledgedBy(alert.getAcknowledgedBy())
                .resolvedAt(alert.getResolvedAt())
                .resolvedBy(alert.getResolvedBy())
                .notifications(notifications.stream().map(this::mapNotification).toList())
                .actions(actions.stream().map(this::mapAction).toList())
                .details(jsonService.toMap(alert.getDetails()))
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertNotificationDto mapNotification(AlertNotification notification) {
        return AgentOpsAlertsWorkspaceResponse.AlertNotificationDto.builder()
                .id(notification.getId())
                .channel(lowerOrDefault(notification.getChannel(), "websocket"))
                .recipient(notification.getRecipient())
                .status(lowerOrDefault(notification.getStatus(), "sent"))
                .errorMessage(notification.getErrorMessage())
                .sentAt(notification.getSentAt())
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertEventActionDto mapAction(AgentOpsAlertEventAction action) {
        return AgentOpsAlertsWorkspaceResponse.AlertEventActionDto.builder()
                .id(action.getId())
                .actionType(action.getActionType())
                .actionStatus(action.getActionStatus())
                .actor(action.getActor())
                .comment(action.getComment())
                .createdAt(action.getCreatedAt())
                .details(jsonService.toMap(action.getDetails()))
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.WorkspaceSummaryDto summary(
            List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> rules,
            List<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> chains,
            List<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> alerts
    ) {
        int activeRules = (int) rules.stream().filter(AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto::active).count();
        int criticalRules = (int) rules.stream()
                .filter(rule -> "critical".equals(rule.severity()) || "high".equals(rule.severity()))
                .count();
        int activeAlerts = (int) alerts.stream().filter(alert -> "active".equals(alert.status())).count();
        int pendingConfirmation = (int) alerts.stream()
                .filter(alert -> "active".equals(alert.status()) || "acknowledged".equals(alert.status()))
                .filter(alert -> "critical".equals(alert.severity()))
                .count();
        return AgentOpsAlertsWorkspaceResponse.WorkspaceSummaryDto.builder()
                .totalRules(rules.size())
                .activeRules(activeRules)
                .criticalRules(criticalRules)
                .escalationChains(chains.size())
                .activeAlerts(activeAlerts)
                .pendingConfirmation(pendingConfirmation)
                .build();
    }

    private List<AgentOpsAlertsWorkspaceResponse.FacetDto> facets(
            List<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> rules,
            Function<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto, String> extractor
    ) {
        Map<String, Long> counts = rules.stream()
                .map(extractor)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .map(entry -> AgentOpsAlertsWorkspaceResponse.FacetDto.builder()
                        .value(entry.getKey())
                        .label(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private Map<String, AgentOpsAlertRuleMetadata> metadataBySource(List<AgentOpsAlertRuleMetadata> metadata) {
        Map<String, AgentOpsAlertRuleMetadata> result = new LinkedHashMap<>();
        for (AgentOpsAlertRuleMetadata item : metadata) {
            String key = sourceKey(normalizeSourceType(item.getSourceType()), item.getSourceRuleId(), item.getSourceCode());
            if (key == null) {
                continue;
            }
            AgentOpsAlertRuleMetadata existing = result.get(key);
            if (existing == null || existing.getProjectId() == null && item.getProjectId() != null) {
                result.put(key, item);
            }
        }
        return result;
    }

    private UUID selectVersion(List<EvaluationModelSummaryResponse> models, UUID requestedVersionId) {
        if (requestedVersionId != null) {
            return requestedVersionId;
        }
        return models.stream()
                .map(model -> model.publishedVersionId() == null ? model.draftVersionId() : model.publishedVersionId())
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String sourceKey(String sourceType, UUID sourceRuleId, String sourceCode) {
        String normalizedType = normalizeSourceType(sourceType);
        if (normalizedType == null) {
            return null;
        }
        if (sourceRuleId != null) {
            return normalizedType + ":" + sourceRuleId;
        }
        if (sourceCode != null && !sourceCode.isBlank()) {
            return normalizedType + ":" + sourceCode.trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private int delayMinutes(AgentOpsAlertRuleMetadata metadata, Integer fallback) {
        if (metadata != null) {
            return Math.max(metadata.getEscalationDelayMinutes(), 0);
        }
        return fallback == null ? 30 : Math.max(fallback, 0);
    }

    private List<String> channels(AgentOpsAlertRuleMetadata metadata, String route) {
        if (metadata != null) {
            List<String> channels = jsonService.toStringList(metadata.getNotificationChannels());
            if (!channels.isEmpty()) {
                return channels;
            }
        }
        String normalizedRoute = blankToNull(route);
        return normalizedRoute == null ? List.of() : List.of(normalizedRoute);
    }

    private List<String> actions(AgentOpsAlertRuleMetadata metadata, List<String> fallback) {
        if (metadata != null) {
            List<String> actions = jsonService.toStringList(metadata.getActionCodes());
            if (!actions.isEmpty()) {
                return actions;
            }
        }
        return fallback.stream().filter(Objects::nonNull).distinct().toList();
    }

    private List<String> actionFromRule(String action) {
        String normalized = blankToNull(action);
        return normalized == null ? List.of() : List.of(normalized);
    }

    private List<String> nonBlankList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private boolean hasNonBlankValue(List<String> values) {
        return values != null && values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .anyMatch(value -> !value.isBlank());
    }

    private String metricCondition(EvaluationModelRuleResponse rule) {
        if (rule.failThreshold() != null) {
            return defaultString(rule.metricCode(), "Метрика") + ": критический порог " + rule.failThreshold();
        }
        if (rule.warnThreshold() != null) {
            return defaultString(rule.metricCode(), "Метрика") + ": порог предупреждения " + rule.warnThreshold();
        }
        return "Порог правила метрики";
    }

    private String groupCondition(EvaluationModelGroupRuleResponse rule) {
        if (rule.failThreshold() != null) {
            return defaultString(rule.groupCode(), "Группа") + ": критический порог " + rule.failThreshold();
        }
        if (rule.warnThreshold() != null) {
            return defaultString(rule.groupCode(), "Группа") + ": порог предупреждения " + rule.warnThreshold();
        }
        return "Порог оценки группы";
    }

    private String signalCondition(AgentOpsSignalQualityRule rule) {
        String signal = defaultString(rule.getSignalCode(), "signal");
        String condition = defaultString(rule.getConditionType(), "quality_check");
        return signal + " / проверка " + condition;
    }

    private String normalizeSourceType(String value) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            return SOURCE_CUSTOM;
        }
        return switch (normalized) {
            case "metric", "metric-rule" -> SOURCE_METRIC_RULE;
            case "group", "group-rule" -> SOURCE_GROUP_RULE;
            case "signal", "signal-quality", "signal-quality-rule" -> SOURCE_SIGNAL_QUALITY_RULE;
            case "custom" -> SOURCE_CUSTOM;
            default -> normalized.replace('-', '_');
        };
    }

    private String normalizeSeverity(String value, String fallback) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            return normalizeSeverity(fallback, "warning");
        }
        return switch (normalized) {
            case "critical", "fatal", "error" -> "critical";
            case "high" -> "critical";
            case "warning", "warn", "medium" -> "warning";
            case "info", "low" -> "info";
            default -> normalized;
        };
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private String lowerOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String lowerOrDefault(String value, String fallback) {
        String normalized = lowerOrNull(value);
        return normalized == null ? fallback : normalized;
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            String normalized = blankToNull(value);
            if (normalized != null) {
                return normalized;
            }
        }
        return null;
    }

    private String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT).replace(' ', '-').replace('_', '-');
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private AgentOpsAlertActionRequest safeRequest(AgentOpsAlertActionRequest request) {
        return request == null ? AgentOpsAlertActionRequest.builder().build() : request;
    }

    private AgentOpsAlertRuleUpsertRequest withActor(AgentOpsAlertRuleUpsertRequest request, String actor) {
        if (request == null) {
            return null;
        }
        return AgentOpsAlertRuleUpsertRequest.builder()
                .projectId(request.projectId())
                .sourceType(request.sourceType())
                .sourceRuleId(request.sourceRuleId())
                .sourceCode(request.sourceCode())
                .displayName(request.displayName())
                .description(request.description())
                .conditionLabel(request.conditionLabel())
                .severity(request.severity())
                .routingTarget(request.routingTarget())
                .confirmationRequired(request.confirmationRequired())
                .escalationDelayMinutes(request.escalationDelayMinutes())
                .escalationChainId(request.escalationChainId())
                .ownerTeam(request.ownerTeam())
                .notificationChannels(request.notificationChannels())
                .actionCodes(request.actionCodes())
                .active(request.active())
                .actor(actor)
                .build();
    }

    private AgentOpsAlertRuleEnabledRequest withActor(AgentOpsAlertRuleEnabledRequest request, String actor) {
        if (request == null) {
            return null;
        }
        return AgentOpsAlertRuleEnabledRequest.builder()
                .active(request.active())
                .projectId(request.projectId())
                .sourceType(request.sourceType())
                .sourceRuleId(request.sourceRuleId())
                .sourceCode(request.sourceCode())
                .displayName(request.displayName())
                .actor(actor)
                .build();
    }

    private AgentOpsEscalationChainUpsertRequest withActor(AgentOpsEscalationChainUpsertRequest request, String actor) {
        if (request == null) {
            return null;
        }
        return AgentOpsEscalationChainUpsertRequest.builder()
                .projectId(request.projectId())
                .modelVersionId(request.modelVersionId())
                .code(request.code())
                .name(request.name())
                .description(request.description())
                .ownerTeam(request.ownerTeam())
                .primaryChannel(request.primaryChannel())
                .primary(request.primary())
                .active(request.active())
                .steps(request.steps())
                .actor(actor)
                .build();
    }

    private AgentOpsAlertActionRequest withActor(AgentOpsAlertActionRequest request, String actor) {
        AgentOpsAlertActionRequest safeRequest = safeRequest(request);
        return AgentOpsAlertActionRequest.builder()
                .projectId(safeRequest.projectId())
                .actor(actor)
                .comment(safeRequest.comment())
                .assignee(safeRequest.assignee())
                .snoozeUntil(safeRequest.snoozeUntil())
                .build();
    }

    private Map<String, Object> mapOfNonNull(Object... keysAndValues) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (keysAndValues == null) {
            return result;
        }
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) {
            Object key = keysAndValues[i];
            Object value = keysAndValues[i + 1];
            if (key != null && value != null) {
                result.put(String.valueOf(key), value);
            }
        }
        return result;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
