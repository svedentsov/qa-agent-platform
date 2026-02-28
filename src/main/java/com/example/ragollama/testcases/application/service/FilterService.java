package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.SavedFilterRequest;
import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.SavedFilterResponse;
import com.example.ragollama.testcases.domain.entity.TestCaseSavedFilter;
import com.example.ragollama.testcases.domain.repository.TestCaseSavedFilterRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления сохранёнными фильтрами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FilterService {

    private final TestCaseSavedFilterRepository filterRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public Mono<SavedFilterResponse> saveFilter(SavedFilterRequest request, String userId) {
        try {
            Json configJson = Json.of(objectMapper.writeValueAsString(request.filterConfig()));
            TestCaseSavedFilter filter = TestCaseSavedFilter.builder()
                    .projectId(request.projectId())
                    .userId(userId)
                    .name(request.name())
                    .description(request.description())
                    .filterConfig(configJson)
                    .isPublic(request.isPublic())
                    .build();
            return filterRepository.save(filter)
                    .map(this::toFilterResponse);
        } catch (Exception e) {
            return Mono.error(e);
        }
    }

    public Flux<SavedFilterResponse> getAvailableFilters(UUID projectId, String userId) {
        return filterRepository.findByUserId(userId)
                .map(this::toFilterResponse);
    }

    @Transactional
    public Mono<Void> deleteFilter(UUID filterId, String userId) {
        return filterRepository.deleteByIdAndUserId(filterId, userId).then();
    }

    private SavedFilterResponse toFilterResponse(TestCaseSavedFilter filter) {
        try {
            Map<String, Object> config = objectMapper.readValue(
                    filter.getFilterConfig().asString(),
                    new TypeReference<Map<String, Object>>() {
                    }
            );
            return new SavedFilterResponse(
                    filter.getId(),
                    filter.getProjectId(),
                    filter.getUserId(),
                    filter.getName(),
                    filter.getDescription(),
                    config,
                    filter.isPublic(),
                    filter.getCreatedAt(),
                    filter.getUpdatedAt()
            );
        } catch (Exception e) {
            log.error("Error parsing filter config", e);
            return new SavedFilterResponse(
                    filter.getId(),
                    filter.getProjectId(),
                    filter.getUserId(),
                    filter.getName(),
                    filter.getDescription(),
                    Map.of(),
                    filter.isPublic(),
                    filter.getCreatedAt(),
                    filter.getUpdatedAt()
            );
        }
    }
}