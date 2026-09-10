package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetMutationPort;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.dao.annotation.PersistenceExceptionTranslationAdvisor;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

class PostgresPushDatasetMutationSpringBootstrapTest {
    @Test
    void repositoryBootstrapsWithProductionClassBasedExceptionTranslation() {
        var connectionAttempts = new AtomicInteger();
        ConnectionFactory connections = new ConnectionFactory() {
            @Override
            public Mono<io.r2dbc.spi.Connection> create() {
                connectionAttempts.incrementAndGet();
                return Mono.error(new AssertionError("Bootstrap regression must never contact a database"));
            }

            @Override
            public ConnectionFactoryMetadata getMetadata() {
                return () -> "PostgreSQL";
            }
        };
        try (var context = new GenericApplicationContext()) {
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class, () -> {
                var processor = new PersistenceExceptionTranslationPostProcessor();
                // Spring Boot's persistence exception translation defaults to
                // class proxies. A manual new Repository(...) cannot test this.
                processor.setProxyTargetClass(true);
                return processor;
            });
            context.registerBean(PostgresPushDatasetMutationRepository.class, () ->
                new PostgresPushDatasetMutationRepository(DatabaseClient.create(connections),
                    new ObjectMapper(), new R2dbcTransactionManager(connections)));
            context.refresh();
            Object repository = context.getBean(PushDatasetMutationPort.class);
            if (!AopUtils.isCglibProxy(repository)
                || context.getBean(PostgresPushDatasetMutationRepository.class) != repository
                || Arrays.stream(((Advised) repository).getAdvisors())
                    .noneMatch(PersistenceExceptionTranslationAdvisor.class::isInstance)) {
                throw new AssertionError("Repository must retain Spring's class-based persistence translation proxy");
            }
            if (connectionAttempts.get() != 0) {
                throw new AssertionError("Bootstrap unexpectedly requested a database connection");
            }
        }
    }

    // Allows a bounded red/green run against immutable candidate classes and
    // their exact packaged libraries without compiling the changing worktree.
    public static void main(String[] arguments) {
        boolean expectFinalFailure = arguments.length == 1 && arguments[0].equals("EXPECT_FINAL_FAILURE");
        try {
            new PostgresPushDatasetMutationSpringBootstrapTest()
                .repositoryBootstrapsWithProductionClassBasedExceptionTranslation();
        } catch (RuntimeException failure) {
            Throwable root = failure;
            while (root.getCause() != null) root = root.getCause();
            if (expectFinalFailure && root instanceof IllegalArgumentException
                && root.getMessage().equals("Cannot subclass final class " + PostgresPushDatasetMutationRepository.class.getName())
                && Arrays.stream(root.getStackTrace()).anyMatch(frame ->
                    frame.getClassName().equals("org.springframework.cglib.proxy.Enhancer")
                    && frame.getMethodName().equals("generateClass"))) {
                System.out.println("BASELINE_REPRODUCED: CGLIB Cannot subclass final class; databaseConnections=0");
                return;
            }
            throw failure;
        }
        if (expectFinalFailure) throw new AssertionError("Immutable baseline unexpectedly bootstrapped");
        System.out.println("PATCHED_BOOTSTRAP_PASSED: CGLIB persistence translation proxy; databaseConnections=0");
    }
}
