package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixSavedViewRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixSavedViewResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsScenarioCoverageMatrixSavedView;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsScenarioCoverageMatrixSavedViewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScenarioCoverageMatrixSavedViewService {

    private final AgentOpsScenarioCoverageMatrixSavedViewRepository savedViewRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;

    public Flux<ScenarioCoverageMatrixSavedViewResponse> getVisibleViews(String actor) {
        return actorResolver.resolve(actor)
                .onErrorResume(IllegalStateException.class, error -> Mono.empty())
                .flatMapMany(savedViewRepository::findVisibleForOwner)
                .map(this::map);
    }

    public Mono<ScenarioCoverageMatrixSavedViewResponse> saveView(ScenarioCoverageMatrixSavedViewRequest request) {
        ScenarioCoverageMatrixSavedViewRequest safeRequest = request == null
                ? ScenarioCoverageMatrixSavedViewRequest.builder().build()
                : request;
        String name = requireText(safeRequest.name(), "name");
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> savedViewRepository.findByOwnerAndName(actor, name)
                        .defaultIfEmpty(AgentOpsScenarioCoverageMatrixSavedView.builder()
                                .id(UUID.randomUUID())
                                .owner(actor)
                                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                                .build())
                        .flatMap(view -> {
                            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                            view.setName(name);
                            view.setDescription(blankToNull(safeRequest.description()));
                            view.setFilters(jsonService.toJson(safeRequest.filters() == null ? Map.of() : safeRequest.filters()));
                            view.setVisibleDimensions(jsonService.toJson(safeRequest.visibleDimensions() == null ? List.of() : safeRequest.visibleDimensions()));
                            view.setDensity(defaultValue(safeRequest.density(), "comfortable"));
                            view.setColorMode(defaultValue(safeRequest.colorMode(), "default"));
                            view.setShared(Boolean.TRUE.equals(safeRequest.shared()));
                            view.setUpdatedAt(now);
                            if (view.getCreatedAt() == null) {
                                view.setCreatedAt(now);
                            }
                            return savedViewRepository.save(view);
                        }))
                .map(this::map);
    }

    public Mono<Void> deleteView(UUID viewId, String actor) {
        if (viewId == null) {
            return Mono.error(new IllegalArgumentException("viewId is required"));
        }
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> savedViewRepository.findById(viewId)
                        .filter(view -> resolvedActor.equals(view.getOwner()))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Saved view not found: " + viewId)))
                        .flatMap(savedViewRepository::delete));
    }

    private ScenarioCoverageMatrixSavedViewResponse map(AgentOpsScenarioCoverageMatrixSavedView view) {
        return ScenarioCoverageMatrixSavedViewResponse.builder()
                .id(view.getId())
                .owner(view.getOwner())
                .name(view.getName())
                .description(view.getDescription())
                .filters(jsonService.toMap(view.getFilters()))
                .visibleDimensions(jsonService.toStringList(view.getVisibleDimensions()))
                .density(view.getDensity())
                .colorMode(view.getColorMode())
                .shared(view.isShared())
                .createdAt(view.getCreatedAt())
                .updatedAt(view.getUpdatedAt())
                .build();
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private String defaultValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
