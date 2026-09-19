package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeTmsEvidenceRegistrar;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseSearchResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.application.service.TestCaseSearchService;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeRagServiceTest {

    @Mock
    private FastRagAnswerService fastRagAnswerService;

    @Mock
    private TestCaseCrudService testCaseCrudService;

    @Mock
    private TestCaseSearchService testCaseSearchService;

    @Mock
    private AgentRuntimeTmsEvidenceRegistrar tmsEvidenceRegistrar;

    @Test
    void returnsObservationFromFastRagAnswerWithoutSavingChatTurn() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        SourceCitation citation = new SourceCitation(
                "Checkout KB",
                "Retry PSP timeout once.",
                Map.of("docType", "knowledge_page"),
                "chunk-1",
                0.91f
        );
        RagAnswer answer = new RagAnswer(
                "Use retry coverage for temporary PSP failures.",
                List.of(citation),
                List.of(),
                "FAST_RAG",
                null,
                null,
                0,
                12L,
                "fast-rag"
        );

        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.just(answer));

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(), "need docs"), state()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Use retry coverage for temporary PSP failures.");
                    assertThat(observation.details()).containsEntry("sourceCount", 1);
                    assertThat(observation.details()).containsEntry("modelName", "fast-rag");
                    assertThat(observation.details()).containsEntry("terminalAnswer", true);
                    assertThat(observation.details()).containsEntry("terminalAnswerReason", "CALL_RAG_SUCCESS_WITH_SOURCES");
                })
                .verifyComplete();
    }

    @Test
    void returnsUnsupportedWhenFastRagHasNoSideEffectFreeAnswer() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.empty());

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(), "need docs"), state()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.capabilityName()).isEqualTo("CALL_RAG");
                    assertThat(observation.summary())
                            .contains("Локальная проверка базы знаний выполнена")
                            .doesNotContain("не найден быстрый RAG-ответ")
                            .doesNotContain("Я не нашел информации");
                })
                .verifyComplete();
    }

    @Test
    void classifiesAnswerWithoutEvidenceAsTypedFailureInsteadOfSuccessfulObservation() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        RagAnswer answer = new RagAnswer(
                "No information was found in the selected sources.",
                List.of(),
                List.of(),
                "FAST_RAG",
                null,
                null,
                0,
                8L,
                "fast-rag"
        );
        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.just(answer));

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(), "need docs"), state()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("sourceCount", 0)
                            .containsEntry("failureCode", "NO_RELEVANT_CHUNK")
                            .containsEntry("retryable", false)
                            .doesNotContainKey("terminalAnswer");
                })
                .verifyComplete();
    }

    @Test
    void usesDecisionQueryAndRagOptionsWhenProvided() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.empty());

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(
                "query", "Find checkout docs",
                "topK", 7,
                "similarityThreshold", 0.82
        ), "need docs"), state()))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<RagQueryRequest> requestCaptor = ArgumentCaptor.forClass(RagQueryRequest.class);
        verify(fastRagAnswerService).answer(requestCaptor.capture());
        assertThat(requestCaptor.getValue().query()).isEqualTo("Find checkout docs");
        assertThat(requestCaptor.getValue().topK()).isEqualTo(7);
        assertThat(requestCaptor.getValue().similarityThreshold()).isEqualTo(0.82);
    }

    @Test
    void returnsTmsTestCaseEvidenceWhenQueryContainsTmsEditLink() {
        UUID testCaseId = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.of(testCaseCrudService)
        );
        when(testCaseCrudService.getTestCase(testCaseId)).thenReturn(Mono.just(testCase(testCaseId)));

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(Map.of("query", "read test case"), "need tms evidence"),
                        state("какое содержимое теста http://localhost:8080/tms/" + testCaseId + "/edit ?")
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.capabilityName()).isEqualTo("CALL_RAG");
                    assertThat(observation.summary())
                            .contains("TMS test case content")
                            .contains("Admin can obtain a token")
                            .contains("Open login page")
                            .contains("Expected result: Token is returned");
                    assertThat(observation.details())
                            .containsEntry("sourceCount", 1)
                            .containsEntry("evidenceType", "TMS_TEST_CASE")
                            .containsEntry("testCaseId", testCaseId.toString());
                })
                .verifyComplete();

        verifyNoInteractions(fastRagAnswerService);
    }

    @Test
    void registersExactTmsReadBeforeReturningSuccessfulObservation() {
        UUID testCaseId = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        TestCaseResponse testCase = testCase(testCaseId);
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.of(testCaseCrudService),
                Optional.empty(),
                Optional.empty(),
                Optional.of(tmsEvidenceRegistrar)
        );
        when(testCaseCrudService.getTestCase(testCaseId)).thenReturn(Mono.just(testCase));
        when(tmsEvidenceRegistrar.register(any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(
                                Map.of("testCaseId", testCaseId.toString()),
                                "need durable TMS evidence"
                        ),
                        state("Прочитай точный тест-кейс")
                ))
                .assertNext(observation -> assertThat(observation.status())
                        .isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<TestCaseResponse> testCaseCaptor =
                ArgumentCaptor.forClass(TestCaseResponse.class);
        ArgumentCaptor<String> excerptCaptor = ArgumentCaptor.forClass(String.class);
        verify(tmsEvidenceRegistrar).register(any(), testCaseCaptor.capture(), excerptCaptor.capture());
        assertThat(testCaseCaptor.getValue()).isEqualTo(testCase);
        assertThat(excerptCaptor.getValue())
                .contains("TMS test case content")
                .contains("Priority: HIGH")
                .contains("Open login page");
        verifyNoInteractions(fastRagAnswerService);
    }

    @Test
    void returnsTmsTestCaseEvidenceFromDecisionArguments() {
        UUID testCaseId = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.of(testCaseCrudService)
        );
        when(testCaseCrudService.getTestCase(testCaseId)).thenReturn(Mono.just(testCase(testCaseId)));

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(Map.of("testCaseId", testCaseId.toString()), "need tms evidence"),
                        state("покажи содержимое теста")
                ))
                .assertNext(observation -> assertThat(observation.summary()).contains("Admin can obtain a token"))
                .verifyComplete();

        verifyNoInteractions(fastRagAnswerService);
    }

    @Test
    void returnsTerminalTmsTitleLookupFromSearchService() {
        UUID firstId = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        UUID secondId = UUID.fromString("214830ce-6bb5-43db-811a-01d9cc0c4db0");
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.empty(),
                Optional.of(testCaseSearchService)
        );
        when(testCaseSearchService.searchByText(any(), any(), anyInt(), anyInt()))
                .thenReturn(Mono.just(new TestCaseSearchResponse(
                        List.of(
                                testCase(firstId, "Оплата картой - успешная авторизация"),
                                testCase(secondId, "Оплата картой - недостаточно средств")
                        ),
                        2,
                        1,
                        0,
                        20,
                        false,
                        false
                )));

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(Map.of(
                                "query", "Верни названия всех тестов связанных с функциональностью оплаты банковской картой",
                                "intent", "test_case_title_lookup"
                        ), "need tms titles"),
                        state("Верни названия всех тестов связанных с функциональностью оплаты банковской картой")
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary())
                            .contains("1. Оплата картой - успешная авторизация")
                            .contains("2. Оплата картой - недостаточно средств");
                    assertThat(observation.details())
                            .containsEntry("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP")
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("intent", "test_case_title_lookup");
                })
                .verifyComplete();

        verifyNoInteractions(fastRagAnswerService, testCaseCrudService);
    }

    @Test
    void classifiesEmptyTmsTitleLookupAsTypedNoEvidenceFailure() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.empty(),
                Optional.of(testCaseSearchService)
        );
        when(testCaseSearchService.searchByText(any(), any(), anyInt(), anyInt()))
                .thenReturn(Mono.just(new TestCaseSearchResponse(
                        List.of(), 0, 0, 0, 20, true, true
                )));

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(Map.of(
                                "query", "missing scenario",
                                "intent", "test_case_title_lookup"
                        ), "need tms titles"),
                        state("missing scenario")
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("sourceCount", 0)
                            .containsEntry("failureCode", "NO_RELEVANT_CHUNK")
                            .containsEntry("retryable", false)
                            .doesNotContainKey("terminalAnswer");
                })
                .verifyComplete();

        verifyNoInteractions(fastRagAnswerService, testCaseCrudService);
    }

    @Test
    void tmsTitleLookupFallsBackToPaymentCardDomainQueryForSemanticScenario() {
        UUID firstId = UUID.fromString("314830ce-6bb5-43db-811a-01d9cc0c4db0");
        UUID secondId = UUID.fromString("414830ce-6bb5-43db-811a-01d9cc0c4db0");
        UUID thirdId = UUID.fromString("514830ce-6bb5-43db-811a-01d9cc0c4db0");
        AgentRuntimeRagService service = new AgentRuntimeRagService(
                fastRagAnswerService,
                Optional.empty(),
                Optional.of(testCaseSearchService)
        );
        when(testCaseSearchService.searchByText(any(), any(), anyInt(), anyInt()))
                .thenReturn(
                        Mono.just(new TestCaseSearchResponse(List.of(), 0, 0, 0, 20, false, false)),
                        Mono.just(new TestCaseSearchResponse(
                                List.of(
                                        testCase(firstId, "Оплата банковской картой - успешная авторизация"),
                                        testCase(secondId, "Оплата банковской картой - недостаточно средств"),
                                        testCase(thirdId, "Оплата банковской картой - 3-D Secure challenge")
                                ),
                                3,
                                1,
                                0,
                                20,
                                false,
                                false
                        ))
                );

        String query = "Найди через семантический поиск тест-кейсы по сценарию: пользователь оплачивает заказ банковской картой, возможны 3-D Secure и отказ из-за недостатка средств. Верни id и названия найденных тест-кейсов.";

        StepVerifier.create(service.retrieve(
                        AgentRuntimeDecision.callRag(Map.of(
                                "query", query,
                                "intent", "test_case_title_lookup"
                        ), "need tms titles"),
                        state(query)
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary())
                            .contains("Оплата банковской картой - успешная авторизация")
                            .contains("Оплата банковской картой - недостаточно средств")
                            .contains("Оплата банковской картой - 3-D Secure challenge");
                    assertThat(observation.details())
                            .containsEntry("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP")
                            .containsEntry("intent", "test_case_title_lookup")
                            .containsEntry("sourceCount", 3)
                            .containsEntry("searchQuery", "оплата банковской картой");
                })
                .verifyComplete();

        verifyNoInteractions(fastRagAnswerService, testCaseCrudService);
    }

    private AgentRuntimeState state() {
        return state("Build regression tests");
    }

    private AgentRuntimeState state(String query) {
        UniversalRequest request = new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                new UniversalRequest.RagOptions(null, 3, 0.7),
                null,
                List.of(UUID.randomUUID()),
                List.of(UUID.randomUUID()),
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", request.query());
        AgentContext context = new AgentContext(request.sessionId(), "", payload);
        payload.put(
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY,
                new AgentContextReferenceResolver().resolve(request, context, null)
        );
        return new AgentRuntimeState(request, new AgentContext(request.sessionId(), "", payload), null, List.of(), 0);
    }

    private TestCaseResponse testCase(UUID id) {
        return testCase(id, "Admin can obtain a token");
    }

    private TestCaseResponse testCase(UUID id, String title) {
        return new TestCaseResponse(
                id,
                UUID.randomUUID(),
                UUID.randomUUID(),
                title,
                "Checks that an administrator can request a token.",
                TestType.POSITIVE,
                Priority.HIGH,
                TestCaseStatus.DRAFT,
                "User has administrator role.",
                List.of(new TestCaseStep(1, "Open login page", "user=admin", "Login page is visible")),
                "Token is returned",
                Map.of(),
                false,
                null,
                null,
                null,
                null,
                100,
                "test",
                null,
                "test",
                null,
                null,
                null
        );
    }
}
