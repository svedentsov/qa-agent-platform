package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.security.IntegrationAccessPolicy;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.EncryptionService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.web.reactive.function.client.WebClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;

class IntegrationServiceTransactionPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_integration_transaction")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static ConnectionFactory connectionFactory;

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (var connection = POSTGRES.createConnection("");
             var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE integrations (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        type VARCHAR(50) NOT NULL,
                        auth_method VARCHAR(50) NOT NULL,
                        is_active BOOLEAN NOT NULL DEFAULT TRUE
                    )
                    """);
        }
        connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                        POSTGRES.getUsername(), POSTGRES.getPassword(), POSTGRES.getHost(),
                        POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                        POSTGRES.getDatabaseName()
                )
        );
        database = DatabaseClient.create(connectionFactory);
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void createOrUpdateRollsBackIntegrationWhenCanonicalAuditAppendFails() {
        IntegrationService target = new IntegrationService(
                repository(),
                mock(EncryptionService.class),
                mock(WebClient.Builder.class),
                catalogProvider(),
                allowingPermissions(),
                mock(SecurityContextAccessor.class),
                new IntegrationAccessPolicy(),
                allowingOutboundPolicy()
        );
        target.configureCanonicalAuditProducer(failingAuditProducer());
        target.configureRuntimeSourceReceipts(
                AuditRuntimeSourceReceiptWriter.noopForIsolatedTests()
        );
        IntegrationService transactional = transactionalProxy(target);
        IntegrationDto request = new IntegrationDto(
                null, "Rollback Jira", "JIRA", "https://jira.example", null,
                "API_KEY", null, null, null, null, null, null, null, false, true
        );

        assertThatThrownBy(() -> transactional.createOrUpdate(request).block())
                .hasMessageContaining("canonical integration audit failure");

        Long persisted = database.sql("SELECT count(*) AS total FROM integrations")
                .map((row, metadata) -> row.get("total", Long.class))
                .one().block();
        assertThat(persisted).isZero();
    }

    private static IntegrationService transactionalProxy(IntegrationService target) {
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(new R2dbcTransactionManager(connectionFactory));
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(interceptor);
        return (IntegrationService) proxyFactory.getProxy();
    }

    @SuppressWarnings("unchecked")
    private static IntegrationRepository repository() {
        return (IntegrationRepository) Proxy.newProxyInstance(
                IntegrationRepository.class.getClassLoader(),
                new Class<?>[]{IntegrationRepository.class},
                (proxy, method, arguments) -> {
                    if ("save".equals(method.getName())) {
                        IntegrationConfig entity = (IntegrationConfig) arguments[0];
                        UUID id = entity.getId() == null ? UUID.randomUUID() : entity.getId();
                        return database.sql("""
                                        INSERT INTO integrations(id, name, type, auth_method, is_active)
                                        VALUES (:id, :name, :type, :authMethod, :active)
                                        RETURNING id
                                        """)
                                .bind("id", id)
                                .bind("name", entity.getName())
                                .bind("type", entity.getType().name())
                                .bind("authMethod", entity.getAuthMethod().name())
                                .bind("active", entity.isActive())
                                .map((row, metadata) -> {
                                    entity.setId(row.get("id", UUID.class));
                                    return entity;
                                })
                                .one();
                    }
                    if ("toString".equals(method.getName())) {
                        return "transaction-test-integration-repository";
                    }
                    throw new UnsupportedOperationException(
                            "Repository method is outside this transaction test: " + method.getName()
                    );
                }
        );
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<AgentCapabilityCatalogService> catalogProvider() {
        ObjectProvider<AgentCapabilityCatalogService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(mock(AgentCapabilityCatalogService.class));
        return provider;
    }

    private static IntegrationCanonicalAuditProducer failingAuditProducer() {
        return new IntegrationCanonicalAuditProducer() {
            @Override
            public Mono<Void> configurationUpdated(
                    UUID mutationId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    boolean before,
                    boolean after
            ) {
                return Mono.error(new IllegalStateException("canonical integration audit failure"));
            }

            @Override
            public Mono<Void> deliveryCompleted(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> deliveryFailed(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    String failureCode
            ) {
                return Mono.empty();
            }
        };
    }

    private static PermissionDecisionService allowingPermissions() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        return permissions;
    }

    private static OutboundUriPolicy allowingOutboundPolicy() {
        OutboundUriPolicy policy = mock(OutboundUriPolicy.class);
        when(policy.requireAllowed(anyString(), anyString()))
                .thenAnswer(invocation -> Mono.just(URI.create(invocation.getArgument(0))));
        return policy;
    }
}
