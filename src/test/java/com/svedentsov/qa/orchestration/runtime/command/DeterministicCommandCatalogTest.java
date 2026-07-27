package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicCommandCatalogTest {

    private final DeterministicCommandCatalog catalog = new DeterministicCommandCatalog();

    @Test
    void coversStateChangingDomainsFromGoal() {
        assertThat(catalog.coveredDomains())
                .containsExactlyInAnyOrder(
                        DeterministicCommandDomain.TMS,
                        DeterministicCommandDomain.ISSUES,
                        DeterministicCommandDomain.SCHEDULE,
                        DeterministicCommandDomain.INTEGRATION,
                        DeterministicCommandDomain.AGENT_TASK_BOARD,
                        DeterministicCommandDomain.KNOWLEDGE_BASE,
                        DeterministicCommandDomain.SETTINGS
                );
    }

    @Test
    void exposesExactIssueReadCreateAndStatusMutationWithoutExtraApproval() {
        assertThat(catalog.find(DeterministicCommandDomain.ISSUES, "issue", "list"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isFalse());
        assertThat(catalog.find(DeterministicCommandDomain.ISSUES, "issue", "create"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isFalse());
        assertThat(catalog.find(DeterministicCommandDomain.ISSUES, "issue", "update_status"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isFalse());
        assertThat(catalog.find(
                DeterministicCommandDomain.ISSUES,
                "issueDefectJourney",
                "create"
        )).hasValueSatisfying(descriptor -> {
            assertThat(descriptor.requiresConfirmation()).isFalse();
            assertThat(descriptor.executorBean())
                    .isEqualTo("issueDefectJourneyCommandExecutor");
        });
        assertThat(catalog.find(
                DeterministicCommandDomain.ISSUES,
                "issueDefectJourney",
                "approve"
        )).hasValueSatisfying(descriptor -> {
            assertThat(descriptor.requiresConfirmation()).isFalse();
            assertThat(descriptor.executorBean())
                    .isEqualTo("issueDefectJourneyCommandExecutor");
        });
    }

    @Test
    void keepsTmsQuickEditLowRiskButRequiresConfirmationForDangerousTmsActions() {
        assertThat(catalog.find(DeterministicCommandDomain.TMS, "testCase", "list"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isFalse());
        assertThat(catalog.find(DeterministicCommandDomain.TMS, "testCase", "update_field"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isFalse());
        assertThat(catalog.find(DeterministicCommandDomain.TMS, "testCase", "delete"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isTrue());
        assertThat(catalog.find(DeterministicCommandDomain.TMS, "testCase", "bulk_update"))
                .hasValueSatisfying(descriptor -> assertThat(descriptor.requiresConfirmation()).isTrue());
    }

    @Test
    void descriptorRiskCanRequireConfirmationEvenWhenExtractorRiskIsLow() {
        DeterministicCommandExtraction command = new DeterministicCommandExtraction(
                DeterministicCommandDomain.SCHEDULE,
                DeterministicCommandIntent.UPDATE_FIELD,
                "scheduledJob",
                "job-1",
                "cron",
                "*/1 * * * *",
                DeterministicCommandRisk.LOW,
                false,
                0.91d,
                "test",
                "update schedule",
                Map.of()
        );

        assertThat(catalog.requiresConfirmation(command)).isTrue();
    }

    @Test
    void extractionFactoryBuildsStrictUpdateFieldCommand() {
        DeterministicCommandExtraction command = DeterministicCommandExtraction.updateField(
                DeterministicCommandDomain.TMS,
                "testCase",
                "tc-1",
                "expectedresult",
                "Token is valid",
                "change expected result to Token is valid",
                "test-parser"
        );

        assertThat(command.domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.hasFieldValue()).isTrue();
        assertThat(command.requiresConfirmation()).isFalse();
        assertThat(command.confidence()).isEqualTo(0.95d);
    }
}
