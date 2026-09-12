-- One-way storage conversion, not a new dictionary version or content edit.
-- The old immutable plaintext digest, length and full coordinate remain the
-- authority. Never disable the published-version guard for maintenance.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION verified_push_dictionary_plaintext_conversion_v824(
    previous_payload BYTEA, replacement_payload BYTEA, project UUID,
    dictionary_type TEXT, subject_kind TEXT, subject UUID, revision BIGINT,
    content_digest TEXT, plaintext_sha256 TEXT, plaintext_bytes INTEGER
) RETURNS BOOLEAN LANGUAGE SQL IMMUTABLE STRICT AS $$
    SELECT substring(previous_payload FROM 1 FOR 5)=decode('5051444101','hex')
       AND plaintext_bytes BETWEEN 2 AND 4194304
       AND plaintext_sha256 ~ '^[0-9a-f]{64}$'
       AND content_digest ~ '^[0-9a-f]{64}$'
       AND octet_length(replacement_payload)=73+plaintext_bytes
       AND substring(replacement_payload FROM 1 FOR 73)=
           decode('5051444102','hex')
           || digest(convert_to(concat_ws('|','push-project-dictionary-artifact-v1',
                project::text,dictionary_type,subject_kind,subject::text,
                revision::text,content_digest),'UTF8'),'sha256')
           || decode(plaintext_sha256,'hex') || int4send(plaintext_bytes)
       AND encode(digest(substring(replacement_payload FROM 74),'sha256'),'hex')=plaintext_sha256;
$$;

CREATE OR REPLACE FUNCTION guard_push_project_dictionary_version_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='UPDATE'
       AND (to_jsonb(NEW)-'entries_payload') IS NOT DISTINCT FROM (to_jsonb(OLD)-'entries_payload')
       AND verified_push_dictionary_plaintext_conversion_v824(
            OLD.entries_payload,NEW.entries_payload,OLD.project_id,
            OLD.dictionary_type,'VERSION',OLD.id,OLD.version::bigint,
            OLD.content_digest,OLD.entries_plaintext_sha256,OLD.entries_plaintext_bytes)
    THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'Published project dictionary versions are immutable'
        USING ERRCODE='55000';
END;
$$;

REVOKE ALL ON FUNCTION verified_push_dictionary_plaintext_conversion_v824(
    BYTEA,BYTEA,UUID,TEXT,TEXT,UUID,BIGINT,TEXT,TEXT,INTEGER) FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION verified_push_dictionary_plaintext_conversion_v824(
            BYTEA,BYTEA,UUID,TEXT,TEXT,UUID,BIGINT,TEXT,TEXT,INTEGER) TO qa_runtime;
    END IF;
END $$;
