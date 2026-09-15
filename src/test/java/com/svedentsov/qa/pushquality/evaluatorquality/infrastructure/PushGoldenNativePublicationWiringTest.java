package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativePublicationPort;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PushGoldenNativePublicationWiringTest {
    @Test
    void repositorySupportsTheRuntimeClassProxyWithoutStartingAConnection() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class, () -> {
                var processor = new PersistenceExceptionTranslationPostProcessor();
                processor.setProxyTargetClass(true);
                return processor;
            });
            context.registerBean(PostgresPushGoldenNativePublicationRepository.class, () ->
                new PostgresPushGoldenNativePublicationRepository(mock(DatabaseClient.class),
                    mock(ReactiveTransactionManager.class)));
            context.refresh();
            assertThat(AopUtils.isAopProxy(context.getBean(PushGoldenNativePublicationPort.class))).isTrue();
        }
    }
}
