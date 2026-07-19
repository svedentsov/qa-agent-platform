package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J1RequirementContextServiceTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final AssistantScope scope = new AssistantScope(
            "tenant-j1", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

    @Test
    void refusesApprovedRequirementThatHasNoNormalizedCriteria() throws Exception {
        FakeRepository repository = new FakeRepository();
        UUID requirementId = UUID.randomUUID();
        repository.approved = new ApprovedRequirementOption(
                requirementId, "Вход", "Проверить вход", "FUNCTIONAL", "HIGH",
                "MANUAL", "", "product-owner", Instant.now(), Instant.now(),
                List.of(), List.of(), List.of(), List.of(), false,
                "Добавьте проверяемые критерии приёмки или используйте ручной ввод.");
        J1RequirementContextService service = service(repository);
        var request = J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source":{"kind":"APPROVED_REQUIREMENT","requirementId":"%s"},
                  "idempotencyKey":"j1-unusable-unit"
                }
                """.formatted(requirementId)));

        assertThatThrownBy(() -> trusted(service.create(scope, request)).block())
                .hasMessageContaining("J1_APPROVED_REQUIREMENT_NOT_READY")
                .hasMessageContaining("критерии приёмки");
        assertThat(repository.created).isEmpty();
    }

    @Test
    void manualReplayDerivesSameRequirementIdAndTrustedActor() throws Exception {
        FakeRepository repository = new FakeRepository();
        J1RequirementContextService service = service(repository);
        var request = J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source":{
                    "kind":"MANUAL_INPUT",
                    "title":"Восстановление доступа",
                    "statement":"Пользователь получает одноразовую ссылку.",
                    "acceptanceCriteria":[
                      {"statement":"Ссылка отправлена","verifiable":true}
                    ],
                    "businessRules":[],
                    "openQuestions":[],
                    "sourceReferences":["Обсуждение QA-42"]
                  },
                  "idempotencyKey":"j1-manual-unit"
                }
                """));

        trusted(service.create(scope, request)).block();
        trusted(service.create(scope, request)).block();

        assertThat(repository.created).hasSize(2);
        assertThat(repository.created.get(0).requirement().requirementId())
                .isEqualTo(repository.created.get(1).requirement().requirementId());
        assertThat(repository.created)
                .allMatch(command -> command.requestedBy().equals("trusted-user-405"));
        assertThat(repository.created.getFirst().requirement().acceptanceCriteria())
                .extracting(criterion -> criterion.criterionId())
                .containsExactly("AC-001");
    }

    private J1RequirementContextService service(FakeRepository repository) {
        AtomicLong sequence = new AtomicLong(1);
        OrchestrationIdSource ids = namespace -> new UUID(1L, sequence.getAndIncrement());
        return new J1RequirementContextService(
                repository, new J1RequirementContextCodec(mapper),
                new SecurityContextAccessor(""), ids);
    }

    private <T> Mono<T> trusted(Mono<T> operation) {
        RequestIdentity identity = RequestIdentity.authenticated(
                "qa@example.test", "trusted-user-405",
                List.of("QA"), List.of(),
                List.of(scope.projectId().toString()), List.of(scope.tenantId()));
        return operation.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private static final class FakeRepository implements J1RequirementContextRepository {
        private ApprovedRequirementOption approved;
        private final List<CreateCommand> created = new ArrayList<>();

        @Override
        public Flux<ApprovedRequirementOption> approvedRequirements(AssistantScope scope) {
            return approved == null ? Flux.empty() : Flux.just(approved);
        }

        @Override
        public Mono<ApprovedRequirementOption> approvedRequirement(
                AssistantScope scope,
                UUID requirementId
        ) {
            return approved != null && approved.requirementId().equals(requirementId)
                    ? Mono.just(approved) : Mono.empty();
        }

        @Override
        public Mono<CaptureView> create(CreateCommand command) {
            created.add(command);
            return Mono.just(new CaptureView(
                    command.captureId(), command.scope().workspaceId(), command.sourceKind(),
                    command.sourceRequirementId(), command.requirement(), command.requestedBy(),
                    command.payloadHash(),
                    new ContextClaim(ContextKind.REQUIREMENT_SNAPSHOT,
                            command.artifactId().toString(), command.evidenceId().toString(), 1),
                    Instant.parse("2026-07-13T00:00:00Z"), true));
        }

        @Override
        public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
            return Mono.empty();
        }
    }
}
