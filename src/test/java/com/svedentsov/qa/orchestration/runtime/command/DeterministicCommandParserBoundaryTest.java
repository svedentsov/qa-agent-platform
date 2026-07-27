package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicCommandParserBoundaryTest {

    private static final Path ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/command");

    private static final List<String> PARSER_FILES = List.of(
            "TmsDeterministicCommandParser.java",
            "IssuesDeterministicCommandParser.java",
            "ScheduleDeterministicCommandParser.java",
            "IntegrationDeterministicCommandParser.java",
            "KnowledgeDeterministicCommandParser.java",
            "AgentTaskDeterministicCommandParser.java",
            "SettingsDeterministicCommandParser.java"
    );

    @Test
    void legacyCentralGrammarAndDelegatingParserContainerAreRemoved() throws Exception {
        assertThat(ROOT.resolve("LegacyDeterministicCommandGrammarSupport.java")).doesNotExist();
        assertThat(ROOT.resolve("DeterministicCommandDomainParsers.java")).doesNotExist();

        String productionSources;
        try (var paths = Files.walk(ROOT)) {
            productionSources = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .map(this::read)
                    .reduce("", String::concat);
        }
        assertThat(productionSources)
                .doesNotContain("LegacyDeterministicCommandGrammarSupport")
                .doesNotContain("DeterministicCommandGrammarSupport");
    }

    @Test
    void eachDomainOwnsItsTypedParserRulesWithinAReviewableSize() throws Exception {
        for (String fileName : PARSER_FILES) {
            Path path = ROOT.resolve(fileName);
            String source = Files.readString(path);

            assertThat(source)
                    .as(fileName)
                    .contains("@Component")
                    .contains("extends MultilingualCommandParserSupport")
                    .contains("Optional<DeterministicCommandExtraction> parse(")
                    .doesNotContain("grammar.parse")
                    .doesNotContain("LegacyDeterministicCommandGrammarSupport")
                    .doesNotContain("DeterministicCommandGrammarSupport");
            assertThat(Files.readAllLines(path).size())
                    .as("reviewable line count for %s", fileName)
                    .isLessThanOrEqualTo(420);
        }
    }

    @Test
    void sharedSupportContainsOnlyCrossDomainTextAndExtractionHelpers() throws Exception {
        Path support = ROOT.resolve("MultilingualCommandParserSupport.java");
        String source = Files.readString(support);

        assertThat(Files.readAllLines(support).size()).isLessThanOrEqualTo(240);
        assertThat(source)
                .doesNotContain("DeterministicCommandDomain.TMS")
                .doesNotContain("DeterministicCommandDomain.ISSUES")
                .doesNotContain("DeterministicCommandDomain.SCHEDULE")
                .doesNotContain("DeterministicCommandDomain.INTEGRATION")
                .doesNotContain("DeterministicCommandDomain.KNOWLEDGE_BASE")
                .doesNotContain("DeterministicCommandDomain.AGENT_TASK_BOARD")
                .doesNotContain("DeterministicCommandDomain.SETTINGS")
                .doesNotContain("TmsTestCaseCommandFields")
                .doesNotContain("ScheduledJobCommandFields")
                .doesNotContain("IntegrationCommandFields")
                .doesNotContain("KnowledgePageCommandFields")
                .doesNotContain("looksLike");
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }
}
