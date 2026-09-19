-- A project can be hard-deleted only after every project-scoped relation has
-- been checked.  Historical tables were not uniformly declared with a direct
-- FK to test_case_projects, so an ordinary count has a write-after-check race.
--
-- UUID project_id columns receive a direct, NOT VALID FK: existing rows are
-- preserved untouched, while every new write is fenced by PostgreSQL.  Text
-- project_id columns can also hold non-catalog scope names.  Their guard is
-- deliberately conditional: a value that is a project UUID must reference the
-- catalog row; a non-UUID scope value remains outside this project catalog.
-- The deletion registry recognizes only these exact database guards (or a
-- direct FK), and fails closed for every other relation/type.

SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '10min';

DO $project_reference_parent_v874$
BEGIN
    IF to_regclass('public.test_case_projects') IS NULL THEN
        RAISE EXCEPTION
            'test_case_projects is required before project reference fencing';
    END IF;
END;
$project_reference_parent_v874$;

CREATE OR REPLACE FUNCTION public.project_reference_uuid_v874(value TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
AS $project_reference_uuid_v874$
BEGIN
    IF value IS NULL OR btrim(value) = '' THEN
        RETURN NULL;
    END IF;

    RETURN btrim(value)::UUID;
EXCEPTION
    WHEN invalid_text_representation THEN
        RETURN NULL;
END;
$project_reference_uuid_v874$;

CREATE OR REPLACE FUNCTION public.guard_project_reference_v874()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $guard_project_reference_v874$
DECLARE
    referenced_project_id UUID;
BEGIN
    IF NEW.project_id IS NULL THEN
        RETURN NEW;
    END IF;

    referenced_project_id := public.project_reference_uuid_v874(
        NEW.project_id::TEXT
    );
    IF referenced_project_id IS NULL THEN
        RETURN NEW;
    END IF;

    PERFORM 1
      FROM public.test_case_projects project
     WHERE project.id = referenced_project_id
     FOR KEY SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'project_id does not reference an existing project'
            USING ERRCODE = '23503';
    END IF;

    RETURN NEW;
END;
$guard_project_reference_v874$;

CREATE OR REPLACE FUNCTION public.guard_project_delete_references_v874()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $guard_project_delete_references_v874$
DECLARE
    reference_column RECORD;
    parent_id_attribute SMALLINT;
    has_reference BOOLEAN;
BEGIN
    SELECT attribute.attnum
      INTO parent_id_attribute
      FROM pg_catalog.pg_attribute attribute
     WHERE attribute.attrelid = 'public.test_case_projects'::REGCLASS
       AND attribute.attname = 'id'
       AND NOT attribute.attisdropped;

    IF parent_id_attribute IS NULL THEN
        RAISE EXCEPTION 'test_case_projects.id is required for project deletion';
    END IF;

    FOR reference_column IN
        SELECT relation.oid AS relation_oid,
               namespace.nspname AS table_schema,
               relation.relname AS table_name,
               relation.relkind AS relation_kind,
               attribute.attnum AS column_number,
               data_type.typname AS type_name,
               EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_constraint foreign_key
                    WHERE foreign_key.contype = 'f'
                      AND foreign_key.conrelid = relation.oid
                      AND foreign_key.confrelid =
                              'public.test_case_projects'::REGCLASS
                      AND foreign_key.conkey =
                              ARRAY[attribute.attnum]::SMALLINT[]
                      AND foreign_key.confkey =
                              ARRAY[parent_id_attribute]::SMALLINT[]
               ) AS has_direct_project_fk,
               EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_trigger trigger_row
                     JOIN pg_catalog.pg_proc guard_function
                       ON guard_function.oid = trigger_row.tgfoid
                     JOIN pg_catalog.pg_namespace function_namespace
                       ON function_namespace.oid = guard_function.pronamespace
                    WHERE trigger_row.tgrelid = relation.oid
                      AND NOT trigger_row.tgisinternal
                      AND trigger_row.tgenabled IN ('O', 'A')
                      AND trigger_row.tgname =
                              'trg_project_reference_v874_' || relation.oid::TEXT
                      AND function_namespace.nspname = 'public'
                      AND guard_function.proname =
                              'guard_project_reference_v874'
                      AND trigger_row.tgnargs = 0
                      AND trigger_row.tgqual IS NULL
                      AND trigger_row.tgtype = 23
                      AND cardinality(trigger_row.tgattr) = 1
                      AND trigger_row.tgattr[0] = attribute.attnum
               ) AS has_text_project_guard
          FROM pg_catalog.pg_class relation
          JOIN pg_catalog.pg_namespace namespace
            ON namespace.oid = relation.relnamespace
          JOIN pg_catalog.pg_attribute attribute
            ON attribute.attrelid = relation.oid
           AND attribute.attname = 'project_id'
           AND NOT attribute.attisdropped
          LEFT JOIN pg_catalog.pg_type data_type
            ON data_type.oid = attribute.atttypid
         WHERE namespace.nspname = 'public'
           AND relation.relkind IN ('r', 'p', 'f')
           AND relation.oid <> 'public.test_case_projects'::REGCLASS
           AND NOT EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_inherits inheritance
                    WHERE inheritance.inhrelid = relation.oid
               )
         ORDER BY namespace.nspname, relation.relname
    LOOP
        IF reference_column.relation_kind NOT IN ('r', 'p')
           OR reference_column.type_name IS NULL
           OR reference_column.type_name NOT IN ('uuid', 'text', 'varchar', 'bpchar')
           OR (reference_column.type_name = 'uuid'
               AND NOT reference_column.has_direct_project_fk)
           OR (reference_column.type_name IN ('text', 'varchar', 'bpchar')
               AND NOT reference_column.has_text_project_guard) THEN
            RAISE EXCEPTION 'project deletion is unavailable for an unguarded project relation'
                USING ERRCODE = '23503';
        END IF;

        IF reference_column.type_name = 'uuid' THEN
            EXECUTE format(
                'SELECT EXISTS ('
                || 'SELECT 1 FROM %I.%I WHERE %I = $1'
                || ')',
                reference_column.table_schema,
                reference_column.table_name,
                'project_id'
            )
            INTO has_reference
            USING OLD.id;
        ELSE
            EXECUTE format(
                'SELECT EXISTS ('
                || 'SELECT 1 FROM %I.%I '
                || 'WHERE public.project_reference_uuid_v874(%I::TEXT) = $1'
                || ')',
                reference_column.table_schema,
                reference_column.table_name,
                'project_id'
            )
            INTO has_reference
            USING OLD.id;
        END IF;

        IF has_reference THEN
            RAISE EXCEPTION 'project still has guarded references'
                USING ERRCODE = '23503';
        END IF;
    END LOOP;

    RETURN OLD;
END;
$guard_project_delete_references_v874$;

DROP TRIGGER IF EXISTS trg_project_delete_reference_fence_v874
    ON public.test_case_projects;

CREATE TRIGGER trg_project_delete_reference_fence_v874
    BEFORE DELETE ON public.test_case_projects
    FOR EACH ROW EXECUTE FUNCTION public.guard_project_delete_references_v874();

DO $project_reference_fence_v874$
DECLARE
    reference_column RECORD;
    parent_id_attribute SMALLINT;
    constraint_name TEXT;
    index_name TEXT;
    trigger_name TEXT;
BEGIN
    SELECT attribute.attnum
      INTO parent_id_attribute
      FROM pg_catalog.pg_attribute attribute
     WHERE attribute.attrelid = 'public.test_case_projects'::REGCLASS
       AND attribute.attname = 'id'
       AND NOT attribute.attisdropped;

    IF parent_id_attribute IS NULL THEN
        RAISE EXCEPTION 'test_case_projects.id is required before project reference fencing';
    END IF;

    FOR reference_column IN
        SELECT relation.oid AS relation_oid,
               namespace.nspname AS table_schema,
               relation.relname AS table_name,
               attribute.attnum AS column_number,
               data_type.typname AS type_name,
               EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_constraint foreign_key
                    WHERE foreign_key.contype = 'f'
                      AND foreign_key.conrelid = relation.oid
                      AND foreign_key.confrelid =
                              'public.test_case_projects'::REGCLASS
                      AND foreign_key.conkey =
                              ARRAY[attribute.attnum]::SMALLINT[]
                      AND foreign_key.confkey =
                              ARRAY[parent_id_attribute]::SMALLINT[]
               ) AS has_direct_project_fk,
               EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_index index_row
                    WHERE index_row.indrelid = relation.oid
                      AND index_row.indisvalid
                      AND index_row.indisready
                      AND index_row.indpred IS NULL
                      AND index_row.indexprs IS NULL
                      AND index_row.indkey[0] = attribute.attnum
               ) AS has_project_index,
               EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_trigger trigger_row
                     JOIN pg_catalog.pg_proc guard_function
                       ON guard_function.oid = trigger_row.tgfoid
                     JOIN pg_catalog.pg_namespace function_namespace
                       ON function_namespace.oid = guard_function.pronamespace
                    WHERE trigger_row.tgrelid = relation.oid
                      AND NOT trigger_row.tgisinternal
                      AND trigger_row.tgenabled IN ('O', 'A')
                      AND trigger_row.tgname =
                              'trg_project_reference_v874_' || relation.oid::TEXT
                      AND function_namespace.nspname = 'public'
                      AND guard_function.proname =
                              'guard_project_reference_v874'
                      AND trigger_row.tgnargs = 0
                      AND trigger_row.tgqual IS NULL
                      AND trigger_row.tgtype = 23
                      AND cardinality(trigger_row.tgattr) = 1
                      AND trigger_row.tgattr[0] = attribute.attnum
               ) AS has_text_project_guard
          FROM pg_catalog.pg_class relation
          JOIN pg_catalog.pg_namespace namespace
            ON namespace.oid = relation.relnamespace
          JOIN pg_catalog.pg_attribute attribute
            ON attribute.attrelid = relation.oid
           AND attribute.attname = 'project_id'
           AND NOT attribute.attisdropped
          JOIN pg_catalog.pg_type data_type
            ON data_type.oid = attribute.atttypid
         WHERE namespace.nspname = 'public'
           AND relation.relkind IN ('r', 'p')
           AND relation.oid <> 'public.test_case_projects'::REGCLASS
           AND NOT EXISTS (
                   SELECT 1
                     FROM pg_catalog.pg_inherits inheritance
                    WHERE inheritance.inhrelid = relation.oid
               )
           AND data_type.typname IN ('uuid', 'text', 'varchar', 'bpchar')
         ORDER BY namespace.nspname, relation.relname
    LOOP
        index_name := 'ix_project_reference_v874_' ||
                reference_column.relation_oid::TEXT;

        IF reference_column.type_name = 'uuid' THEN
            IF NOT reference_column.has_direct_project_fk THEN
                constraint_name := 'fk_project_reference_v874_' ||
                        reference_column.relation_oid::TEXT;
                EXECUTE format(
                    'ALTER TABLE %I.%I ADD CONSTRAINT %I '
                    || 'FOREIGN KEY (%I) REFERENCES public.test_case_projects(id) '
                    || 'ON DELETE RESTRICT NOT VALID',
                    reference_column.table_schema,
                    reference_column.table_name,
                    constraint_name,
                    'project_id'
                );
            END IF;

            IF NOT reference_column.has_project_index THEN
                EXECUTE format(
                    'CREATE INDEX %I ON %I.%I (%I)',
                    index_name,
                    reference_column.table_schema,
                    reference_column.table_name,
                    'project_id'
                );
            END IF;
        ELSE
            IF NOT reference_column.has_text_project_guard THEN
                trigger_name := 'trg_project_reference_v874_' ||
                        reference_column.relation_oid::TEXT;
                EXECUTE format(
                    'CREATE TRIGGER %I BEFORE INSERT OR UPDATE OF %I ON %I.%I '
                    || 'FOR EACH ROW EXECUTE FUNCTION '
                    || 'public.guard_project_reference_v874()',
                    trigger_name,
                    'project_id',
                    reference_column.table_schema,
                    reference_column.table_name
                );
            END IF;

            IF to_regclass('public.' || index_name) IS NULL THEN
                EXECUTE format(
                    'CREATE INDEX %I ON %I.%I '
                    || '(public.project_reference_uuid_v874(%I::TEXT)) '
                    || 'WHERE %I IS NOT NULL',
                    index_name,
                    reference_column.table_schema,
                    reference_column.table_name,
                    'project_id',
                    'project_id'
                );
            END IF;
        END IF;
    END LOOP;
END;
$project_reference_fence_v874$;
