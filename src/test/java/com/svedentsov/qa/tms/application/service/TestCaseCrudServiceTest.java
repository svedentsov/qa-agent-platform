package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseReviewRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseCrudServiceTest {

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private TestCaseProjectRepository projectRepository;

    @Mock
    private TestCaseSourceRepository sourceRepository;

    @Mock
    private TestCaseReviewRepository reviewRepository;

    @Mock
    private TestCaseVersionService versionService;

    private TestCaseCrudService service;

    @BeforeEach
    void setUp() {
        service = new TestCaseCrudService(
                testCaseRepository,
                projectRepository,
                sourceRepository,
                reviewRepository,
                versionService,
                new TestCaseMapper(new ObjectMapper())
        );
    }

    @Test
    void shouldHideArchivedTestCasesByDefault() {
        UUID projectId = UUID.randomUUID();
        TestCase active = testCase(projectId, TestCaseStatus.DRAFT);
        TestCase archived = testCase(projectId, TestCaseStatus.ARCHIVED);
        when(testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId))
                .thenReturn(Flux.just(archived, active));

        StepVerifier.create(service.getTestCasesByProject(projectId))
                .expectNextMatches(response -> response.id().equals(active.getId()))
                .verifyComplete();
    }

    @Test
    void shouldIncludeArchivedTestCasesWhenRequested() {
        UUID projectId = UUID.randomUUID();
        TestCase active = testCase(projectId, TestCaseStatus.DRAFT);
        TestCase archived = testCase(projectId, TestCaseStatus.ARCHIVED);
        when(testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId))
                .thenReturn(Flux.just(archived, active));

        StepVerifier.create(service.getTestCasesByProject(projectId, true))
                .expectNextMatches(response -> response.id().equals(archived.getId()))
                .expectNextMatches(response -> response.id().equals(active.getId()))
                .verifyComplete();
    }

    private static TestCase testCase(UUID projectId, TestCaseStatus status) {
        return TestCase.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .title(status.name())
                .status(status)
                .build();
    }
}
