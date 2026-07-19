package com.svedentsov.qa.agent.datageneration.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@Testcontainers(disabledWithoutDocker = true)
class DataSubsetServiceReadOnlyPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("subset_guard")
            .withUsername("qa")
            .withPassword("qa");

    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP TABLE IF EXISTS subset_guard_customer");
        jdbcTemplate.execute("CREATE TABLE subset_guard_customer(id BIGINT PRIMARY KEY, score INTEGER NOT NULL)");
        jdbcTemplate.update("INSERT INTO subset_guard_customer(id, score) VALUES (1, 10)");
    }

    @Test
    void validSelectStillReturnsRows() {
        DataSubsetService service = service(new ReadOnlySubsetSqlValidator());

        List<Map<String, Object>> rows = service.executeAndMask(
                "SELECT id, score FROM subset_guard_customer ORDER BY id"
        );

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.get("id")).isEqualTo(1L);
            assertThat(row.get("score")).isEqualTo(10);
        });
    }

    @Test
    void databaseReadOnlyTransactionBlocksMutationEvenIfLexicalGuardRegresses() {
        ReadOnlySubsetSqlValidator intentionallyPermissive = new ReadOnlySubsetSqlValidator() {
            @Override
            public String requireReadOnlyQuery(String rawSql) {
                return rawSql;
            }
        };
        DataSubsetService service = service(intentionallyPermissive);

        assertThatThrownBy(() -> service.executeAndMask(
                "UPDATE subset_guard_customer SET score = 99 WHERE id = 1 RETURNING id"
        )).hasMessageContaining("read-only transaction");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT score FROM subset_guard_customer WHERE id = 1",
                Integer.class
        )).isEqualTo(10);
    }

    private DataSubsetService service(ReadOnlySubsetSqlValidator validator) {
        return new DataSubsetService(
                jdbcTemplate,
                mock(PiiRedactionService.class),
                new ObjectMapper(),
                validator
        );
    }
}
