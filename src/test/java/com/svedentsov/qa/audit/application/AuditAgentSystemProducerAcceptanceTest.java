package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AgentOpsAuditProjectionRow;
import com.svedentsov.qa.audit.infrastructure.AgentRuntimeAuditProjectionRow;
import com.svedentsov.qa.audit.infrastructure.LegacyAgentExecutionAuditProjectionRow;
import com.svedentsov.qa.audit.infrastructure.ScheduleAuditProjectionRow;
import com.svedentsov.qa.integrations.service.DefaultIntegrationCanonicalAuditProducer;
import com.svedentsov.qa.shared.config.DefaultSystemSettingsCanonicalAuditProducer;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditAgentSystemProducerAcceptanceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T17:00:00Z");
    private static final UUID RUN_ID = uuid(901);
    private static final UUID SESSION_ID = uuid(902);
    private static final UUID BRANCH_ID = uuid(903);
    private static final UUID TURN_ID = uuid(904);
    private static final UUID TASK_ID = uuid(905);
    private static final UUID TOOL_ID = uuid(906);
    private static final UUID USER_ID = uuid(907);
    private static final UUID PROJECT_ID = uuid(908);
    private static final UUID PARENT_EXECUTION_ID = uuid(909);
    private static final UUID CHILD_RUN_ID = uuid(910);
    private static final UUID CHILD_EXECUTION_ID = uuid(911);

    private final AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(
            new SecurityContextAccessor("")
    );
    private final AgentRuntimeAuditEventMapper runtimeMapper = new AgentRuntimeAuditEventMapper(resolver);

    @Test
    void nativeAgentJourneysCoverEveryP0OutcomeWithCompleteResponsibilityCoordinates() {
        List<AgentRuntimeAuditProjection> projections = new ArrayList<>();
        projections.addAll(runtimeMapper.map(row(1, "RUN_STARTED", null, null, null, null, "RUNNING", null)));
        projections.addAll(runtimeMapper.map(row(
                2, "RUN_TERMINAL", TOOL_ID, "TOOL", null, "SIDE_EFFECT", "COMPLETED", null
        )));
        projections.addAll(runtimeMapper.map(row(
                3, "RUN_TERMINAL", null, null, null, null, "CANCELLED", "CANCELLED"
        )));
        projections.addAll(runtimeMapper.map(row(
                4, "RUN_TERMINAL", null, null, null, null, "TIMEOUT", "RUN_TIMEOUT"
        )));
        projections.addAll(runtimeMapper.map(row(
                5, "RUN_TERMINAL", uuid(925), "TOOL", null, "SIDE_EFFECT", "FAILED", "TOOL_FAILED"
        )));
        projections.addAll(runtimeMapper.map(row(
                6, "RUN_TERMINAL", uuid(926), "TOOL", null, "SIDE_EFFECT", "CONTROLLED_STOP", "USER_REJECTED"
        )));
        projections.addAll(runtimeMapper.map(row(
                7, "DECISION_PENDING", uuid(927), "CALL_AGENT", "child-agent", "READ_ONLY", null, null
        )));
        projections.addAll(runtimeMapper.map(row(
                8, "OBSERVATION_COMMITTED", uuid(927), "CALL_AGENT", "child-agent", "READ_ONLY", "SUCCESS", null
        )));
        projections.addAll(runtimeMapper.map(row(
                9, "OBSERVATION_COMMITTED", uuid(928), "CALL_AGENT", "child-agent", "READ_ONLY", "FAILED", "DELEGATION_FAILED"
        )));
        projections.addAll(runtimeMapper.map(row(
                10, "OBSERVATION_COMMITTED", TOOL_ID, "TOOL", null, "SIDE_EFFECT", "PENDING_APPROVAL", null
        )));

        Set<String> expected = catalogTypes("agent.");
        Set<String> actual = projections.stream()
                .map(projection -> projection.draft().eventType())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        assertThat(expected).hasSize(14);
        assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);

        projections.forEach(projection -> {
            TrustedAuditContext context = projection.trustedContext();
            assertThat(context.actor().type()).isEqualTo(AuditActorType.AGENT);
            assertThat(context.initiator()).isNotNull();
            assertThat(context.initiator().type()).isEqualTo(AuditActorType.HUMAN);
            assertThat(context.initiator().id()).isEqualTo(USER_ID.toString());
            if (projection.draft().eventType().startsWith("agent.delegation.")) {
                assertThat(context.correlation().runId()).isEqualTo(CHILD_RUN_ID);
                assertThat(context.correlation().executionId()).isEqualTo(CHILD_EXECUTION_ID);
                assertThat(context.correlation().parentRunId()).isEqualTo(RUN_ID);
            } else {
                assertThat(context.correlation().runId()).isEqualTo(RUN_ID);
                assertThat(context.correlation().executionId()).isEqualTo(PARENT_EXECUTION_ID);
            }
            assertThat(context.correlation().sessionId()).isEqualTo(SESSION_ID);
            assertThat(context.correlation().branchId()).isEqualTo(BRANCH_ID);
            assertThat(context.correlation().turnId()).isEqualTo(TURN_ID);
            assertThat(context.correlation().taskId()).isEqualTo(TASK_ID);
            assertThat(context.scope().projectId()).isEqualTo(PROJECT_ID);
            assertThat(projection.draft().diagnosticRef())
                    .startsWith("agent-runtime-event:");
        });
        projections.stream()
                .filter(projection -> projection.draft().eventType().startsWith("agent.delegation."))
                .forEach(projection -> {
                    assertThat(projection.trustedContext().actor().id()).isEqualTo("child-agent");
                    assertThat(projection.trustedContext().parentActor()).isNotNull();
                    assertThat(projection.trustedContext().parentActor().type()).isEqualTo(AuditActorType.AGENT);
                    assertThat(projection.trustedContext().parentActor().id()).isEqualTo("orchestration-runtime");
                    assertThat(projection.draft().metadata())
                            .containsEntry("parentExecutionId", PARENT_EXECUTION_ID.toString());
                    assertThat(projection.trustedContext().correlation().runId())
                            .isNotEqualTo(projection.trustedContext().correlation().parentRunId());
                    assertThat(projection.trustedContext().correlation().executionId())
                            .isNotEqualTo(PARENT_EXECUTION_ID);
                    assertThat(projection.trustedContext().correlation().runId())
                            .isNotEqualTo(projection.trustedContext().correlation().executionId());
                });

        List<AgentRuntimeAuditProjection> approvalChain = projections.stream()
                .filter(projection -> Set.of(
                        "agent.approval.requested",
                        "agent.approval.approved",
                        "agent.side_effect.completed"
                ).contains(projection.draft().eventType()))
                .filter(projection -> TOOL_ID.equals(
                        projection.trustedContext().correlation().toolCallId()
                ))
                .toList();
        assertThat(approvalChain).extracting(projection -> projection.draft().eventType())
                .containsExactlyInAnyOrder(
                        "agent.approval.requested",
                        "agent.approval.approved",
                        "agent.side_effect.completed"
                );
        assertThat(approvalChain)
                .allSatisfy(projection -> {
                    assertThat(projection.trustedContext().correlation().correlationId())
                            .isEqualTo(RUN_ID.toString());
                    assertThat(projection.trustedContext().correlation().toolCallId())
                            .isEqualTo(TOOL_ID);
                });

        AuditEventFactory factory = factory();
        String corpus = projections.stream()
                .map(projection -> factory.serialize(factory.materializeProjection(
                        projection.draft(), projection.trustedContext()
                )))
                .collect(java.util.stream.Collectors.joining());
        assertThat(corpus).doesNotContain(
                "prompt", "model_response", "tool_arguments", "PRIVATE_MODEL_CONTENT"
        );
    }

    @Test
    void approvedAgentOpsScheduleAndLegacyProjectionShapesAreCatalogBoundAndPrivacyMinimal() {
        AgentOpsCanonicalAuditMapper agentOps = new AgentOpsCanonicalAuditMapper(resolver);
        List<String> actions = List.of(
                "run_requested", "run_started", "run_completed", "run_failed", "run_cancelled", "run_timed_out",
                "delegation_started", "delegation_completed", "delegation_failed",
                "approval_requested", "approval_approved", "approval_rejected",
                "side_effect_completed", "side_effect_failed"
        );
        List<AgentRuntimeAuditProjection> agentOpsEvents = new ArrayList<>();
        for (int index = 0; index < actions.size(); index++) {
            agentOpsEvents.add(agentOps.mapLegacy(new AgentOpsAuditProjectionRow(
                    uuid(1000 + index), PROJECT_ID, "approved", uuid(1100 + index),
                    actions.get(index), NOW.plusSeconds(index)
            )).orElseThrow());
        }
        assertThat(agentOpsEvents).extracting(projection -> projection.draft().eventType())
                .containsExactlyInAnyOrderElementsOf(catalogTypes("agent."));

        ScheduleAuditEventMapper schedule = new ScheduleAuditEventMapper(resolver);
        List<AgentRuntimeAuditProjection> scheduleEvents = List.of(
                schedule.map(new ScheduleAuditProjectionRow(1, 51, 61L, "execute", "SCHEDULED", NOW)),
                schedule.map(new ScheduleAuditProjectionRow(2, 51, 61L, "complete", "SCHEDULED", NOW)),
                schedule.map(new ScheduleAuditProjectionRow(3, 51, 61L, "retry_exhausted", "SCHEDULED", NOW))
        );
        assertThat(scheduleEvents).extracting(projection -> projection.draft().eventType())
                .containsExactlyInAnyOrder(
                        "system.scheduler.job_started",
                        "system.scheduler.job_completed",
                        "system.scheduler.job_failed"
                );
        assertThat(scheduleEvents)
                .allSatisfy(projection -> {
                    assertThat(projection.trustedContext().actor().type()).isEqualTo(AuditActorType.SYSTEM);
                    assertThat(projection.trustedContext().actor().id()).isEqualTo("scheduler");
                    assertThat(projection.trustedContext().initiator()).isNull();
                    assertThat(projection.trustedContext().correlation().correlationId())
                            .isEqualTo("schedule-execution:61");
                });

        LegacyAgentExecutionAuditEventMapper legacy = new LegacyAgentExecutionAuditEventMapper(resolver);
        List<AgentRuntimeAuditProjection> legacyEvents = List.of(
                legacy.map(new LegacyAgentExecutionAuditProjectionRow(
                        uuid(1201), "private user@example.test\nforged", uuid(1202), PROJECT_ID, null,
                        "SUCCESS", NOW, NOW.plusSeconds(1), NOW
                )),
                legacy.map(new LegacyAgentExecutionAuditProjectionRow(
                        uuid(1203), "private user@example.test\nforged", uuid(1204), PROJECT_ID, null,
                        "FAILURE", NOW, NOW.plusSeconds(1), NOW
                ))
        );
        assertThat(legacyEvents).extracting(projection -> projection.draft().eventType())
                .containsExactly("agent.run.completed", "agent.run.failed");

        AuditEventFactory factory = factory();
        String corpus = Flux.fromIterable(agentOpsEvents)
                .concatWith(Flux.fromIterable(scheduleEvents))
                .concatWith(Flux.fromIterable(legacyEvents))
                .map(projection -> factory.serialize(factory.materializeProjection(
                        projection.draft(), projection.trustedContext()
                )))
                .collectList().map(values -> String.join("", values)).block();
        assertThat(corpus).doesNotContain(
                "private user@example.test", "details", "legacy actor", "payload",
                "PRIVATE_LEGACY_SUMMARY", "error_message"
        );

        assertPrivacyMinimalProjectionShape(AgentRuntimeAuditProjectionRow.class);
        assertPrivacyMinimalProjectionShape(AgentOpsAuditProjectionRow.class);
        assertPrivacyMinimalProjectionShape(ScheduleAuditProjectionRow.class);
        assertPrivacyMinimalProjectionShape(LegacyAgentExecutionAuditProjectionRow.class);
    }

    @Test
    void systemAndIntegrationActualTypesExactlyReconcileWithTheirCatalogSlice() {
        List<Captured> captured = new ArrayList<>();
        AuditOutboxWriter outbox = (draft, context) -> Mono.fromRunnable(
                () -> captured.add(new Captured(draft, context))
        );
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AuditTrustedContextResolver trusted = new AuditTrustedContextResolver(security);
        DefaultSystemSettingsCanonicalAuditProducer settings =
                new DefaultSystemSettingsCanonicalAuditProducer(
                        outbox, trusted
                );
        DefaultIntegrationCanonicalAuditProducer integrations =
                new DefaultIntegrationCanonicalAuditProducer(
                        outbox, trusted
                );
        RequestIdentity operator = RequestIdentity.authenticated(
                "operator", USER_ID.toString(), List.of("ADMIN"),
                List.of("SYSTEM_SETTINGS_MANAGE", "INTEGRATION_MANAGE"), List.of(), List.of()
        );
        security.runAs(operator, Flux.concat(
                settings.settingUpdated(
                        uuid(1299), NOW, "app.security.session.policy", true
                ),
                integrations.configurationUpdated(
                        uuid(1300), NOW, uuid(1301), "JIRA", false, true
                )
        ).then()).block();
        integrations.deliveryCompleted(uuid(1302), NOW, uuid(1303), "JIRA").block();
        integrations.deliveryFailed(
                uuid(1304), NOW, uuid(1305), "CONFLUENCE", "CONNECTION_TIMEOUT"
        ).block();

        ScheduleAuditEventMapper schedule = new ScheduleAuditEventMapper(trusted);
        List<AgentRuntimeAuditProjection> scheduled = List.of(
                schedule.map(new ScheduleAuditProjectionRow(11, 21, 31L, "execute", "SYNC", NOW)),
                schedule.map(new ScheduleAuditProjectionRow(12, 21, 31L, "complete", "SYNC", NOW)),
                schedule.map(new ScheduleAuditProjectionRow(13, 21, 31L, "retry_exhausted", "SYNC", NOW))
        );
        scheduled.forEach(projection -> captured.add(new Captured(
                projection.draft(), projection.trustedContext()
        )));

        Set<String> expected = new LinkedHashSet<>();
        expected.addAll(catalogTypes("system."));
        expected.addAll(catalogTypes("integration."));
        Set<String> actual = captured.stream().map(item -> item.draft().eventType())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        assertThat(expected).hasSize(7);
        assertThat(captured).hasSize(expected.size());
        assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);

        AuditEventFactory factory = factory();
        String corpus = captured.stream()
                .map(item -> factory.serialize(factory.materialize(item.draft(), item.context())))
                .collect(java.util.stream.Collectors.joining());
        assertThat(corpus).doesNotContain(
                "credential", "customParams", "stack trace", "Bearer ", "PRIVATE_"
        );
        captured.stream()
                .filter(item -> item.draft().eventType().equals("integration.delivery.failed"))
                .forEach(item -> assertThat(item.draft().diagnosticRef())
                        .matches("integration_delivery_attempt:[0-9a-f-]{36}"));
    }

    private AgentRuntimeAuditProjectionRow row(
            long source,
            String eventType,
            UUID toolCallId,
            String decisionType,
            String decisionTarget,
            String actionSafety,
            String outcome,
            String failureCode
    ) {
        return new AgentRuntimeAuditProjectionRow(
                uuid(1400 + source), RUN_ID, SESSION_ID, BRANCH_ID, TURN_ID, TASK_ID, source,
                eventType, toolCallId, decisionType, decisionTarget, actionSafety,
                outcome, failureCode, "L4", USER_ID,
                "PROJECT", PROJECT_ID.toString(), PARENT_EXECUTION_ID, RUN_ID,
                PARENT_EXECUTION_ID, CHILD_RUN_ID, CHILD_EXECUTION_ID,
                outcome, NOW.plusSeconds(source)
        );
    }

    private Set<String> catalogTypes(String prefix) {
        return AuditEventCatalog.eventTypes().stream()
                .filter(type -> type.startsWith(prefix))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private AuditEventFactory factory() {
        return new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "producer-acceptance",
                Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC), UUID::randomUUID
        );
    }

    private void assertPrivacyMinimalProjectionShape(Class<?> projectionType) {
        assertThat(projectionType.getRecordComponents())
                .extracting(RecordComponent::getName)
                .noneMatch(name -> name.matches(
                        ".*(?:payload|prompt|response|answer|content|argument|summary|errorMessage|details).*"
                ));
    }

    private static UUID uuid(long suffix) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(suffix));
    }

    private record Captured(AuditEventDraft draft, TrustedAuditContext context) {
    }
}
