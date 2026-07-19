package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRetentionReceiptRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AuditRetentionRepairServiceWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void selectsFourArgumentConstructorWhenImportedAsSpringBean() {
        contextRunner.run(context -> assertThat(context)
                .hasNotFailed()
                .hasSingleBean(AuditRetentionRepairService.class));
    }

    @Configuration(proxyBeanMethods = false)
    @Import(AuditRetentionRepairService.class)
    static class TestConfiguration {

        @Bean
        AuditRetentionReceiptRepository receiptRepository() {
            return mock(AuditRetentionReceiptRepository.class);
        }

        @Bean
        AuditRetentionEventProjector eventProjector() {
            return mock(AuditRetentionEventProjector.class);
        }

        @Bean
        AuditReconciliationService reconciliationService() {
            return mock(AuditReconciliationService.class);
        }

        @Bean
        AuditOperationsMetrics operationsMetrics() {
            return mock(AuditOperationsMetrics.class);
        }
    }
}
