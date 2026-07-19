package com.svedentsov.qa.orchestration.runtime.proposal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис хранения для предложенных изменений, которые агентская среда не имеет права применять напрямую.
 *
 * <p>Сервис создает очищенное предложение, переводит его в подтвержденное или отклоненное состояние и отдает интерфейсу список ожидающих
 * решений. Он не выполняет само изменение памяти/навыка: это отдельный workflow после явного решения.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentRuntimeUpdateProposalService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AgentRuntimeUpdateProposalRepository repository;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;
    private AgentLearningCandidateService learningCandidateService;
    private AgentLearningProperties learningProperties = new AgentLearningProperties();

    @Autowired(required = false)
    void configureAgentLearning(
            AgentLearningCandidateService learningCandidateService,
            AgentLearningProperties learningProperties
    ) {
        this.learningCandidateService = learningCandidateService;
        this.learningProperties = learningProperties == null ? new AgentLearningProperties() : learningProperties;
    }

    public Mono<AgentRuntimeUpdateProposal> create(AgentRuntimeUpdateProposalRequest request) {
        AgentRuntimeUpdateProposalRequest validatedRequest;
        try {
            validatedRequest = AgentRuntimeUpdateProposalRequest.validated(request);
        } catch (IllegalArgumentException error) {
            return Mono.error(error);
        }

        Instant now = Instant.now();
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(UUID.randomUUID());
        proposal.setProposalType(validatedRequest.proposalType().name());
        proposal.setStatus(AgentRuntimeUpdateProposalStatus.PENDING.name());
        proposal.setTenantId(validatedRequest.isolationEnvelope() == null
                ? null
                : trimToNull(validatedRequest.isolationEnvelope().tenantId()));
        proposal.setProjectId(parseUuid(validatedRequest.isolationEnvelope() == null
                ? null
                : validatedRequest.isolationEnvelope().projectId()));
        proposal.setWorkspaceId(null);
        proposal.setSessionId(firstNonNull(
                validatedRequest.sessionId(),
                validatedRequest.isolationEnvelope() == null ? null : validatedRequest.isolationEnvelope().sessionId()
        ));
        proposal.setSourceExecutionId(validatedRequest.sourceExecutionId());
        proposal.setSourceAgent(trimToNull(validatedRequest.sourceAgent()));
        proposal.setTargetRef(trimToNull(validatedRequest.targetRef()));
        proposal.setSummary(validatedRequest.summary());
        proposal.setRationale(trimToNull(validatedRequest.rationale()));
        proposal.setPayloadJson(toJson(validatedRequest.payload()));
        proposal.setDetailsJson(toJson(validatedRequest.details()));
        proposal.setCreatedAt(now);
        proposal.setUpdatedAt(now);
        return entityTemplate.insert(AgentRuntimeUpdateProposal.class).using(proposal)
                .flatMap(this::createLearningCandidateBestEffort);
    }

    public Mono<AgentRuntimeUpdateProposal> approve(UUID proposalId, String actor, String reason) {
        return decide(proposalId, AgentRuntimeUpdateProposalStatus.APPROVED, actor, reason);
    }

    public Mono<AgentRuntimeUpdateProposal> reject(UUID proposalId, String actor, String reason) {
        return decide(proposalId, AgentRuntimeUpdateProposalStatus.REJECTED, actor, reason);
    }

    public Mono<AgentRuntimeUpdateProposal> get(UUID proposalId) {
        if (proposalId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID предложения"));
        }
        return repository.findById(proposalId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Предложение не найдено: " + proposalId)));
    }

    public Flux<AgentRuntimeUpdateProposal> list(UUID sessionId, AgentRuntimeUpdateProposalStatus status, int limit) {
        AgentRuntimeUpdateProposalStatus effectiveStatus = status == null
                ? AgentRuntimeUpdateProposalStatus.PENDING
                : status;
        int effectiveLimit = Math.max(1, Math.min(limit, 200));
        Flux<AgentRuntimeUpdateProposal> proposals = sessionId == null
                ? repository.findByStatusOrderByCreatedAtDesc(effectiveStatus.name())
                : repository.findBySessionIdAndStatusOrderByCreatedAtDesc(sessionId, effectiveStatus.name());
        return proposals.take(effectiveLimit);
    }

    public boolean isTransientMemoryCandidate(Map<String, Object> payload) {
        AgentRuntimeUpdateProposalPayload safePayload = AgentRuntimeUpdateProposalPayload.from(payload);
        if (safePayload.hasTruthyFlag(List.of(
                "transient",
                "временная",
                "черновик",
                "todo",
                "turnLocal",
                "sessionOnly"
        ))) {
            return true;
        }
        String text = safePayload.textFrom(List.of("summary", "content", "fact", "memory", "note", "text", "value", "rationale"));
        if (text.isBlank()) {
            return false;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        return normalized.contains("todo")
                || normalized.contains("временная")
                || normalized.contains("одноразовая")
                || normalized.contains("черновик")
                || normalized.contains("для этого хода")
                || normalized.contains("текущий ход")
                || normalized.contains("только для сессии")
                || normalized.contains("сессионно")
                || normalized.contains("временно")
                || normalized.contains("только в этом")
                || normalized.contains("задача");
    }

    private Mono<AgentRuntimeUpdateProposal> decide(
            UUID proposalId,
            AgentRuntimeUpdateProposalStatus status,
            String actor,
            String reason
    ) {
        if (proposalId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID предложения"));
        }
        Instant now = Instant.now();
        return repository.findById(proposalId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Предложение не найдено: " + proposalId)))
                .flatMap(proposal -> {
                    if (!AgentRuntimeUpdateProposalStatus.PENDING.name().equals(proposal.getStatus())) {
                        return Mono.error(new IllegalStateException("По предложению уже принято решение: " + proposal.getStatus()));
                    }
                    proposal.setStatus(status.name());
                    proposal.setUpdatedAt(now);
                    proposal.setDecidedAt(now);
                    proposal.setDecidedBy(redactedTrimToNull(actor));
                    proposal.setDecisionReason(redactedTrimToNull(reason));
                    return repository.save(proposal);
                });
    }

    private String toJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(AgentRuntimeUpdateProposalPayload.from(value).toMap());
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать полезную нагрузку предложения", error);
        }
    }

    private Mono<AgentRuntimeUpdateProposal> createLearningCandidateBestEffort(AgentRuntimeUpdateProposal proposal) {
        if (learningCandidateService == null
                || learningProperties == null
                || !learningProperties.isEnabled()
                || !learningProperties.isCandidatesEnabled()) {
            return Mono.just(proposal);
        }
        return learningCandidateService.createFromProposal(learningCandidateRequest(proposal))
                .onErrorResume(error -> {
                    log.warn(
                            "Не удалось создать learning candidate для proposal {}: {}",
                            proposal == null ? null : proposal.getId(),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.empty();
                })
                .thenReturn(proposal);
    }

    private AgentLearningCandidateRequest learningCandidateRequest(AgentRuntimeUpdateProposal proposal) {
        Map<String, Object> payload = parseObject(proposal.getPayloadJson());
        Map<String, Object> details = parseObject(proposal.getDetailsJson());
        Map<String, Object> risk = new LinkedHashMap<>(details);
        risk.putIfAbsent("source", "runtime_update_proposal");
        return new AgentLearningCandidateRequest(
                AgentRuntimeUpdateProposalType.SKILL_UPDATE.name().equals(proposal.getProposalType())
                        ? AgentLearningCandidateType.SKILL_PATCH
                        : AgentLearningCandidateType.MEMORY_ENTRY,
                proposal.getTenantId(),
                proposal.getProjectId(),
                proposal.getWorkspaceId(),
                proposal.getSessionId(),
                proposal.getId(),
                firstUuid(details, payload, "trajectoryId", "sourceTrajectoryId", "runtimeTrajectoryId"),
                proposal.getSourceExecutionId(),
                proposal.getSourceAgent(),
                proposal.getTargetRef(),
                firstText(details, payload, "runtimeModeId", "modeId", "runtimeMode"),
                proposal.getSummary(),
                proposal.getRationale(),
                payload,
                risk
        );
    }

    private Map<String, Object> parseObject(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(
                    objectMapper.readValue(json, MAP_TYPE)
            );
        } catch (JsonProcessingException error) {
            return Map.of();
        }
    }

    private UUID firstUuid(Map<String, Object> first, Map<String, Object> second, String... keys) {
        String value = firstText(first, second, keys);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstText(Map<String, Object> first, Map<String, Object> second, String... keys) {
        for (String key : keys) {
            String value = text(first.get(key));
            if (value != null) {
                return value;
            }
            value = text(second.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }

    private UUID parseUuid(String value) {
        String normalized = trimToNull(value);
        if (normalized == null) {
            return null;
        }
        try {
            return UUID.fromString(normalized);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String redactedTrimToNull(String value) {
        String normalized = trimToNull(value);
        return normalized == null ? null : trimToNull(AgentRuntimeRedactor.redactText(normalized));
    }
}
