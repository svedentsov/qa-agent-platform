package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Upgrades the published historical fixture through every current migration before exercising adapters. */
@Tag("push-quality-postgres")
@Testcontainers
class PushEvaluatorSharedCallCurrentHeadPostgresTest {
    @Test
    void currentHeadPreservesExactSharedMembershipAndConcurrentCostAccounting() throws Exception {
        PushEvaluatorQualityLineageReleaseV753PostgresTest.prepare();
        try {
            PostgreSQLContainer<?> postgres = historicalFixtureContainer();
            Flyway throughV865 = Flyway.configure()
                .dataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
                )
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("865"))
                .load();
            PushQualityMigrationTestSupport.migrateAllPending(throughV865);

            repairHistoricalProfileReference(postgres);

            Flyway head = Flyway.configure()
                .dataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
                )
                .locations("classpath:db/migration")
                .load();
            PushQualityMigrationTestSupport.migrateAllPending(head);
            PushQualityMigrationTestSupport.assertRepeatIsNoOp(head);
            invokeSharedConfigurableCallAtCurrentHead();
        } finally {
            PushEvaluatorQualityLineageReleaseV753PostgresTest.stop();
        }
    }

    private static PostgreSQLContainer<?> historicalFixtureContainer()
        throws ReflectiveOperationException {
        Field field = PushEvaluatorQualityLineageReleaseV753PostgresTest.class
            .getDeclaredField("POSTGRES");
        field.setAccessible(true);
        return (PostgreSQLContainer<?>) field.get(null);
    }

    private static void repairHistoricalProfileReference(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.executeUpdate("""
                INSERT INTO push_evaluation_profile_families (
                    id, project_id, stable_key, display_name, description,
                    created_by, created_at, updated_by, updated_at
                )
                SELECT gen_random_uuid(), profile.project_id,
                       'legacy:' || profile.name, profile.name, '',
                       profile.created_by, profile.created_at,
                       profile.created_by, profile.updated_at
                  FROM push_evaluation_profiles profile
                 WHERE profile.status = 'PUBLISHED'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_profile_publication_snapshots snapshot
                        WHERE snapshot.project_id = profile.project_id
                          AND snapshot.profile_id = profile.id
                   )
                ON CONFLICT (project_id, stable_key) DO NOTHING
                """);
                statement.executeUpdate("""
                INSERT INTO push_evaluation_profile_version_bindings (
                    profile_id, project_id, profile_family_id,
                    availability_status, profile_schema_version,
                    published_at, retired_by, retired_at,
                    retirement_reason_code
                )
                SELECT profile.id, profile.project_id, family.id,
                       'PUBLISHED', profile.profile_schema_version,
                       profile.created_at, NULL, NULL, NULL
                  FROM push_evaluation_profiles profile
                  JOIN push_evaluation_profile_families family
                    ON family.project_id = profile.project_id
                   AND family.stable_key = 'legacy:' || profile.name
                 WHERE profile.status = 'PUBLISHED'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluation_profile_version_bindings binding
                        WHERE binding.profile_id = profile.id
                   )
                ON CONFLICT (profile_id) DO NOTHING
                """);
                statement.execute("""
                    CREATE OR REPLACE FUNCTION pg_temp.push_test_json_string(value text)
                    RETURNS text
                    LANGUAGE plpgsql
                    IMMUTABLE
                    STRICT
                    AS $json_string$
                    DECLARE
                        rendered text := '';
                        character text;
                        encoded text;
                        codepoint integer;
                        high_surrogate integer;
                        low_surrogate integer;
                        character_index integer;
                    BEGIN
                        FOR character_index IN 1..char_length(value) LOOP
                            character := substr(value, character_index, 1);
                            codepoint := ascii(character);
                            IF codepoint > 65535 THEN
                                high_surrogate := 55296 + ((codepoint - 65536) / 1024);
                                low_surrogate := 56320 + ((codepoint - 65536) % 1024);
                                rendered := rendered || chr(92) || 'u' || upper(lpad(
                                    to_hex(high_surrogate), 4, '0'
                                )) || chr(92) || 'u' || upper(lpad(
                                    to_hex(low_surrogate), 4, '0'
                                ));
                            ELSE
                                encoded := to_json(character)::text;
                                rendered := rendered || substring(
                                    encoded FROM 2 FOR char_length(encoded) - 2
                                );
                            END IF;
                        END LOOP;
                        RETURN '"' || rendered || '"';
                    END
                    $json_string$
                """);
                statement.execute("""
                    CREATE OR REPLACE FUNCTION pg_temp.push_test_canonical_json(value jsonb)
                    RETURNS text
                    LANGUAGE plpgsql
                    IMMUTABLE
                    STRICT
                    AS $canonical_json$
                    DECLARE
                        rendered text;
                    BEGIN
                        CASE jsonb_typeof(value)
                            WHEN 'object' THEN
                                SELECT '{' || coalesce(string_agg(
                                           pg_temp.push_test_json_string(key) || ':' ||
                                           pg_temp.push_test_canonical_json(item),
                                           ',' ORDER BY key
                                       ), '') || '}'
                                  INTO rendered
                                  FROM jsonb_each(value) entry(key, item);
                            WHEN 'array' THEN
                                SELECT '[' || coalesce(string_agg(
                                           pg_temp.push_test_canonical_json(item),
                                           ',' ORDER BY ordinal
                                       ), '') || ']'
                                  INTO rendered
                                  FROM jsonb_array_elements(value)
                                       WITH ORDINALITY entry(item, ordinal);
                            WHEN 'string' THEN
                                rendered := pg_temp.push_test_json_string(value #>> '{}');
                            ELSE
                                rendered := value::text;
                        END CASE;
                        RETURN rendered;
                    END
                    $canonical_json$
                """);
                statement.executeUpdate("""
                WITH source AS (
                    SELECT profile.project_id,
                           profile.id AS profile_id,
                           profile.profile_schema_version,
                           profile.name,
                           profile.created_by,
                           profile.created_at,
                           family.id AS profile_family_id,
                           publication.evaluator_bindings_json
                      FROM push_evaluation_profiles profile
                      JOIN push_evaluation_profile_families family
                        ON family.project_id = profile.project_id
                       AND family.stable_key = 'legacy:' || profile.name
                      JOIN push_evaluator_profile_publications publication
                        ON publication.project_id = profile.project_id
                       AND publication.profile_id = profile.id
                       AND publication.profile_version = profile.version
                     WHERE profile.status = 'PUBLISHED'
                       AND NOT EXISTS (
                           SELECT 1
                             FROM push_profile_publication_snapshots snapshot
                            WHERE snapshot.project_id = profile.project_id
                              AND snapshot.profile_id = profile.id
                       )
                ), payload AS (
                    SELECT source.*,
                           jsonb_build_object(
                               'description', '',
                               'evaluatorBindings', coalesce((
                                   SELECT jsonb_agg(
                                       jsonb_build_object(
                                           'evaluatorCode', item ->> 'evaluatorCode',
                                           'evaluatorVersionId',
                                               item ->> 'evaluatorVersionId',
                                           'referenceBindings', '{}'::jsonb,
                                           'referenceEntryBindings', '{}'::jsonb
                                       ) ORDER BY ordinal
                                   )
                                     FROM jsonb_array_elements(
                                              source.evaluator_bindings_json
                                          ) WITH ORDINALITY entries(item, ordinal)
                               ), '[]'::jsonb),
                               'name', source.name,
                               'preset', 'RECOMMENDED',
                               'schemaVersion', source.profile_schema_version
                           ) AS form,
                           jsonb_build_object(
                               'policyId', 'stored-evaluator-profile',
                               'policyVersion', 'stored-evaluator-profile-v1',
                               'policyStatus', 'PUBLISHED',
                               'sourceDigest', repeat('0', 64),
                               'sourceCoverageDigest', repeat('1', 64),
                               'policyDigest', repeat('2', 64),
                               'ruleCatalogDigest', repeat('3', 64),
                               'referenceVersions', jsonb_build_object(
                                   'editorialLexiconVersion', 'NOT_APPLICABLE',
                                   'painWordListVersion', 'NOT_APPLICABLE',
                                   'brandDictionaryVersion', 'NOT_APPLICABLE',
                                   'emojiPolicyVersion', 'NOT_APPLICABLE',
                                   'holidayPolicyVersion', 'NOT_APPLICABLE',
                                   'countryPolicyVersion', 'NOT_APPLICABLE',
                                   'legalReferenceVersion', 'NOT_APPLICABLE',
                                   'productCatalogSnapshotId', 'NOT_APPLICABLE'
                               )
                           ) AS policy,
                           jsonb_build_object(
                               'definitionVersion', 'push-score-definition-v1',
                               'definitionDigest', repeat('4', 64),
                               'reducerVersion', 'push-score-reducer-v1',
                               'formulaCode', 'equal-weight-average-v1',
                               'scorePolicyVersion', 'push-score-policy-v1',
                               'scorePolicyDigest', repeat('5', 64),
                               'weights', coalesce((
                                   SELECT jsonb_object_agg(
                                       item ->> 'evaluatorCode', to_jsonb(1)
                                   )
                                     FROM jsonb_array_elements(
                                              source.evaluator_bindings_json
                                          ) entries(item)
                               ), '{}'::jsonb),
                               'rowThreshold', 0,
                               'batchThreshold', 0,
                               'reaction', 'SHOW'
                           ) AS score,
                           coalesce((
                               SELECT jsonb_agg(
                                   jsonb_build_object(
                                       'evaluatorCode', item ->> 'evaluatorCode',
                                       'policyVersion',
                                           'stored-evaluator-profile-v1',
                                       'definitionDigest',
                                           item ->> 'definitionDigest',
                                       'familyCode', definition.family_code,
                                       'mechanisms', CASE
                                           WHEN version.runtime_configuration_json
                                                   ->> 'mechanism' = 'LLM'
                                           THEN jsonb_build_array('SEMANTIC')
                                           ELSE jsonb_build_array('DETERMINISTIC')
                                       END,
                                       'effectiveStrictness', 'HINT',
                                       'resultContractVersion', coalesce(
                                           item #>> '{executionConfiguration,output,schemaVersion}',
                                           version.runtime_configuration_json
                                               #>> '{output,schemaVersion}',
                                           'configurable-evaluator-v1'
                                       ),
                                       'implementationVersion', coalesce(
                                           version.runtime_configuration_json
                                               ->> 'configurationVersion',
                                           'evaluator-runtime-v1'
                                       ),
                                       'versionBinding', jsonb_build_object(
                                           'evaluatorVersionId',
                                               item ->> 'evaluatorVersionId',
                                           'evaluatorVersion',
                                               (item ->> 'evaluatorVersion')::integer,
                                           'promptDigest', CASE
                                               WHEN version.runtime_configuration_json
                                                       ->> 'mechanism' IN ('LLM', 'HYBRID')
                                               THEN version.prompt_digest
                                               ELSE NULL
                                           END,
                                           'modelBinding', CASE
                                               WHEN version.runtime_configuration_json
                                                       ->> 'mechanism' IN ('LLM', 'HYBRID')
                                               THEN jsonb_build_object(
                                                   'mode', 'PROJECT_DEFAULT',
                                                   'modelRef', NULL::text,
                                                   'bindingVersion', 'model-binding-v1'
                                               )
                                               ELSE NULL
                                           END,
                                           'familyCode', definition.family_code,
                                           'definitionRevision',
                                               definition.definition_revision
                                       )
                                   ) ORDER BY ordinal
                               )
                                 FROM jsonb_array_elements(
                                          source.evaluator_bindings_json
                                      ) WITH ORDINALITY entries(item, ordinal)
                                 JOIN push_evaluator_template_versions version
                                   ON version.id =
                                      (item ->> 'evaluatorVersionId')::uuid
                                 JOIN push_evaluator_template_definitions definition
                                   ON definition.evaluator_code =
                                      item ->> 'evaluatorCode'
                           ), '[]'::jsonb) AS resolved_evaluators
                      FROM source
                ), form_fingerprinted AS (
                    SELECT payload.*,
                           encode(digest(convert_to(
                                pg_temp.push_test_canonical_json(payload.form), 'UTF8'
                           ), 'sha256'), 'hex') AS form_fingerprint
                      FROM payload
                ), unsigned_snapshots AS (
                    SELECT form_fingerprinted.*,
                           jsonb_build_object(
                               'snapshotVersion',
                                   'push-profile-publication-snapshot-v1',
                               'formSchemaVersion',
                                   'push-profile-builder-form-v1',
                               'profileSchemaVersion',
                                   form_fingerprinted.profile_schema_version,
                               'form', form_fingerprinted.form,
                               'formFingerprint',
                                   form_fingerprinted.form_fingerprint,
                               'policy', form_fingerprinted.policy,
                               'score', form_fingerprinted.score,
                               'resolvedEvaluators',
                                   form_fingerprinted.resolved_evaluators
                           ) AS unsigned_snapshot
                      FROM form_fingerprinted
                ), fingerprinted AS (
                    SELECT unsigned_snapshots.*,
                           encode(digest(convert_to(
                                pg_temp.push_test_canonical_json(
                                    unsigned_snapshots.unsigned_snapshot
                                ),
                               'UTF8'
                           ), 'sha256'), 'hex') AS snapshot_fingerprint
                      FROM unsigned_snapshots
                )
                INSERT INTO push_profile_publication_snapshots (
                    project_id, profile_id, profile_family_id,
                    snapshot_version, form_schema_version,
                    profile_schema_version, form_fingerprint,
                    snapshot_fingerprint, policy_version, policy_digest,
                    rule_catalog_digest, score_definition_version,
                    score_definition_digest, publication_snapshot_json,
                    created_by, created_at
                )
                SELECT project_id, profile_id, profile_family_id,
                       unsigned_snapshot ->> 'snapshotVersion',
                       unsigned_snapshot ->> 'formSchemaVersion',
                       unsigned_snapshot ->> 'profileSchemaVersion',
                       form_fingerprint, snapshot_fingerprint,
                       policy ->> 'policyVersion',
                       policy ->> 'policyDigest',
                       policy ->> 'ruleCatalogDigest',
                       score ->> 'definitionVersion',
                       score ->> 'definitionDigest',
                       unsigned_snapshot || jsonb_build_object(
                           'snapshotFingerprint', snapshot_fingerprint
                       ),
                       created_by, created_at
                  FROM fingerprinted
                """);
                statement.execute("ALTER TABLE push_evaluation_profiles DISABLE TRIGGER USER");
                try {
                    statement.executeUpdate("""
                UPDATE push_evaluation_profiles profile
                   SET config_fingerprint = snapshot.snapshot_fingerprint
                  FROM push_profile_publication_snapshots snapshot
                 WHERE snapshot.project_id = profile.project_id
                   AND snapshot.profile_id = profile.id
                   AND profile.config_fingerprint IS DISTINCT FROM
                       snapshot.snapshot_fingerprint
                """);
                } finally {
                    statement.execute("ALTER TABLE push_evaluation_profiles ENABLE TRIGGER USER");
                }
                connection.commit();
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static void invokeSharedConfigurableCallAtCurrentHead()
        throws Exception {
        Method method = PushEvaluatorQualityLineageReleaseV753PostgresTest.class
            .getDeclaredMethod("verifySharedConfigurableCall", boolean.class);
        method.setAccessible(true);
        try {
            method.invoke(
                new PushEvaluatorQualityLineageReleaseV753PostgresTest(), true
            );
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw failure;
        }
    }
}
