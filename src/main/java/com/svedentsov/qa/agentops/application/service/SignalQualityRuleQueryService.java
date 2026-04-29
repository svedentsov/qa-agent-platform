package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalQualityHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityReferenceResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleListResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleResponse;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRuleGroup;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityCheckRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityProfileRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleGroupRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SignalQualityRuleQueryService {

    private static final int MAX_PAGE_SIZE = 10_000;

    private final AgentOpsSignalQualityRuleRepository ruleRepository;
    private final AgentOpsSignalQualityRuleGroupRepository groupRepository;
    private final AgentOpsSignalQualityProfileRepository profileRepository;
    private final AgentOpsSignalQualityCheckRepository checkRepository;
    private final SignalQualityResponseMapper responseMapper;

    public Mono<SignalQualityRuleListResponse> searchRules(
            String query,
            String domain,
            String severity,
            String action,
            Boolean enabled,
            int offset,
            int limit
    ) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        Mono<List<AgentOpsSignalQualityRule>> rulesMono = ruleRepository.findAllByOrderByCodeAsc().collectList();
        Mono<Map<UUID, AgentOpsSignalQualityRuleGroup>> groupsMono = groupRepository.findAllByOrderBySortOrderAsc()
                .collectMap(AgentOpsSignalQualityRuleGroup::getId, Function.identity());
        return rulesMono.zipWith(groupsMono)
                .map(tuple -> {
                    List<AgentOpsSignalQualityRule> allRules = tuple.getT1();
                    Map<UUID, AgentOpsSignalQualityRuleGroup> groups = tuple.getT2();
                    List<AgentOpsSignalQualityRule> filtered = allRules.stream()
                            .filter(rule -> matchesQuery(rule, query))
                            .filter(rule -> matchesValue(rule.getDomain(), domain))
                            .filter(rule -> matchesValue(rule.getSeverity(), severity))
                            .filter(rule -> matchesValue(rule.getAction(), action))
                            .filter(rule -> enabled == null || rule.isEnabled() == enabled)
                            .sorted(Comparator.comparing(AgentOpsSignalQualityRule::getCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                            .toList();
                    List<SignalQualityRuleResponse> page = filtered.stream()
                            .skip(safeOffset)
                            .limit(safeLimit)
                            .map(rule -> responseMapper.mapRule(rule, groups.get(rule.getGroupId())))
                            .toList();
                    return SignalQualityRuleListResponse.builder()
                            .items(page)
                            .facets(buildFacets(allRules))
                            .pageMeta(SignalQualityRuleListResponse.PageMetaDto.builder()
                                    .offset(safeOffset)
                                    .limit(safeLimit)
                                    .returned(page.size())
                                    .total(filtered.size())
                                    .hasMore(safeOffset + page.size() < filtered.size())
                                    .build())
                            .build();
                });
    }

    public Mono<SignalQualityRuleResponse> getRule(UUID ruleId) {
        return ruleRepository.findById(ruleId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal quality rule not found: " + ruleId)))
                .flatMap(rule -> {
                    Mono<AgentOpsSignalQualityRuleGroup> groupMono = rule.getGroupId() == null
                            ? Mono.empty()
                            : groupRepository.findById(rule.getGroupId());
                    return groupMono
                            .map(group -> responseMapper.mapRule(rule, group))
                            .defaultIfEmpty(responseMapper.mapRule(rule, null));
                });
    }

    public Flux<SignalQualityReferenceResponse.GroupDto> getGroups() {
        return groupRepository.findAllByOrderBySortOrderAsc()
                .map(responseMapper::mapGroup);
    }

    public Flux<SignalQualityReferenceResponse.ProfileDto> getProfiles() {
        return profileRepository.findAllByOrderByCodeAsc()
                .map(responseMapper::mapProfile);
    }

    public Flux<SignalQualityHistoryResponse> getHistory(int limit) {
        return checkRepository.findRecent(Math.max(limit, 1))
                .map(responseMapper::mapHistory);
    }

    private SignalQualityRuleListResponse.FacetsDto buildFacets(List<AgentOpsSignalQualityRule> rules) {
        return SignalQualityRuleListResponse.FacetsDto.builder()
                .domains(facets(rules.stream().map(AgentOpsSignalQualityRule::getDomain).toList()))
                .severities(facets(rules.stream().map(AgentOpsSignalQualityRule::getSeverity).toList()))
                .actions(facets(rules.stream().map(AgentOpsSignalQualityRule::getAction).toList()))
                .enabled(facets(rules.stream().map(rule -> Boolean.toString(rule.isEnabled())).toList()))
                .build();
    }

    private List<SignalQualityRuleListResponse.FacetCountDto> facets(List<String> values) {
        return values.stream()
                .filter(Objects::nonNull)
                .filter(value -> !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey(String::compareToIgnoreCase))
                .map(entry -> SignalQualityRuleListResponse.FacetCountDto.builder()
                        .value(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private boolean matchesQuery(AgentOpsSignalQualityRule rule, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        return contains(rule.getCode(), normalized)
                || contains(rule.getName(), normalized)
                || contains(rule.getDescription(), normalized)
                || contains(rule.getSignalCode(), normalized)
                || contains(rule.getDomain(), normalized);
    }

    private boolean matchesValue(String currentValue, String expectedValue) {
        if (expectedValue == null || expectedValue.isBlank() || "all".equalsIgnoreCase(expectedValue)) {
            return true;
        }
        return currentValue != null && expectedValue.equalsIgnoreCase(currentValue);
    }

    private boolean contains(String value, String normalizedQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }
}
