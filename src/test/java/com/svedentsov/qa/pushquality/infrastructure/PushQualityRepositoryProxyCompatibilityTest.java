package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards Spring Boot's default class-based exception-translation proxy for
 * {@code @Repository} beans.
 */
class PushQualityRepositoryProxyCompatibilityTest {

    @Test
    void correctedRunRepositoryRemainsSubclassProxyCompatible() {
        assertThat(Modifier.isFinal(
                PostgresPushCorrectedRunRepository.class.getModifiers()
        ))
                .as("@Repository beans must be subclassable")
                .isFalse();
    }
}
