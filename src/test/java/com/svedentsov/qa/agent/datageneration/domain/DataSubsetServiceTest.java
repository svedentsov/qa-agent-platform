package com.svedentsov.qa.agent.datageneration.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DataSubsetServiceTest {

    @Test
    void rejectsUnsafeSqlBeforeAcquiringJdbcConnection() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ReadOnlySubsetSqlValidator validator = mock(ReadOnlySubsetSqlValidator.class);
        DataSubsetService service = service(jdbcTemplate, validator);
        String sql = "DROP TABLE customer";
        when(validator.requireReadOnlyQuery(sql))
                .thenThrow(new IllegalArgumentException("AI-generated subset SQL was rejected."));

        assertThatThrownBy(() -> service.executeAndMask(sql))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rejected");

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void executesValidatedSelectInsideExplicitDatabaseReadOnlyTransaction() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ReadOnlySubsetSqlValidator validator = mock(ReadOnlySubsetSqlValidator.class);
        DataSubsetService service = service(jdbcTemplate, validator);
        Connection connection = mock(Connection.class);
        Statement guard = mock(Statement.class);
        Statement query = mock(Statement.class);
        ResultSet resultSet = mock(ResultSet.class);
        String sql = "SELECT id FROM customer LIMIT 5";

        when(validator.requireReadOnlyQuery(sql)).thenReturn(sql);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.isReadOnly()).thenReturn(false);
        when(connection.createStatement()).thenReturn(guard, query);
        when(query.executeQuery(sql)).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(false);
        executeCallbackWith(jdbcTemplate, connection);

        List<Map<String, Object>> result = service.executeAndMask(sql);

        assertThat(result).isEmpty();
        InOrder ordered = inOrder(connection, guard, query);
        ordered.verify(connection).setReadOnly(true);
        ordered.verify(connection).setAutoCommit(false);
        ordered.verify(connection).createStatement();
        ordered.verify(guard).execute("SET TRANSACTION READ ONLY");
        ordered.verify(connection).createStatement();
        ordered.verify(query).setQueryTimeout(30);
        ordered.verify(query).executeQuery(sql);
        ordered.verify(connection).commit();
        ordered.verify(connection).setAutoCommit(true);
        ordered.verify(connection).setReadOnly(false);
        verify(connection, never()).rollback();
    }

    @Test
    void databaseFailureRollsBackReadOnlyTransactionAndNeverCommits() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ReadOnlySubsetSqlValidator validator = mock(ReadOnlySubsetSqlValidator.class);
        DataSubsetService service = service(jdbcTemplate, validator);
        Connection connection = mock(Connection.class);
        Statement guard = mock(Statement.class);
        Statement query = mock(Statement.class);
        String sql = "SELECT * FROM missing_table";

        when(validator.requireReadOnlyQuery(sql)).thenReturn(sql);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.isReadOnly()).thenReturn(false);
        when(connection.createStatement()).thenReturn(guard, query);
        when(query.executeQuery(sql)).thenThrow(new SQLException("relation does not exist"));
        executeCallbackWith(jdbcTemplate, connection);

        assertThatThrownBy(() -> service.executeAndMask(sql))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("relation does not exist");

        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(connection).setAutoCommit(true);
        verify(connection).setReadOnly(false);
    }

    @Test
    void refusesToReuseUnknownExternallyManagedJdbcTransaction() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ReadOnlySubsetSqlValidator validator = mock(ReadOnlySubsetSqlValidator.class);
        DataSubsetService service = service(jdbcTemplate, validator);
        Connection connection = mock(Connection.class);
        String sql = "SELECT 1";

        when(validator.requireReadOnlyQuery(sql)).thenReturn(sql);
        when(connection.getAutoCommit()).thenReturn(false);
        executeCallbackWith(jdbcTemplate, connection);

        assertThatThrownBy(() -> service.executeAndMask(sql))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("fresh JDBC transaction");

        verify(connection, never()).createStatement();
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
    }

    private DataSubsetService service(
            JdbcTemplate jdbcTemplate,
            ReadOnlySubsetSqlValidator validator
    ) {
        return new DataSubsetService(
                jdbcTemplate,
                mock(PiiRedactionService.class),
                new ObjectMapper(),
                validator
        );
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void executeCallbackWith(JdbcTemplate jdbcTemplate, Connection connection) {
        when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenAnswer(invocation -> {
            ConnectionCallback callback = invocation.getArgument(0);
            return callback.doInConnection(connection);
        });
    }
}
