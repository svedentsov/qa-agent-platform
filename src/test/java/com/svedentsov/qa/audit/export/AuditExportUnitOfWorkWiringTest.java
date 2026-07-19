package com.svedentsov.qa.audit.export;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.ReactiveTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AuditExportUnitOfWorkWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void selectsReactiveTransactionManagerConstructorWhenImportedAsSpringBean() {
        contextRunner.run(context -> assertThat(context)
                .hasNotFailed()
                .hasSingleBean(AuditExportUnitOfWork.class));
    }

    @Configuration(proxyBeanMethods = false)
    @Import(AuditExportUnitOfWork.class)
    static class TestConfiguration {

        @Bean
        ReactiveTransactionManager transactionManager() {
            return mock(ReactiveTransactionManager.class);
        }
    }
}
