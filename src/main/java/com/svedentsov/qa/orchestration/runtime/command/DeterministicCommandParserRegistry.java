package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Component
class DeterministicCommandParserRegistry {
    private final List<DeterministicCommandDomainParser> parsers;

    DeterministicCommandParserRegistry(List<DeterministicCommandDomainParser> parsers) {
        this.parsers = (parsers == null ? List.<DeterministicCommandDomainParser>of() : parsers).stream()
                .sorted(java.util.Comparator.comparingInt(parser -> parser.descriptor().order()))
                .toList();
        Set<String> ids = new HashSet<>();
        Set<Integer> orders = new HashSet<>();
        for (DeterministicCommandDomainParser parser : this.parsers) {
            if (!ids.add(parser.descriptor().id())) throw new IllegalStateException("Duplicate command parser id");
            if (!orders.add(parser.descriptor().order())) throw new IllegalStateException("Duplicate command parser order");
        }
    }

    Optional<DeterministicCommandExtraction> parse(String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (!MultilingualCommandText.hasText(text)) return Optional.empty();
        for (DeterministicCommandDomainParser parser : parsers) {
            Optional<DeterministicCommandExtraction> result = parser.parse(text);
            if (result.isPresent()) return result;
        }
        return Optional.empty();
    }

    List<DeterministicCommandParserDescriptor> descriptors() {
        return parsers.stream().map(DeterministicCommandDomainParser::descriptor).toList();
    }
}
