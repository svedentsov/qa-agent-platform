package com.svedentsov.qa.agent.datageneration.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReadOnlySubsetSqlValidatorTest {

    private final ReadOnlySubsetSqlValidator validator = new ReadOnlySubsetSqlValidator();

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT id, email FROM customer ORDER BY id LIMIT 10",
            "SELECT 'DROP TABLE customer; UPDATE customer' AS harmless_text; -- comment",
            "SELECT \"update\", $$DELETE FROM customer;$$ AS sample FROM audit_view",
            "WITH sampled AS (SELECT * FROM customer WHERE active) SELECT * FROM sampled LIMIT 5",
            "WITH RECURSIVE tree AS (SELECT 1 AS id UNION ALL SELECT id + 1 FROM tree WHERE id < 3) SELECT * FROM tree",
            "/* nested /* block */ comment */ SELECT E'escaped\\\' value; still text' AS sample"
    })
    void acceptsSingleReadOnlySelectOrCte(String sql) {
        assertThat(validator.requireReadOnlyQuery(sql)).isEqualTo(sql.trim());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO customer(id) VALUES (1)",
            "UPDATE customer SET email = 'attacker@example.com'",
            "DELETE FROM customer",
            "MERGE INTO customer USING staging ON customer.id = staging.id WHEN MATCHED THEN DELETE",
            "CREATE TABLE stolen AS SELECT * FROM customer",
            "ALTER TABLE customer DROP COLUMN email",
            "DROP TABLE customer",
            "TRUNCATE customer",
            "COPY customer TO PROGRAM 'whoami'",
            "DO $$ BEGIN DELETE FROM customer; END $$",
            "CALL destructive_procedure()",
            "SELECT * INTO copied_customer FROM customer",
            "WITH removed AS (DELETE FROM customer RETURNING *) SELECT * FROM removed",
            "WITH changed AS (UPDATE customer SET email = NULL RETURNING *) SELECT * FROM changed",
            "WITH created AS (INSERT INTO customer(id) VALUES (1) RETURNING *) SELECT * FROM created",
            "WITH sample AS (SELECT * FROM customer) DELETE FROM customer USING sample",
            "WITH sample AS (SELECT * FROM customer) TABLE sample"
    })
    void rejectsDdlDmlProceduralAndNonSelectStatements(String sql) {
        assertRejected(sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT 1; DROP TABLE customer",
            "SELECT 1;;",
            "SELECT * FROM customer FOR UPDATE",
            "SELECT * FROM customer FOR SHARE",
            "SELECT nextval('customer_id_seq')",
            "SELECT pg_catalog.\"setval\"('customer_id_seq', 1)",
            "SELECT U&\"dblink\\005fexec\"('remote', 'DELETE FROM customer')",
            "SELECT pg_notify('channel', 'payload')",
            "SELECT dblink_exec('remote', 'DELETE FROM customer')",
            "SELECT pg_read_file('/etc/passwd')",
            "SELECT lo_import('/etc/passwd')",
            "SELECT 'unterminated",
            "SELECT 1 /* unterminated",
            "SELECT $tag$ unterminated"
    })
    void rejectsStackingLocksDangerousFunctionsAndMalformedLexemes(String sql) {
        assertRejected(sql);
    }

    @Test
    void rejectsOversizedSqlBeforeTokenization() {
        assertRejected("SELECT '" + "x".repeat(ReadOnlySubsetSqlValidator.MAX_SQL_LENGTH) + "'");
    }

    @Test
    void rejectionNeverEchoesPotentiallySensitiveSql() {
        String secret = "SECRET_SQL_VALUE_9427";
        assertThatThrownBy(() -> validator.requireReadOnlyQuery(
                "DELETE FROM customer WHERE token = '" + secret + "'"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(secret);
    }

    private void assertRejected(String sql) {
        assertThatThrownBy(() -> validator.requireReadOnlyQuery(sql))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("subset SQL was rejected")
                .hasMessageNotContaining(sql);
    }
}
