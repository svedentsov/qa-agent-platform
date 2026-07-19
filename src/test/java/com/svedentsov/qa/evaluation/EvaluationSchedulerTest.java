package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.evaluation.model.EvaluationResult;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EvaluationSchedulerTest {

    @Test
    void scheduledEvaluationUsesDedicatedUnprivilegedIdentity() {
        SecurityContextAccessor security = new SecurityContextAccessor("");
        RagEvaluationService service = mock(RagEvaluationService.class);
        AtomicReference<String> observedActor = new AtomicReference<>();
        AtomicReference<List<String>> observedRoles = new AtomicReference<>();
        EvaluationResult result = new EvaluationResult(
                1, 1.0, 1.0, 1.0, 1.0, 1.0, List.of(), Map.of());
        when(service.evaluate()).thenReturn(Mono.defer(() -> Mono.zip(
                        security.getCurrentUsername(), security.getCurrentRoles())
                .map(identity -> {
                    observedActor.set(identity.getT1());
                    observedRoles.set(identity.getT2());
                    return result;
                })));
        EvaluationProperties properties = new EvaluationProperties(
                new EvaluationProperties.Scheduler(
                        true, "0 0 3 * * ?", "rag-evaluation-scheduler", List.of()),
                0.85);

        EvaluationScheduler scheduler = new EvaluationScheduler(service, properties, security);

        StepVerifier.create(scheduler.runScheduledEvaluation()).verifyComplete();
        assertThat(observedActor).hasValue("rag-evaluation-scheduler");
        assertThat(observedRoles).hasValue(List.of());
    }

    @Test
    void schedulerConfigurationDefaultsToDedicatedActorAndNoAuthorities() {
        EvaluationProperties.Scheduler scheduler =
                new EvaluationProperties.Scheduler(true, "0 0 3 * * ?", " ", null);

        assertThat(scheduler.actor()).isEqualTo("rag-evaluation-scheduler");
        assertThat(scheduler.authorities()).isEmpty();
    }
}
