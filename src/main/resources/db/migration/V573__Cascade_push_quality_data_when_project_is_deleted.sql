-- A TMS project is the aggregate root for every Push Quality record. Keeping
-- any of those records after the project is deleted would leave inaccessible
-- data and currently makes the public project DELETE endpoint fail.
--
-- Change only direct Push Quality -> project foreign keys. Relationships
-- inside a live project keep their stricter retention rules.
DO $$
DECLARE
    constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT project_namespace.nspname AS project_schema,
               project_table.relname AS project_table,
               project_column.attname AS project_column,
               source_namespace.nspname AS source_schema,
               source_table.relname AS source_table,
               source_column.attname AS source_column,
               foreign_key.conname AS constraint_name,
               foreign_key.condeferrable AS is_deferrable,
               foreign_key.condeferred AS is_initially_deferred
          FROM pg_constraint foreign_key
          JOIN pg_class source_table
            ON source_table.oid = foreign_key.conrelid
          JOIN pg_namespace source_namespace
            ON source_namespace.oid = source_table.relnamespace
          JOIN pg_attribute source_column
            ON source_column.attrelid = source_table.oid
           AND source_column.attnum = foreign_key.conkey[1]
          JOIN pg_class project_table
            ON project_table.oid = foreign_key.confrelid
          JOIN pg_namespace project_namespace
            ON project_namespace.oid = project_table.relnamespace
          JOIN pg_attribute project_column
            ON project_column.attrelid = project_table.oid
           AND project_column.attnum = foreign_key.confkey[1]
         WHERE foreign_key.contype = 'f'
           AND foreign_key.confrelid = 'public.test_case_projects'::regclass
           AND cardinality(foreign_key.conkey) = 1
           AND cardinality(foreign_key.confkey) = 1
           AND source_namespace.nspname = 'public'
           AND source_table.relname LIKE 'push\_%' ESCAPE '\'
           AND source_column.attname = 'project_id'
           AND foreign_key.confdeltype <> 'c'
         ORDER BY source_table.relname, foreign_key.conname
    LOOP
        EXECUTE format(
                'ALTER TABLE %I.%I DROP CONSTRAINT %I',
                constraint_row.source_schema,
                constraint_row.source_table,
                constraint_row.constraint_name
        );
        EXECUTE format(
                'ALTER TABLE %I.%I ADD CONSTRAINT %I '
                || 'FOREIGN KEY (%I) REFERENCES %I.%I (%I) '
                || 'ON DELETE CASCADE %s',
                constraint_row.source_schema,
                constraint_row.source_table,
                constraint_row.constraint_name,
                constraint_row.source_column,
                constraint_row.project_schema,
                constraint_row.project_table,
                constraint_row.project_column,
                CASE
                    WHEN constraint_row.is_deferrable
                         AND constraint_row.is_initially_deferred
                        THEN 'DEFERRABLE INITIALLY DEFERRED'
                    WHEN constraint_row.is_deferrable
                        THEN 'DEFERRABLE INITIALLY IMMEDIATE'
                    ELSE 'NOT DEFERRABLE'
                END
        );
    END LOOP;
END
$$;

-- Several children are connected to the project both directly and through a
-- stricter Push Quality parent. PostgreSQL may process the parent cascade
-- before the child's direct project cascade, so restrictive internal links
-- would make the aggregate deletion order-dependent. Cascading internal
-- links is safe here because top-level deletes are still rejected by the
-- guards below; only deletion through an owning aggregate can reach them.
DO $$
DECLARE
    constraint_row RECORD;
    cascade_definition TEXT;
BEGIN
    FOR constraint_row IN
        SELECT source_namespace.nspname AS source_schema,
               source_table.relname AS source_table,
               foreign_key.conname AS constraint_name,
               pg_get_constraintdef(foreign_key.oid) AS definition
          FROM pg_constraint foreign_key
          JOIN pg_class source_table
            ON source_table.oid = foreign_key.conrelid
          JOIN pg_namespace source_namespace
            ON source_namespace.oid = source_table.relnamespace
          JOIN pg_class target_table
            ON target_table.oid = foreign_key.confrelid
          JOIN pg_namespace target_namespace
            ON target_namespace.oid = target_table.relnamespace
         WHERE foreign_key.contype = 'f'
           AND source_namespace.nspname = 'public'
           AND target_namespace.nspname = 'public'
           AND source_table.relname LIKE 'push\_%' ESCAPE '\'
           AND target_table.relname LIKE 'push\_%' ESCAPE '\'
           AND foreign_key.confdeltype IN ('a', 'r')
         ORDER BY source_table.relname, foreign_key.conname
    LOOP
        cascade_definition := constraint_row.definition;
        IF cascade_definition ~ ' ON DELETE (NO ACTION|RESTRICT)' THEN
            cascade_definition := regexp_replace(
                    cascade_definition,
                    ' ON DELETE (NO ACTION|RESTRICT)',
                    ' ON DELETE CASCADE'
            );
        ELSIF cascade_definition ~ ' DEFERRABLE' THEN
            cascade_definition := replace(
                    cascade_definition,
                    ' DEFERRABLE',
                    ' ON DELETE CASCADE DEFERRABLE'
            );
        ELSE
            cascade_definition := cascade_definition
                    || ' ON DELETE CASCADE';
        END IF;

        EXECUTE format(
                'ALTER TABLE %I.%I DROP CONSTRAINT %I',
                constraint_row.source_schema,
                constraint_row.source_table,
                constraint_row.constraint_name
        );
        EXECUTE format(
                'ALTER TABLE %I.%I ADD CONSTRAINT %I %s',
                constraint_row.source_schema,
                constraint_row.source_table,
                constraint_row.constraint_name,
                cascade_definition
        );
    END LOOP;
END
$$;

-- Append-only guards must still reject a user-issued DELETE, but they must
-- not block a referential cascade initiated by deletion of the owning
-- project. Split combined UPDATE/DELETE guards so UPDATE remains protected
-- unconditionally and DELETE is guarded only for a top-level statement.
DO $$
DECLARE
    trigger_row RECORD;
BEGIN
    FOR trigger_row IN
        SELECT table_namespace.nspname AS table_schema,
               source_table.relname AS table_name,
               source_trigger.tgname AS trigger_name,
               function_namespace.nspname AS function_schema,
               guard_function.proname AS function_name
          FROM pg_trigger source_trigger
          JOIN pg_class source_table
            ON source_table.oid = source_trigger.tgrelid
          JOIN pg_namespace table_namespace
            ON table_namespace.oid = source_table.relnamespace
          JOIN pg_proc guard_function
            ON guard_function.oid = source_trigger.tgfoid
          JOIN pg_namespace function_namespace
            ON function_namespace.oid = guard_function.pronamespace
         WHERE NOT source_trigger.tgisinternal
           AND table_namespace.nspname = 'public'
           AND source_table.relname LIKE 'push\_%' ESCAPE '\'
           AND (source_trigger.tgtype & 1) <> 0
           AND (source_trigger.tgtype & 2) <> 0
           AND (source_trigger.tgtype & 8) <> 0
           AND (source_trigger.tgtype & 16) <> 0
           AND source_trigger.tgnargs = 0
         ORDER BY source_table.relname, source_trigger.tgname
    LOOP
        EXECUTE format(
                'DROP TRIGGER %I ON %I.%I',
                trigger_row.trigger_name,
                trigger_row.table_schema,
                trigger_row.table_name
        );
        EXECUTE format(
                'CREATE TRIGGER %I BEFORE UPDATE ON %I.%I '
                || 'FOR EACH ROW EXECUTE FUNCTION %I.%I()',
                trigger_row.trigger_name,
                trigger_row.table_schema,
                trigger_row.table_name,
                trigger_row.function_schema,
                trigger_row.function_name
        );
        EXECUTE format(
                'CREATE TRIGGER trg_push_direct_delete_guard '
                || 'BEFORE DELETE ON %I.%I FOR EACH ROW '
                || 'WHEN (pg_trigger_depth() = 0) '
                || 'EXECUTE FUNCTION %I.%I()',
                trigger_row.table_schema,
                trigger_row.table_name,
                trigger_row.function_schema,
                trigger_row.function_name
        );
    END LOOP;
END
$$;
