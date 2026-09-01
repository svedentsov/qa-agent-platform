-- Main /chat post-deploy verification (PostgreSQL, read-only).
--
-- Run with psql variables captured from the UI/network evidence:
--   psql "$APP_DB_URL" \
--     -v session_id='00000000-0000-0000-0000-000000000000' \
--     -v marker='CHAT-LIMIT-E2E-20260829T120000Z-' \
--     -v expected_chars='4132' \
--     -v expected_bytes='8232' \
--     -f chat-main-post-deploy-read-only.sql
--
-- expected_bytes must be taken from TextEncoder().encode(payload).length for the exact
-- browser payload. This script never inserts, updates or deletes data.

\set ON_ERROR_STOP on

\if :{?session_id}
\else
  \echo 'Missing required psql variable: session_id'
  \quit 2
\endif
\if :{?marker}
\else
  \echo 'Missing required psql variable: marker'
  \quit 2
\endif
\if :{?expected_chars}
\else
  \echo 'Missing required psql variable: expected_chars'
  \quit 2
\endif
\if :{?expected_bytes}
\else
  \echo 'Missing required psql variable: expected_bytes'
  \quit 2
\endif

BEGIN TRANSACTION READ ONLY;

-- 1. Exact persisted USER row and storage dimensions.
WITH params AS (
    SELECT :'session_id'::uuid AS session_id,
           :'marker'::text AS marker,
           :'expected_chars'::integer AS expected_chars,
           :'expected_bytes'::integer AS expected_bytes
), target AS (
    SELECT message.*,
           char_length(message.content) AS stored_chars,
           octet_length(message.content) AS stored_bytes,
           encode(digest(convert_to(message.content, 'UTF8'), 'sha256'), 'hex') AS content_sha256
      FROM chat_messages message
      JOIN params ON params.session_id = message.session_id
     WHERE message.role = 'USER'
       AND position(params.marker IN message.content) > 0
)
SELECT target.id AS user_message_id,
       target.session_id,
       target.branch_id,
       target.turn_id,
       target.created_at,
       target.stored_chars,
       target.stored_bytes,
       target.content_sha256,
       target.turn_id = target.id AS user_turn_shape_ok,
       target.stored_chars = params.expected_chars AS exact_character_length_ok,
       target.stored_bytes = params.expected_bytes AS exact_utf8_byte_length_ok
  FROM target
 CROSS JOIN params
 ORDER BY target.created_at DESC, target.id DESC;

-- 2. One and only one durable USER row must contain the unique marker.
WITH params AS (
    SELECT :'session_id'::uuid AS session_id,
           :'marker'::text AS marker,
           :'expected_chars'::integer AS expected_chars,
           :'expected_bytes'::integer AS expected_bytes
), target AS (
    SELECT message.*
      FROM chat_messages message
      JOIN params ON params.session_id = message.session_id
     WHERE message.role = 'USER'
       AND position(params.marker IN message.content) > 0
)
SELECT count(target.id) AS matching_user_rows,
       count(target.id) = 1 AS unique_marker_row_ok,
       count(target.id) FILTER (
           WHERE char_length(target.content) = params.expected_chars
             AND octet_length(target.content) = params.expected_bytes
       ) = 1 AS exact_storage_ok
  FROM params
  LEFT JOIN target ON TRUE
 GROUP BY params.expected_chars, params.expected_bytes;

-- 3. Durable turn lineage. A completed turn normally has one ASSISTANT child; a provider
-- failure may legitimately have zero, but there must never be more than one active child.
WITH params AS (
    SELECT :'session_id'::uuid AS session_id,
           :'marker'::text AS marker
), target AS (
    SELECT message.*
      FROM chat_messages message
      JOIN params ON params.session_id = message.session_id
     WHERE message.role = 'USER'
       AND position(params.marker IN message.content) > 0
     ORDER BY message.created_at DESC, message.id DESC
     LIMIT 1
)
SELECT target.id AS user_message_id,
       target.branch_id,
       count(assistant.id) AS assistant_rows_for_turn,
       count(assistant.id) <= 1 AS no_duplicate_assistant_row_ok,
       bool_and(
           assistant.id IS NULL
           OR (assistant.parent_id = target.id
               AND assistant.turn_id = target.id
               AND assistant.branch_id = target.branch_id)
       ) AS lineage_ok
  FROM target
  LEFT JOIN agent_active_chat_messages assistant
    ON assistant.session_id = target.session_id
   AND assistant.role = 'ASSISTANT'
   AND assistant.turn_id = target.id
 GROUP BY target.id, target.branch_id;

-- 4. Server-authoritative prior active-branch messages. These are the rows against which the
-- browser request history must be compared. Transport order is oldest -> newest. The UI must
-- send at most the last ten rows and must not include the current target USER row.
WITH params AS (
    SELECT :'session_id'::uuid AS session_id,
           :'marker'::text AS marker
), target AS (
    SELECT message.*
      FROM agent_active_chat_messages message
      JOIN params ON params.session_id = message.session_id
     WHERE message.role = 'USER'
       AND position(params.marker IN message.content) > 0
     ORDER BY message.created_at DESC, message.id DESC
     LIMIT 1
), ranked_prior AS (
    SELECT prior.*,
           row_number() OVER (ORDER BY prior.created_at DESC, prior.id DESC) AS newest_rank
      FROM agent_active_chat_messages prior
      CROSS JOIN target
     WHERE prior.session_id = target.session_id
       AND (prior.created_at, prior.id) < (target.created_at, target.id)
), transport_window AS (
    SELECT *
      FROM ranked_prior
     WHERE newest_rank <= 10
), expected_history AS (
    SELECT *
      FROM transport_window
     WHERE content IS NOT NULL
       AND btrim(content) <> ''
)
SELECT row_number() OVER (ORDER BY created_at, id) AS history_position,
       id AS message_id,
       role,
       char_length(content) AS content_chars,
       octet_length(content) AS content_bytes,
       encode(digest(convert_to(content, 'UTF8'), 'sha256'), 'hex') AS content_sha256,
       left(regexp_replace(content, E'[\\n\\r\\t]+', ' ', 'g'), 80) AS content_preview
  FROM expected_history
 ORDER BY created_at, id;

-- 5. Compact pass/fail summary for the history cap. HTTP de-duplication itself is provable only
-- from the captured request body because raw request.history is intentionally not persisted.
WITH params AS (
    SELECT :'session_id'::uuid AS session_id,
           :'marker'::text AS marker
), target AS (
    SELECT message.*
      FROM agent_active_chat_messages message
      JOIN params ON params.session_id = message.session_id
     WHERE message.role = 'USER'
       AND position(params.marker IN message.content) > 0
     ORDER BY message.created_at DESC, message.id DESC
     LIMIT 1
), prior AS (
    SELECT prior.*
      FROM agent_active_chat_messages prior
      CROSS JOIN target
     WHERE prior.session_id = target.session_id
       AND (prior.created_at, prior.id) < (target.created_at, target.id)
), same_content AS (
    SELECT count(*) AS duplicate_content_rows
      FROM chat_messages message
      CROSS JOIN target
     WHERE message.session_id = target.session_id
       AND message.role = 'USER'
       AND message.content = target.content
)
SELECT (SELECT count(*) FROM prior) AS total_prior_active_messages,
       least((SELECT count(*) FROM prior), 10::bigint) AS maximum_transport_history_rows,
       (SELECT duplicate_content_rows FROM same_content) AS durable_rows_with_exact_current_content,
       (SELECT duplicate_content_rows FROM same_content) = 1 AS no_durable_current_query_duplicate_ok;

ROLLBACK;
