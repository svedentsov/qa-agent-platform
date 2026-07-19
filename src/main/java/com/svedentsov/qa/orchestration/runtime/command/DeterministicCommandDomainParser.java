package com.svedentsov.qa.orchestration.runtime.command;

import java.util.Optional;

interface DeterministicCommandDomainParser {
    DeterministicCommandParserDescriptor descriptor();
    Optional<DeterministicCommandExtraction> parse(String text);
}
