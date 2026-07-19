package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceMergeReadinessContractsTest {

    @Test
    void commandCannotSupplyStatusesEvidenceScmFactsOrAutomaticMergeFlag() {
        Set<String> fields = Set.of(AssessMergeReadinessCommand.class.getRecordComponents()).stream()
            .map(component -> component.getName().toLowerCase(java.util.Locale.ROOT))
            .collect(Collectors.toSet());

        assertThat(fields).containsExactlyInAnyOrder(
            "decisionid", "workspaceid", "runid", "idempotencykey", "requestedby");
        assertThat(fields).noneMatch(name -> name.contains("status")
            || name.contains("receipt")
            || name.contains("evidence")
            || name.contains("scm")
            || name.contains("mergeenabled"));
    }

    @Test
    void serviceExposesOnlyAssessmentAndReadOperations() {
        Set<String> methods = java.util.Arrays.stream(WorkspaceMergeReadinessService.class.getDeclaredMethods())
            .filter(method -> Modifier.isPublic(method.getModifiers()))
            .map(method -> method.getName())
            .collect(Collectors.toSet());

        assertThat(methods).containsExactlyInAnyOrder("assess", "findById", "findLatest");
        assertThat(methods).noneMatch(name -> name.toLowerCase(java.util.Locale.ROOT).contains("merge"));
    }

    @Test
    void serviceDependsOnlyOnItsOwnRepositoryBoundary() {
        assertThat(WorkspaceMergeReadinessService.class.getDeclaredConstructors())
            .singleElement()
            .satisfies(constructor -> assertThat(constructor.getParameterTypes())
                .containsExactly(WorkspaceMergeReadinessRepository.class));
    }
}
