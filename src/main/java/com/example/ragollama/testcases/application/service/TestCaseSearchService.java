package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.TestCaseResponse;
import com.example.ragollama.testcases.api.dto.TestCaseSearchRequest;
import com.example.ragollama.testcases.api.dto.TestCaseSearchResponse;
import com.example.ragollama.testcases.application.mapper.TestCaseMapper;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseSearchService {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseMapper testCaseMapper;

    public Mono<TestCaseSearchResponse> search(TestCaseSearchRequest request) {
        int page = request.page() != null ? request.page() : 0;
        int size = request.size() != null ? request.size() : 20;
        int offset = page * size;

        SearchCriteria criteria = extractCriteria(request);

        return testCaseRepository.countWithFilters(
                request.projectId(),
                criteria.statuses(),
                criteria.types(),
                criteria.priorities(),
                request.automated(),
                request.searchText()
        ).flatMap(total -> {
            if (total == 0) {
                return Mono.just(TestCaseSearchResponse.empty(page, size));
            }
            return testCaseRepository.searchWithFilters(
                            request.projectId(),
                            criteria.statuses(),
                            criteria.types(),
                            criteria.priorities(),
                            request.automated(),
                            request.searchText(),
                            size,
                            offset
                    )
                    .map(testCaseMapper::toTestCaseResponse)
                    .collectList()
                    .map(content -> buildSearchResponse(content, total, page, size));
        });
    }

    public Mono<TestCaseSearchResponse> searchByText(UUID projectId, String query, int page, int size) {
        int offset = page * size;

        Mono<Long> countMono = projectId != null
                ? testCaseRepository.countSearchByTextInProject(projectId, query)
                : testCaseRepository.countSearchByText(query);

        return countMono.flatMap(total -> {
            if (total == 0) {
                return Mono.just(TestCaseSearchResponse.empty(page, size));
            }

            Flux<com.example.ragollama.testcases.domain.entity.TestCase> results = projectId != null
                    ? testCaseRepository.searchByTextInProject(projectId, query, size, offset)
                    : testCaseRepository.searchByText(query, size, offset);

            return results.map(testCaseMapper::toTestCaseResponse)
                    .collectList()
                    .map(content -> buildSearchResponse(content, total, page, size));
        });
    }

    public Flux<TestCaseResponse> findSimilar(UUID testCaseId, int limit) {
        return testCaseRepository.findById(testCaseId)
                .flatMapMany(tc -> {
                    String query = tc.getTitle() + (tc.getDescription() != null ? " " + tc.getDescription() : "");
                    return testCaseRepository.findSimilarByText(tc.getProjectId(), query, testCaseId, limit);
                })
                .map(testCaseMapper::toTestCaseResponse);
    }

    private TestCaseSearchResponse buildSearchResponse(List<TestCaseResponse> content, long total, int page, int size) {
        int totalPages = (int) Math.ceil((double) total / size);
        return new TestCaseSearchResponse(
                content,
                total,
                totalPages,
                page,
                size,
                page < totalPages - 1,
                page > 0
        );
    }

    private SearchCriteria extractCriteria(TestCaseSearchRequest request) {
        return new SearchCriteria(
                testCaseMapper.mapEnumsToStringArray(request.statuses()),
                testCaseMapper.mapEnumsToStringArray(request.types()),
                testCaseMapper.mapEnumsToStringArray(request.priorities())
        );
    }

    private record SearchCriteria(String[] statuses, String[] types, String[] priorities) {
    }
}
