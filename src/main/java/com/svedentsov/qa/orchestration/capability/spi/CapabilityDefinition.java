package com.svedentsov.qa.orchestration.capability.spi;

import java.util.Set;

/** Независимое от конкретного исполнителя описание одной вызываемой возможности. */
public interface CapabilityDefinition {

    String name();

    Set<String> acceptedOperations();

    String inputSchemaFingerprint();
}
