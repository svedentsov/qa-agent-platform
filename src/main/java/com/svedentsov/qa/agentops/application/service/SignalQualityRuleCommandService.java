package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.SignalQualityRuleEnabledRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalQualityRuleUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRuleGroup;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleGroupRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SignalQualityRuleCommandService {

    private static final Set<String> CONDITION_TYPES = Set.of(
            "must_be_present",
            "gte",
            "lte_signal",
            "matches_model_pricing",
            "conditional_present",
            "equals",
            "must_equal"
    );
    private static final Set<String> SEVERITIES = Set.of("critical", "medium", "low");
    private static final Set<String> ACTIONS = Set.of("block_metric_calculation", "reduce_confidence");

    private final AgentOpsSignalQualityRuleRepository ruleRepository;
    private final AgentOpsSignalQualityRuleGroupRepository groupRepository;
    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;
    private final SignalQualityResponseMapper responseMapper;

    public Mono<SignalQualityRuleResponse> createRule(SignalQualityRuleUpsertRequest request) {
        validate(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureCodeAvailable(code, null)
                        .then(Mono.zip(resolveGroup(request.groupId()), resolveDomainCode(request.domain())))
                        .flatMap(tuple -> {
                            AgentOpsSignalQualityRuleGroup group = tuple.getT1().orElse(null);
                            String domainCode = tuple.getT2();
                            OffsetDateTime now = now();
                            AgentOpsSignalQualityRule rule = applyRequest(
                                    AgentOpsSignalQualityRule.builder()
                                            .id(UUID.randomUUID())
                                            .createdAt(now)
                                            .newEntity(true)
                                            .build(),
                                    request,
                                    code,
                                    domainCode,
                                    now,
                                    actor
                            );
                            return ruleRepository.save(rule)
                                    .flatMap(saved -> auditService.record(
                                                    null,
                                                    "signal_quality_rule",
                                                    saved.getId(),
                                                    "create",
                                                    actor,
                                                    Map.of("code", saved.getCode())
                                            )
                                            .thenReturn(responseMapper.mapRule(saved, group)));
                        }));
    }

    public Mono<SignalQualityRuleResponse> updateRule(UUID ruleId, SignalQualityRuleUpsertRequest request) {
        validate(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureCodeAvailable(code, ruleId)
                        .then(Mono.zip(resolveGroup(request.groupId()), resolveDomainCode(request.domain())))
                        .flatMap(tuple -> {
                            AgentOpsSignalQualityRuleGroup group = tuple.getT1().orElse(null);
                            String domainCode = tuple.getT2();
                            return ruleRepository.findById(ruleId)
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal quality rule not found: " + ruleId)))
                                .flatMap(existing -> {
                                    AgentOpsSignalQualityRule updated = applyRequest(existing, request, code, domainCode, now(), actor);
                                    return ruleRepository.save(updated);
                                })
                                .flatMap(saved -> auditService.record(
                                                null,
                                                "signal_quality_rule",
                                                saved.getId(),
                                                "update",
                                                actor,
                                                Map.of("code", saved.getCode())
                                        )
                                        .thenReturn(responseMapper.mapRule(saved, group)));
                        }));
    }

    public Mono<SignalQualityRuleResponse> updateEnabled(UUID ruleId, SignalQualityRuleEnabledRequest request) {
        if (request == null || request.enabled() == null) {
            return Mono.error(new IllegalArgumentException("enabled is required"));
        }
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ruleRepository.findById(ruleId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal quality rule not found: " + ruleId)))
                        .flatMap(rule -> {
                            rule.setEnabled(request.enabled());
                            rule.setChangedBy(actor);
                            rule.setUpdatedAt(now());
                            return ruleRepository.save(rule);
                        })
                        .flatMap(saved -> resolveGroup(saved.getGroupId())
                                .flatMap(group -> auditService.record(
                                                null,
                                                "signal_quality_rule",
                                                saved.getId(),
                                                "enabled_update",
                                                actor,
                                                Map.of("enabled", request.enabled())
                                        )
                                        .thenReturn(responseMapper.mapRule(saved, group.orElse(null))))));
    }

    private AgentOpsSignalQualityRule applyRequest(
            AgentOpsSignalQualityRule rule,
            SignalQualityRuleUpsertRequest request,
            String code,
            String domainCode,
            OffsetDateTime now,
            String changedBy
    ) {
        rule.setCode(code);
        rule.setName(request.name().trim());
        rule.setDescription(defaultString(request.description(), request.name().trim()));
        rule.setSignalCode(normalizeSignalCode(request.signalCode()));
        rule.setConditionType(normalizeToken(request.conditionType()));
        rule.setConditionConfig(jsonService.toJson(request.conditionConfig() == null ? Map.of() : request.conditionConfig()));
        rule.setSeverity(normalizeToken(request.severity()));
        rule.setAction(normalizeToken(request.action()));
        rule.setDomain(domainCode);
        rule.setGroupId(request.groupId());
        rule.setMetricCodes(jsonService.toJson(request.metricCodes() == null ? List.of() : request.metricCodes()));
        rule.setEnabled(request.enabled() == null || request.enabled());
        rule.setChangedBy(changedBy);
        rule.setUpdatedAt(now);
        return rule;
    }

    private void validate(SignalQualityRuleUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Signal quality rule request is required");
        }
        requireText(request.code(), "code");
        requireText(request.name(), "name");
        requireText(request.signalCode(), "signalCode");
        requireText(request.conditionType(), "conditionType");
        requireText(request.severity(), "severity");
        requireText(request.action(), "action");
        requireText(request.domain(), "domain");
        if (!CONDITION_TYPES.contains(normalizeToken(request.conditionType()))) {
            throw new IllegalArgumentException("Unsupported condition type: " + request.conditionType());
        }
        if (!SEVERITIES.contains(normalizeToken(request.severity()))) {
            throw new IllegalArgumentException("Unsupported severity: " + request.severity());
        }
        if (!ACTIONS.contains(normalizeToken(request.action()))) {
            throw new IllegalArgumentException("Unsupported action: " + request.action());
        }
    }

    private Mono<Void> ensureCodeAvailable(String code, UUID currentRuleId) {
        return ruleRepository.findByCode(code)
                .flatMap(existing -> {
                    if (currentRuleId != null && currentRuleId.equals(existing.getId())) {
                        return Mono.<Void>empty();
                    }
                    return Mono.error(new IllegalArgumentException("Signal quality rule code already exists: " + code));
                })
                .then();
    }

    private Mono<String> resolveDomainCode(String domain) {
        String code = MetricDomainCodes.normalize(domain);
        if (code == null) {
            return Mono.error(new IllegalArgumentException("domain is required"));
        }
        return domainRepository.findByCode(code)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric domain not found: " + code)))
                .thenReturn(code);
    }

    private Mono<Optional<AgentOpsSignalQualityRuleGroup>> resolveGroup(UUID groupId) {
        if (groupId == null) {
            return Mono.just(Optional.empty());
        }
        return groupRepository.findById(groupId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal quality rule group not found: " + groupId)))
                .map(Optional::of);
    }

    private void requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
    }

    private String normalizeCode(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private String normalizeSignalCode(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private String normalizeToken(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
