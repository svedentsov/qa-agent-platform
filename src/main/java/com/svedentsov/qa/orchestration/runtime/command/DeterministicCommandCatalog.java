package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Описывает вложенный компонент Deterministic Command Catalog, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class DeterministicCommandCatalog {

    private final List<DeterministicCommandDescriptor> descriptors;

    public DeterministicCommandCatalog() {
        this(defaultDescriptors());
    }

    DeterministicCommandCatalog(List<DeterministicCommandDescriptor> descriptors) {
        this.descriptors = List.copyOf(descriptors == null ? List.of() : descriptors);
    }

    public List<DeterministicCommandDescriptor> descriptors() {
        return descriptors;
    }

    public Set<DeterministicCommandDomain> coveredDomains() {
        EnumSet<DeterministicCommandDomain> domains = EnumSet.noneOf(DeterministicCommandDomain.class);
        for (DeterministicCommandDescriptor descriptor : descriptors) {
            domains.add(descriptor.domain());
        }
        return domains;
    }

    public Optional<DeterministicCommandDescriptor> find(
            DeterministicCommandDomain domain,
            String targetType,
            String operation
    ) {
        String normalizedTarget = MultilingualCommandText.clean(targetType);
        String normalizedOperation = MultilingualCommandText.clean(operation);
        return descriptors.stream()
                .filter(descriptor -> descriptor.domain() == domain)
                .filter(descriptor -> descriptor.targetType().equals(normalizedTarget))
                .filter(descriptor -> descriptor.operation().equals(normalizedOperation))
                .findFirst();
    }

    public boolean requiresConfirmation(DeterministicCommandExtraction command) {
        if (command == null) {
            return false;
        }
        if (command.requiresConfirmation()) {
            return true;
        }
        return find(command.domain(), command.targetType(), command.intent().name().toLowerCase())
                .map(DeterministicCommandDescriptor::requiresConfirmation)
                .orElse(command.risk().confirmationRequired());
    }

    private static List<DeterministicCommandDescriptor> defaultDescriptors() {
        return List.of(
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.LIST, "testCase", "list", DeterministicCommandRisk.LOW, "tmsTestCaseReadOnlyCommandExecutor"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.CREATE, "testCase", "create", DeterministicCommandRisk.MEDIUM, "tmsTestCaseCreateCommandExecutor"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.UPDATE_FIELD, "testCase", "update_field", DeterministicCommandRisk.LOW, "tmsTestCaseQuickEditCommandExecutor"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.CLONE, "testCase", "clone", DeterministicCommandRisk.LOW, "tmsTestCaseCloneCommandExecutor"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.BULK_UPDATE, "testCase", "bulk_update", DeterministicCommandRisk.HIGH, "bulkOperationService"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.ARCHIVE, "testCase", "archive", DeterministicCommandRisk.HIGH, "tmsTestCaseLifecycleCommandExecutor"),
                descriptor(DeterministicCommandDomain.TMS, DeterministicCommandIntent.DELETE, "testCase", "delete", DeterministicCommandRisk.DANGEROUS, "tmsTestCaseLifecycleCommandExecutor"),

                descriptor(DeterministicCommandDomain.ISSUES, DeterministicCommandIntent.LIST, "issue", "list", DeterministicCommandRisk.LOW, "issueDeterministicCommandExecutor"),
                descriptor(DeterministicCommandDomain.ISSUES, DeterministicCommandIntent.CREATE, "issue", "create", DeterministicCommandRisk.MEDIUM, "issueDeterministicCommandExecutor"),
                descriptor(DeterministicCommandDomain.ISSUES, DeterministicCommandIntent.UPDATE_STATUS, "issue", "update_status", DeterministicCommandRisk.MEDIUM, "issueDeterministicCommandExecutor"),
                descriptor(DeterministicCommandDomain.ISSUES, DeterministicCommandIntent.CREATE, "issueDefectJourney", "create", DeterministicCommandRisk.LOW, "issueDefectJourneyCommandExecutor"),
                descriptor(DeterministicCommandDomain.ISSUES, DeterministicCommandIntent.APPROVE, "issueDefectJourney", "approve", DeterministicCommandRisk.MEDIUM, "issueDefectJourneyCommandExecutor"),

                descriptor(DeterministicCommandDomain.SCHEDULE, DeterministicCommandIntent.CREATE, "scheduledJob", "create", DeterministicCommandRisk.HIGH, "scheduleService"),
                descriptor(DeterministicCommandDomain.SCHEDULE, DeterministicCommandIntent.UPDATE_FIELD, "scheduledJob", "update_field", DeterministicCommandRisk.HIGH, "scheduleService"),
                descriptor(DeterministicCommandDomain.SCHEDULE, DeterministicCommandIntent.DISABLE, "scheduledJob", "disable", DeterministicCommandRisk.HIGH, "scheduleService"),
                descriptor(DeterministicCommandDomain.SCHEDULE, DeterministicCommandIntent.DELETE, "scheduledJob", "delete", DeterministicCommandRisk.DANGEROUS, "scheduleService"),

                descriptor(DeterministicCommandDomain.INTEGRATION, DeterministicCommandIntent.CREATE, "integration", "create", DeterministicCommandRisk.HIGH, "integrationService"),
                descriptor(DeterministicCommandDomain.INTEGRATION, DeterministicCommandIntent.UPDATE_FIELD, "integration", "update_field", DeterministicCommandRisk.HIGH, "integrationService"),
                descriptor(DeterministicCommandDomain.INTEGRATION, DeterministicCommandIntent.SYNC, "integration", "sync", DeterministicCommandRisk.HIGH, "integrationService"),
                descriptor(DeterministicCommandDomain.INTEGRATION, DeterministicCommandIntent.DELETE, "integration", "delete", DeterministicCommandRisk.DANGEROUS, "integrationService"),

                descriptor(DeterministicCommandDomain.AGENT_TASK_BOARD, DeterministicCommandIntent.CREATE, "agentTask", "create", DeterministicCommandRisk.MEDIUM, "agentTaskDispatcher"),
                descriptor(DeterministicCommandDomain.AGENT_TASK_BOARD, DeterministicCommandIntent.UPDATE_STATUS, "agentTask", "update_status", DeterministicCommandRisk.MEDIUM, "agentTaskDispatcher"),
                descriptor(DeterministicCommandDomain.AGENT_TASK_BOARD, DeterministicCommandIntent.DELETE, "agentTask", "delete", DeterministicCommandRisk.HIGH, "agentTaskDispatcher"),

                descriptor(DeterministicCommandDomain.KNOWLEDGE_BASE, DeterministicCommandIntent.CREATE, "knowledgePage", "create", DeterministicCommandRisk.MEDIUM, "knowledgeBaseService"),
                descriptor(DeterministicCommandDomain.KNOWLEDGE_BASE, DeterministicCommandIntent.UPDATE_FIELD, "knowledgePage", "update_field", DeterministicCommandRisk.MEDIUM, "knowledgeBaseService"),
                descriptor(DeterministicCommandDomain.KNOWLEDGE_BASE, DeterministicCommandIntent.MOVE, "knowledgePage", "move", DeterministicCommandRisk.HIGH, "knowledgePageTreeService"),
                descriptor(DeterministicCommandDomain.KNOWLEDGE_BASE, DeterministicCommandIntent.DELETE, "knowledgePage", "delete", DeterministicCommandRisk.DANGEROUS, "knowledgeBaseService"),

                descriptor(DeterministicCommandDomain.SETTINGS, DeterministicCommandIntent.UPDATE_FIELD, "systemSettings", "update_field", DeterministicCommandRisk.HIGH, "systemSettingsService"),
                descriptor(DeterministicCommandDomain.SETTINGS, DeterministicCommandIntent.ENABLE, "systemSettings", "enable", DeterministicCommandRisk.HIGH, "systemSettingsService"),
                descriptor(DeterministicCommandDomain.SETTINGS, DeterministicCommandIntent.DISABLE, "systemSettings", "disable", DeterministicCommandRisk.HIGH, "systemSettingsService")
        );
    }

    private static DeterministicCommandDescriptor descriptor(
            DeterministicCommandDomain domain,
            DeterministicCommandIntent intent,
            String targetType,
            String operation,
            DeterministicCommandRisk risk,
            String executorBean
    ) {
        return new DeterministicCommandDescriptor(domain, intent, targetType, operation, risk, executorBean);
    }
}
