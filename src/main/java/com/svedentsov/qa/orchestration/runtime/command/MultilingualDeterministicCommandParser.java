package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Thin compatibility facade over the ordered domain parser registry. */
@Component
public class MultilingualDeterministicCommandParser {
    private final DeterministicCommandParserRegistry registry;

    public MultilingualDeterministicCommandParser() {
        this.registry = new DeterministicCommandParserRegistry(List.of(
                new TmsDeterministicCommandParser(),
                new IssuesDeterministicCommandParser(),
                new ScheduleDeterministicCommandParser(),
                new IntegrationDeterministicCommandParser(),
                new KnowledgeDeterministicCommandParser(),
                new AgentTaskDeterministicCommandParser(),
                new SettingsDeterministicCommandParser()
        ));
    }

    @Autowired
    MultilingualDeterministicCommandParser(DeterministicCommandParserRegistry registry) {
        this.registry = registry;
    }

    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        return registry.parse(rawText);
    }
}
