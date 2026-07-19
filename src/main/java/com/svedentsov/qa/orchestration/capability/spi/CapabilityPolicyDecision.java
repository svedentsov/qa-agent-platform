package com.svedentsov.qa.orchestration.capability.spi;

/** Закрытый результат проверки политики до выполнения побочного действия. */
public interface CapabilityPolicyDecision {

    boolean allowed();

    String code();

    String summary();
}
