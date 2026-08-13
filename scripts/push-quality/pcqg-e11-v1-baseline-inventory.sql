\set ON_ERROR_STOP on
\pset pager off
\pset format unaligned
\pset fieldsep '|'

-- PCQG-E11 read-only characterization inventory.
-- This script deliberately emits identifiers and digests, never prompt text,
-- provider payloads, credentials, or user content.

\echo e11_environment
select current_database(),
       current_setting('server_version'),
       (
           select version
           from flyway_schema_history
           where success
           order by installed_rank desc
           limit 1
       ) as latest_successful_flyway_version;

\echo e11_template_summary
with candidates as (
    select d.evaluator_code,
           d.family_code,
           d.lifecycle_state,
           'CURRENT'::text as pin_role,
           d.current_version_id as version_id
    from push_evaluator_template_definitions d
    where d.current_version_id is not null
    union all
    select d.evaluator_code,
           d.family_code,
           d.lifecycle_state,
           'PRODUCTION'::text,
           d.production_version_id
    from push_evaluator_template_definitions d
    where d.production_version_id is not null
), resolved as (
    select c.*,
           v.version_number,
           v.prompt_digest,
           v.runtime_configuration_json ->> 'mechanism' as mechanism,
           v.runtime_configuration_json #>> '{output,schemaVersion}'
               as output_schema_version
    from candidates c
    join push_evaluator_template_versions v on v.id = c.version_id
    where v.runtime_configuration_json ->> 'mechanism'
        in ('LLM', 'HYBRID')
)
select count(*) as pin_count,
       count(distinct version_id) as exact_version_count,
       count(distinct evaluator_code) as evaluator_count,
       count(*) filter (where lifecycle_state = 'ACTIVE') / 2
           as active_evaluator_count,
       count(*) filter (where lifecycle_state = 'DRAFT') / 2
           as draft_evaluator_count,
       count(*) filter (
           where output_schema_version = 'configurable-evaluator-v1'
       ) as v1_pin_count
from resolved;

\echo e11_template_exact_versions
select d.evaluator_code,
       d.family_code,
       d.lifecycle_state,
       v.id as version_id,
       v.version_number,
       v.prompt_digest,
       v.runtime_configuration_json ->> 'mechanism' as mechanism,
       v.runtime_configuration_json #>> '{output,schemaVersion}'
           as output_schema_version
from push_evaluator_template_definitions d
join push_evaluator_template_versions v on v.id = d.production_version_id
order by d.evaluator_code;

\echo e11_active_project_version_summary
with candidates as (
    select d.project_id,
           d.evaluator_code,
           d.ownership_kind,
           'CURRENT'::text as pin_role,
           pd.current_version_id as version_id
    from push_evaluator_definitions d
    join push_evaluator_prompt_definitions pd
      using (project_id, evaluator_code)
    where d.lifecycle_state = 'ACTIVE'
      and pd.current_version_id is not null
    union all
    select d.project_id,
           d.evaluator_code,
           d.ownership_kind,
           'PRODUCTION'::text,
           pd.production_version_id
    from push_evaluator_definitions d
    join push_evaluator_prompt_definitions pd
      using (project_id, evaluator_code)
    where d.lifecycle_state = 'ACTIVE'
      and pd.production_version_id is not null
), resolved as (
    select c.*,
           pv.version_number,
           pv.prompt_digest,
           pv.output_schema_version,
           pv.runtime_configuration_json ->> 'mechanism' as mechanism,
           pv.quality_state
    from candidates c
    join push_evaluator_prompt_versions pv
      on pv.project_id = c.project_id and pv.id = c.version_id
    where pv.runtime_configuration_json ->> 'mechanism'
        in ('LLM', 'HYBRID')
)
select count(*) as pin_count,
       count(distinct (project_id, version_id)) as exact_version_count,
       count(distinct project_id) as project_count,
       count(distinct evaluator_code) as evaluator_code_count,
       count(*) filter (where ownership_kind = 'PROJECT')
           as project_owned_pin_count,
       count(distinct (project_id, version_id)) filter (
           where output_schema_version = 'configurable-evaluator-v1'
       ) as v1_exact_version_count
from resolved;

\echo e11_active_project_exact_versions
with candidates as (
    select d.project_id,
           d.evaluator_code,
           d.family_code,
           d.ownership_kind,
           'CURRENT'::text as pin_role,
           pd.current_version_id as version_id
    from push_evaluator_definitions d
    join push_evaluator_prompt_definitions pd
      using (project_id, evaluator_code)
    where d.lifecycle_state = 'ACTIVE'
      and pd.current_version_id is not null
    union all
    select d.project_id,
           d.evaluator_code,
           d.family_code,
           d.ownership_kind,
           'PRODUCTION'::text,
           pd.production_version_id
    from push_evaluator_definitions d
    join push_evaluator_prompt_definitions pd
      using (project_id, evaluator_code)
    where d.lifecycle_state = 'ACTIVE'
      and pd.production_version_id is not null
)
select c.project_id,
       c.evaluator_code,
       c.family_code,
       c.ownership_kind,
       c.pin_role,
       pv.id as version_id,
       pv.version_number,
       pv.prompt_digest,
       pv.output_schema_version,
       pv.runtime_configuration_json ->> 'mechanism' as mechanism,
       pv.quality_state
from candidates c
join push_evaluator_prompt_versions pv
  on pv.project_id = c.project_id and pv.id = c.version_id
where pv.runtime_configuration_json ->> 'mechanism' in ('LLM', 'HYBRID')
order by c.project_id, c.evaluator_code, c.pin_role, pv.id;

\echo e11_publication_pin_summary
with bindings as (
    select p.id as publication_id,
           p.project_id,
           p.profile_id,
           p.profile_version,
           (binding ->> 'evaluatorVersionId')::uuid as version_id,
           binding ->> 'evaluatorCode' as evaluator_code,
           binding #>> '{executionConfiguration,mechanism}' as mechanism,
           binding #>> '{executionConfiguration,output,schemaVersion}'
               as output_schema_version
    from push_evaluator_profile_publications p
    cross join lateral jsonb_array_elements(
        p.evaluator_bindings_json
    ) binding
)
select count(*) as binding_count,
       count(distinct publication_id) as publication_count,
       count(distinct version_id) as exact_version_count,
       count(distinct evaluator_code) as evaluator_code_count,
       count(*) filter (
           where output_schema_version = 'configurable-evaluator-v1'
       ) as v1_binding_count
from bindings
where mechanism in ('LLM', 'HYBRID');

\echo e11_publication_exact_pins
select p.id as publication_id,
       p.project_id,
       p.profile_id,
       p.profile_version,
       binding ->> 'evaluatorCode' as evaluator_code,
       binding ->> 'evaluatorVersionId' as evaluator_version_id,
       binding ->> 'evaluatorVersion' as evaluator_version,
       binding ->> 'promptDigest' as prompt_digest,
       binding #>> '{executionConfiguration,mechanism}' as mechanism,
       binding #>> '{executionConfiguration,output,schemaVersion}'
           as output_schema_version
from push_evaluator_profile_publications p
cross join lateral jsonb_array_elements(p.evaluator_bindings_json) binding
where binding #>> '{executionConfiguration,mechanism}' in ('LLM', 'HYBRID')
order by p.project_id, p.profile_id, p.profile_version, evaluator_code;

\echo e11_historical_v1_result_summary
with results as (
    select r.id as row_evaluation_id,
           r.source_run_id,
           result
    from push_row_evaluations r
    cross join lateral jsonb_array_elements(
        coalesce(
            r.display_metrics_json -> 'evaluatorResults',
            '[]'::jsonb
        )
    ) result
)
select result ->> 'resultSchemaVersion' as result_schema_version,
       count(*) as envelope_count,
       count(distinct row_evaluation_id) as row_evaluation_count,
       count(distinct source_run_id) as run_count,
       count(*) filter (where result ->> 'status' = 'COMPLETED')
           as completed_count,
       count(*) filter (where result ->> 'score' is null)
           as unscored_count
from results
group by result ->> 'resultSchemaVersion'
order by result_schema_version;
