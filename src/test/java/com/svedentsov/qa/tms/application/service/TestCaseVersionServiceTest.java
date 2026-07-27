package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseVersion;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseVersionRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseVersionServiceTest {

    @Mock
    private TestCaseVersionRepository versionRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    private TestCaseVersionService service;

    @BeforeEach
    void setUp() {
        service = new TestCaseVersionService(versionRepository, testCaseRepository);
    }

    @Test
    void shouldCompareEveryVersionedUserFieldIncludingNestedJson() {
        UUID testCaseId = UUID.randomUUID();
        TestCaseVersion before = TestCaseVersion.builder()
                .testCaseId(testCaseId)
                .versionNumber(1)
                .priority(Priority.HIGH)
                .status(TestCaseStatus.DRAFT)
                .steps(Json.of("""
                        [{"order":1,"action":"Добавить 37","expectedResult":"37 принято"}]
                        """))
                .testData(Json.of("{\"limit\":37}"))
                .automated(false)
                .build();
        TestCaseVersion after = TestCaseVersion.builder()
                .testCaseId(testCaseId)
                .versionNumber(2)
                .priority(Priority.MEDIUM)
                .status(TestCaseStatus.ARCHIVED)
                .steps(Json.of("""
                        [{"order":1,"action":"Добавить 38","expectedResult":"38 отклонено"}]
                        """))
                .testData(Json.of("{\"limit\":38}"))
                .automated(true)
                .build();

        when(versionRepository.findByTestCaseIdAndVersionNumber(testCaseId, 1))
                .thenReturn(Mono.just(before));
        when(versionRepository.findByTestCaseIdAndVersionNumber(testCaseId, 2))
                .thenReturn(Mono.just(after));

        StepVerifier.create(service.compareVersions(testCaseId, 1, 2))
                .assertNext(diff -> {
                    assertThat(diff.getVersion1()).isEqualTo(1);
                    assertThat(diff.getVersion2()).isEqualTo(2);
                    assertThat(diff.getDiff())
                            .extracting(TestCaseVersionService.FieldChange::getField)
                            .containsExactly("priority", "status", "steps", "testData", "automated");
                    assertThat(diff.getDiff())
                            .filteredOn(change -> change.getField().equals("steps"))
                            .singleElement()
                            .satisfies(change -> {
                                assertThat(change.getOldValue()).contains("Добавить 37", "37 принято");
                                assertThat(change.getNewValue()).contains("Добавить 38", "38 отклонено");
                            });
                })
                .verifyComplete();
    }
}
