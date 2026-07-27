package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeterministicCommandParserRegistryTest {

    @Test
    void publishesStableOrderedDomainGrammar() {
        DeterministicCommandParserRegistry registry = registry();

        assertThat(registry.descriptors())
                .extracting(DeterministicCommandParserDescriptor::id)
                .containsExactly(
                        "tms-command-parser-v1",
                        "issues-command-parser-v1",
                        "schedule-command-parser-v1",
                        "integration-command-parser-v1",
                        "knowledge-command-parser-v1",
                        "agent-task-command-parser-v1",
                        "settings-command-parser-v1"
                );
        assertThat(registry.descriptors())
                .extracting(DeterministicCommandParserDescriptor::domain)
                .containsExactly(
                        DeterministicCommandDomain.TMS,
                        DeterministicCommandDomain.ISSUES,
                        DeterministicCommandDomain.SCHEDULE,
                        DeterministicCommandDomain.INTEGRATION,
                        DeterministicCommandDomain.KNOWLEDGE_BASE,
                        DeterministicCommandDomain.AGENT_TASK_BOARD,
                        DeterministicCommandDomain.SETTINGS
                );
    }

    @Test
    void registryMatchesReviewedBehaviorAcrossDomainCorpusAndHasNoCentralGrammarParser() {
        DeterministicCommandParserRegistry registry = registry();
        List<CorpusCase> corpus = List.of(
                new CorpusCase("Верни все названия тестов по оплате", DeterministicCommandDomain.TMS),
                new CorpusCase(
                        "Изучи задачу http://localhost:8080/issues/00000000-0000-4000-8000-000000000099",
                        DeterministicCommandDomain.ISSUES),
                new CorpusCase("Delete scheduled job 42", DeterministicCommandDomain.SCHEDULE),
                new CorpusCase(
                        "Update integration 00000000-0000-4000-8000-000000000001 base URL to \"https://qa.example\"",
                        DeterministicCommandDomain.INTEGRATION),
                new CorpusCase("Update knowledge page 00000000-0000-4000-8000-000000000002 title to \"Refunds\"", DeterministicCommandDomain.KNOWLEDGE_BASE),
                new CorpusCase("Cancel agent task 00000000-0000-4000-8000-000000000003", DeterministicCommandDomain.AGENT_TASK_BOARD),
                new CorpusCase("Update system setting runtime.timeout to 30", DeterministicCommandDomain.SETTINGS),
                new CorpusCase("Explain the QA risk model", null)
        );

        for (CorpusCase item : corpus) {
            Optional<DeterministicCommandExtraction> extraction = registry.parse(item.text());
            if (item.domain() == null) {
                assertThat(extraction).as("unmatched corpus for <%s>", item.text()).isEmpty();
            } else {
                assertThat(extraction).as("domain corpus for <%s>", item.text())
                        .hasValueSatisfying(value -> assertThat(value.domain()).isEqualTo(item.domain()));
            }
        }
        assertThat(Files.exists(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/command/LegacyDeterministicCommandGrammarSupport.java"
        ))).isFalse();
    }

    @Test
    void domainParsersDoNotClaimAnotherDomainAndDuplicateOrderFailsStartup() {
        List<ParserCase> cases = List.of(
                new ParserCase(new TmsDeterministicCommandParser(),
                        "Delete test case 00000000-0000-4000-8000-000000000010"),
                new ParserCase(new IssuesDeterministicCommandParser(),
                        "Изучи задачу /issues/00000000-0000-4000-8000-000000000099"),
                new ParserCase(new ScheduleDeterministicCommandParser(), "Delete scheduled job 42"),
                new ParserCase(new IntegrationDeterministicCommandParser(),
                        "Delete integration 00000000-0000-4000-8000-000000000011"),
                new ParserCase(new KnowledgeDeterministicCommandParser(),
                        "Delete knowledge page 00000000-0000-4000-8000-000000000012"),
                new ParserCase(new AgentTaskDeterministicCommandParser(),
                        "Cancel agent task 00000000-0000-4000-8000-000000000013"),
                new ParserCase(new SettingsDeterministicCommandParser(),
                        "Update system setting runtime.timeout to 30")
        );

        for (ParserCase owner : cases) {
            assertThat(owner.parser().parse(owner.command()))
                    .as("owner parser for <%s>", owner.command())
                    .isPresent();
            for (ParserCase other : cases) {
                if (owner != other) {
                    assertThat(owner.parser().parse(other.command()))
                            .as("cross-domain parser %s must reject <%s>",
                                    owner.parser().descriptor().id(), other.command())
                            .isEmpty();
                }
            }
        }

        DeterministicCommandDomainParser duplicate = new DeterministicCommandDomainParser() {
            @Override public DeterministicCommandParserDescriptor descriptor() {
                return new DeterministicCommandParserDescriptor("duplicate", DeterministicCommandDomain.TMS, 10);
            }
            @Override public Optional<DeterministicCommandExtraction> parse(String text) { return Optional.empty(); }
        };
        assertThatThrownBy(() -> new DeterministicCommandParserRegistry(List.of(
                new TmsDeterministicCommandParser(), duplicate)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("order");
    }

    private DeterministicCommandParserRegistry registry() {
        return new DeterministicCommandParserRegistry(List.of(
                new SettingsDeterministicCommandParser(),
                new KnowledgeDeterministicCommandParser(),
                new IntegrationDeterministicCommandParser(),
                new TmsDeterministicCommandParser(),
                new IssuesDeterministicCommandParser(),
                new AgentTaskDeterministicCommandParser(),
                new ScheduleDeterministicCommandParser()
        ));
    }

    private record CorpusCase(String text, DeterministicCommandDomain domain) {
    }

    private record ParserCase(DeterministicCommandDomainParser parser, String command) {
    }
}
