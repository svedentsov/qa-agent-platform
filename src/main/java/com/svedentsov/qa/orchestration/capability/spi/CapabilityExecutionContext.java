package com.svedentsov.qa.orchestration.capability.spi;

import java.util.Map;
import java.util.UUID;

/** Минимальный неизменяемый вид контекста, достаточный общей границе возможности. */
public interface CapabilityExecutionContext {

    UUID taskId();

    String operation();

    String target();

    Map<String, Object> arguments();
}
