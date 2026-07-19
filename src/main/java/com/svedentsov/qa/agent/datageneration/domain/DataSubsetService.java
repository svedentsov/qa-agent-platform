package com.svedentsov.qa.agent.datageneration.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DataSubsetService {

    private static final int QUERY_TIMEOUT_SECONDS = 30;

    private final JdbcTemplate jdbcTemplate;
    private final PiiRedactionService piiRedactionService;
    private final ObjectMapper objectMapper;
    private final ReadOnlySubsetSqlValidator sqlValidator;

    public List<Map<String, Object>> executeAndMask(String sqlQuery) {
        String validatedSql = sqlValidator.requireReadOnlyQuery(sqlQuery);
        // Never place model-generated SQL or literals in application logs.
        log.info("Executing validated read-only AI subset query ({} characters).", validatedSql.length());
        List<Map<String, Object>> rawData = Objects.requireNonNullElseGet(
                jdbcTemplate.execute((ConnectionCallback<List<Map<String, Object>>>) connection ->
                        executeInReadOnlyTransaction(connection, validatedSql)),
                List::of
        );

        return rawData.stream()
                .map(this::maskRow)
                .collect(Collectors.toList());
    }

    private List<Map<String, Object>> executeInReadOnlyTransaction(
            Connection connection,
            String sql
    ) throws SQLException {
        if (!connection.getAutoCommit()) {
            throw new SQLException(
                    "Data subset SQL requires a fresh JDBC transaction to enforce read-only mode."
            );
        }
        boolean originalReadOnly = connection.isReadOnly();
        boolean transactionStarted = false;
        try {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            transactionStarted = true;
            try (Statement guard = connection.createStatement()) {
                guard.execute("SET TRANSACTION READ ONLY");
            }

            List<Map<String, Object>> rows = query(connection, sql);
            connection.commit();
            transactionStarted = false;
            return rows;
        } catch (SQLException | RuntimeException error) {
            if (transactionStarted) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    error.addSuppressed(rollbackFailure);
                }
            }
            throw error;
        } finally {
            try {
                connection.setAutoCommit(true);
            } finally {
                connection.setReadOnly(originalReadOnly);
            }
        }
    }

    private List<Map<String, Object>> query(Connection connection, String sql) throws SQLException {
        ColumnMapRowMapper rowMapper = new ColumnMapRowMapper();
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            try (ResultSet resultSet = statement.executeQuery(sql)) {
                int rowNumber = 0;
                while (resultSet.next()) {
                    rows.add(rowMapper.mapRow(resultSet, rowNumber++));
                }
            }
        }
        return List.copyOf(rows);
    }

    private Map<String, Object> maskRow(Map<String, Object> row) {
        return row.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> maskValue(entry.getValue())
                ));
    }

    private Object maskValue(Object value) {
        if (value instanceof String stringValue) {
            try {
                String jsonString = objectMapper.writeValueAsString(stringValue);
                return piiRedactionService.redact(jsonString);
            } catch (JsonProcessingException e) {
                return piiRedactionService.redact(stringValue);
            }
        }
        return value;
    }
}
