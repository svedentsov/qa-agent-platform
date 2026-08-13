[CmdletBinding()]
param(
    [ValidatePattern('^[0-9a-fA-F-]{36}$')]
    [string]$BootstrapProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$CalibrationRoot = '.codex-tmp\pcqg-e11\calibration-runs',
    [string]$JsonOutput = 'docs\plans\push-content-quality-gate\48zs-final-numeric-v2-cutover-matrix.json',
    [string]$MarkdownOutput = 'docs\plans\push-content-quality-gate\48zs-final-numeric-v2-cutover-matrix.md'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Assert-Condition {
    param(
        [Parameter(Mandatory)][bool]$Condition,
        [Parameter(Mandatory)][string]$Message
    )
    if (-not $Condition) {
        throw $Message
    }
}

function Test-HasProperty {
    param(
        [Parameter(Mandatory)]$Value,
        [Parameter(Mandatory)][string]$Name
    )
    return $null -ne $Value.PSObject.Properties[$Name]
}

function New-InvalidOutputCase {
    param(
        [Parameter(Mandatory)][string]$ScoreScaleMode
    )
    if ($ScoreScaleMode -eq 'BINARY') {
        return [ordered]@{
            caseId = 'INVALID_BINARY_MIDPOINT'
            responseJson = '{"results":[{"score":0.5,"reason":"Invalid binary midpoint.","evidence":[]}]}'
            expectedViolation = 'EVALUATOR_SCORE_NOT_ALLOWED'
            executableContract = 'PushSemanticTaskOutputDecoderTest#rejectsNonEndpointScoreForABinaryEvaluator'
        }
    }
    Assert-Condition ($ScoreScaleMode -eq 'CONTINUOUS') `
        "Unsupported score scale mode in invalid-output matrix: $ScoreScaleMode"
    return [ordered]@{
        caseId = 'INVALID_CONTINUOUS_OUT_OF_RANGE'
        responseJson = '{"results":[{"score":1.0001,"reason":"Invalid out-of-range score.","evidence":[]}]}'
        expectedViolation = 'EVALUATOR_SCORE_NOT_ALLOWED'
        executableContract = 'PushSemanticTaskOutputDecoderTest#rejectsOutOfRangeScoreForAContinuousEvaluator'
    }
}

$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$calibrationRootPath = (Resolve-Path (Join-Path $repositoryRoot $CalibrationRoot)).Path
$jsonOutputPath = Join-Path $repositoryRoot $JsonOutput
$markdownOutputPath = Join-Path $repositoryRoot $MarkdownOutput
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

$databaseUser = (& docker exec rag-postgres sh -lc 'printf %s "$POSTGRES_USER"').Trim()
$databaseName = (& docker exec rag-postgres sh -lc 'printf %s "$POSTGRES_DB"').Trim()
Assert-Condition (-not [string]::IsNullOrWhiteSpace($databaseUser)) 'Postgres user is unavailable.'
Assert-Condition (-not [string]::IsNullOrWhiteSpace($databaseName)) 'Postgres database is unavailable.'

$sql = @'
begin transaction read only;
with current_templates as (
    select
        d.evaluator_code,
        d.current_version_id,
        d.production_version_id,
        v.version_number,
        v.prompt_digest,
        v.content_digest,
        v.content_json,
        v.runtime_configuration_json,
        v.runtime_configuration_json #>> '{output,scoreScale,mode}' as score_scale_mode
    from push_evaluator_template_definitions d
    join push_evaluator_template_versions v on v.id = d.current_version_id
), active_llm_versions as (
    select
        d.project_id,
        d.evaluator_code,
        d.ownership_kind,
        pd.current_version_id,
        pd.production_version_id,
        pv.version_number,
        pv.prompt_digest,
        pv.source_template_version_id,
        pv.runtime_configuration_json
    from push_evaluator_definitions d
    join push_evaluator_prompt_definitions pd
      on pd.project_id = d.project_id
     and pd.evaluator_code = d.evaluator_code
    join push_evaluator_prompt_versions pv on pv.id = pd.current_version_id
    where d.lifecycle_state = 'ACTIVE'
      and pv.runtime_configuration_json ->> 'mechanism' = 'LLM'
), packaged_by_code as (
    select
        a.evaluator_code,
        count(*) as active_version_count,
        count(*) filter (where a.current_version_id <> a.production_version_id) as split_label_count,
        count(*) filter (
            where a.runtime_configuration_json #>> '{output,schemaVersion}' <> 'configurable-evaluator-score-v2'
               or a.runtime_configuration_json #>> '{output,scoreScale,scaleVersion}' <> 'push-evaluator-score-scale-v2'
        ) as non_numeric_count,
        count(*) filter (where a.prompt_digest <> t.prompt_digest) as prompt_digest_mismatch_count
    from active_llm_versions a
    join current_templates t using (evaluator_code)
    where a.ownership_kind = 'PACKAGED'
    group by a.evaluator_code
), bootstrap_project as (
    select a.*
    from active_llm_versions a
    where a.project_id = '__PROJECT_ID__'::uuid
      and a.ownership_kind = 'PACKAGED'
), reference_inputs as (
    select
        b.evaluator_code,
        i.value ->> 'referenceType' as reference_type,
        (i.value ->> 'referenceVersionId')::uuid as reference_version_id,
        (i.value ->> 'required')::boolean as required
    from bootstrap_project b
    cross join lateral jsonb_array_elements(b.runtime_configuration_json -> 'inputs') i(value)
    where i.value ->> 'source' = 'PROJECT_REFERENCE'
), reference_validation as (
    select
        count(*) as slot_count,
        count(distinct evaluator_code) as evaluator_count,
        count(*) filter (
            where not r.required
               or d.id is null
               or d.project_id <> '__PROJECT_ID__'::uuid
               or d.dictionary_type <> r.reference_type
               or d.status <> 'PUBLISHED'
        ) as invalid_slot_count
    from reference_inputs r
    left join push_project_dictionary_versions d on d.id = r.reference_version_id
), profile_validation as (
    select
        count(*) as publication_count,
        count(*) filter (
            where p.runtime_configuration_json #>> '{scorePolicy,scoreFormula,definition,schemaVersion}'
                  <> 'push-profile-score-formula-v2'
        ) as non_numeric_publication_count,
        coalesce(sum((select count(*) from jsonb_array_elements(p.evaluator_bindings_json))), 0) as binding_count,
        coalesce(sum((
            select count(*)
            from jsonb_array_elements(p.evaluator_bindings_json) b
            where b #>> '{executionConfiguration,output,schemaVersion}'
                  <> 'configurable-evaluator-score-v2'
               or b #>> '{executionConfiguration,output,scoreScale,scaleVersion}'
                  <> 'push-evaluator-score-scale-v2'
        )), 0) as non_numeric_binding_count
    from push_evaluator_profile_publications p
), purge as (
    select *
    from push_numeric_cutover_purge_manifests
    order by executed_at desc
    limit 1
), purge_artifacts as (
    select
        count(*) as artifact_count,
        count(*) filter (where deletion_state = 'DELETED') as deleted_count,
        count(*) filter (where deletion_state <> 'DELETED' or error_text is not null) as unresolved_count,
        count(*) filter (where artifact_kind = 'RUN_DIRECTORY') as run_directory_count,
        count(*) filter (
            where artifact_kind = 'RUN_DIRECTORY'
              and deletion_state = 'DELETED'
        ) as deleted_run_directory_count,
        count(*) filter (where artifact_kind = 'PROMPT_ARTIFACT') as prompt_artifact_count,
        count(*) filter (
            where artifact_kind = 'PROMPT_ARTIFACT'
              and deletion_state = 'DELETED'
        ) as deleted_prompt_artifact_count,
        encode(digest(convert_to(coalesce(string_agg(
            artifact_kind || '|' || project_id::text || '|'
                || coalesce(run_id::text, '') || '|'
                || coalesce(evaluator_code, '') || '|'
                || coalesce(artifact_id::text, '') || '|'
                || artifact_locator || '|'
                || coalesce(plaintext_sha256, '') || '|'
                || coalesce(plaintext_bytes::text, '') || '|'
                || deletion_state || '|'
                || coalesce(deleted_at::text, '') || '|'
                || coalesce(error_text, ''),
            E'\n' order by artifact_kind, artifact_locator
        ), ''), 'UTF8'), 'sha256'), 'hex') as ledger_sha256
    from push_numeric_cutover_purge_artifacts
    where purge_id = (select id from purge)
), matrix_rows as (
    select jsonb_build_object(
        'evaluatorCode', t.evaluator_code,
        'scoreScaleMode', t.score_scale_mode,
        'templateVersionId', t.current_version_id,
        'templateVersion', t.version_number,
        'templatePromptDigest', t.prompt_digest,
        'templateContentDigest', t.content_digest,
        'requiredReferenceTypes', coalesce(t.content_json -> 'requiredReferenceTypes', '[]'::jsonb),
        'bootstrapProjectVersionId', b.current_version_id,
        'bootstrapProjectVersion', b.version_number,
        'bootstrapProjectPromptDigest', b.prompt_digest,
        'bootstrapProjectSourceTemplateVersionId', b.source_template_version_id,
        'bootstrapProjectReferenceSlotCount', (
            select count(*) from reference_inputs r where r.evaluator_code = t.evaluator_code
        ),
        'activePackagedVersionCount', coalesce(pc.active_version_count, 0),
        'activePackagedSplitLabelCount', coalesce(pc.split_label_count, 0),
        'activePackagedNonNumericCount', coalesce(pc.non_numeric_count, 0),
        'activePackagedPromptDigestMismatchCount', coalesce(pc.prompt_digest_mismatch_count, 0)
    ) as row_json
    from current_templates t
    left join bootstrap_project b using (evaluator_code)
    left join packaged_by_code pc using (evaluator_code)
), custom_rows as (
    select jsonb_build_object(
        'projectId', a.project_id,
        'evaluatorCode', a.evaluator_code,
        'evaluatorVersionId', a.current_version_id,
        'evaluatorVersion', a.version_number,
        'promptDigest', a.prompt_digest,
        'scoreScaleMode', a.runtime_configuration_json #>> '{output,scoreScale,mode}',
        'splitLabels', a.current_version_id <> a.production_version_id,
        'numericV2',
            a.runtime_configuration_json #>> '{output,schemaVersion}' = 'configurable-evaluator-score-v2'
            and a.runtime_configuration_json #>> '{output,scoreScale,scaleVersion}' = 'push-evaluator-score-scale-v2'
    ) as row_json
    from active_llm_versions a
    where a.ownership_kind = 'PROJECT'
)
select jsonb_build_object(
    'schemaVersion', 'pcqg-e11-final-numeric-v2-cutover-matrix-v1',
    'databaseSnapshotAt', clock_timestamp(),
    'bootstrapProjectId', '__PROJECT_ID__',
    'flywayHead', (
        select version from flyway_schema_history where success order by installed_rank desc limit 1
    ),
    'invariants', jsonb_build_object(
        'templateCount', (select count(*) from current_templates),
        'binaryTemplateCount', (select count(*) from current_templates where score_scale_mode = 'BINARY'),
        'continuousTemplateCount', (select count(*) from current_templates where score_scale_mode = 'CONTINUOUS'),
        'templateSplitLabelCount', (select count(*) from current_templates where current_version_id <> production_version_id),
        'legacyTemplateVersionCount', (
            select count(*) from push_evaluator_template_versions
            where runtime_configuration_json #>> '{output,schemaVersion}' <> 'configurable-evaluator-score-v2'
        ),
        'legacyPromptVersionCount', (
            select count(*) from push_evaluator_prompt_versions
            where runtime_configuration_json #>> '{output,schemaVersion}' <> 'configurable-evaluator-score-v2'
        ),
        'activeLlmVersionCount', (select count(*) from active_llm_versions),
        'activePackagedLlmVersionCount', (select count(*) from active_llm_versions where ownership_kind = 'PACKAGED'),
        'activeProjectLlmVersionCount', (select count(*) from active_llm_versions where ownership_kind = 'PROJECT'),
        'activeLlmSplitLabelCount', (select count(*) from active_llm_versions where current_version_id <> production_version_id),
        'activeLlmNonNumericCount', (
            select count(*) from active_llm_versions
            where runtime_configuration_json #>> '{output,schemaVersion}' <> 'configurable-evaluator-score-v2'
               or runtime_configuration_json #>> '{output,scoreScale,scaleVersion}' <> 'push-evaluator-score-scale-v2'
        ),
        'activePackagedPromptDigestMismatchCount', (
            select coalesce(sum(prompt_digest_mismatch_count), 0) from packaged_by_code
        ),
        'bootstrapProjectVersionCount', (select count(*) from bootstrap_project),
        'referenceAwareEvaluatorCount', (select evaluator_count from reference_validation),
        'referenceSlotCount', (select slot_count from reference_validation),
        'invalidReferenceSlotCount', (select invalid_slot_count from reference_validation),
        'publishedProfileCount', (select publication_count from profile_validation),
        'publishedProfileBindingCount', (select binding_count from profile_validation),
        'nonNumericPublishedProfileCount', (select non_numeric_publication_count from profile_validation),
        'nonNumericPublishedProfileBindingCount', (select non_numeric_binding_count from profile_validation),
        'categoricalExecutionAttemptCountAfterCutover', (
            select count(*) from push_semantic_stage_attempts
            where started_at >= (select executed_at from purge)
              and output_schema_version <> 'configurable-evaluator-score-v2'
        )
    ),
    'purgeManifest', (
        select to_jsonb(purge) || jsonb_build_object(
            'artifactCount', purge_artifacts.artifact_count,
            'artifactDeletedCount', purge_artifacts.deleted_count,
            'artifactUnresolvedCount', purge_artifacts.unresolved_count,
            'runDirectoryCount', purge_artifacts.run_directory_count,
            'deletedRunDirectoryCount', purge_artifacts.deleted_run_directory_count,
            'promptArtifactCount', purge_artifacts.prompt_artifact_count,
            'deletedPromptArtifactCount', purge_artifacts.deleted_prompt_artifact_count,
            'artifactLedgerSha256', purge_artifacts.ledger_sha256
        )
        from purge cross join purge_artifacts
    ),
    'bootstrapEvaluators', (select jsonb_agg(row_json order by row_json ->> 'evaluatorCode') from matrix_rows),
    'projectEvaluators', (select jsonb_agg(row_json order by row_json ->> 'evaluatorCode') from custom_rows)
);
rollback;
'@
$sql = $sql.Replace('__PROJECT_ID__', $BootstrapProjectId)
$rawOutput = & docker exec rag-postgres psql -U $databaseUser -d $databaseName `
    -X -q -A -t -v ON_ERROR_STOP=1 -c $sql
if ($LASTEXITCODE -ne 0) {
    throw 'Read-only cutover inventory query failed.'
}
$snapshotJson = ($rawOutput -join "`n").Trim()
$snapshot = $snapshotJson | ConvertFrom-Json

$ledgerRunKeys = @(& docker exec rag-postgres psql -U $databaseUser -d $databaseName `
    -X -q -A -t -v ON_ERROR_STOP=1 -c (
        "select project_id::text || '/' || run_id::text " +
        "from push_numeric_cutover_purge_artifacts " +
        "where purge_id = (select id from push_numeric_cutover_purge_manifests " +
        "order by executed_at desc limit 1) and artifact_kind = 'RUN_DIRECTORY' " +
        "order by project_id, run_id"
    )) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
if ($LASTEXITCODE -ne 0) {
    throw 'Exact purge run-directory inventory query failed.'
}

$semanticDirectoryKeys = @(& docker exec rag-app sh -lc (
    "if [ -d /app/state/pushquality/projects ]; then " +
    "find /app/state/pushquality/projects -mindepth 3 -maxdepth 3 " +
    "-type d -path '*/runs/*' -printf '%P\n'; fi"
)) | ForEach-Object { $_ -replace '/runs/', '/' }
if ($LASTEXITCODE -ne 0) {
    throw 'Semantic run-directory inventory failed.'
}

$sourceDirectoryKeys = @(& docker exec rag-app sh -lc (
    "if [ -d /app/state/pushquality ]; then " +
    "find /app/state/pushquality -mindepth 2 -maxdepth 2 -type d -printf '%P\n'; fi"
)) | Where-Object {
    $_ -match '^[0-9a-f-]{36}/[0-9a-f-]{36}$'
}
if ($LASTEXITCODE -ne 0) {
    throw 'Source run-directory inventory failed.'
}

$semanticDirectorySet = New-Object 'System.Collections.Generic.HashSet[string]' `
    ([StringComparer]::Ordinal)
foreach ($key in $semanticDirectoryKeys) {
    [void]$semanticDirectorySet.Add([string]$key)
}
$sourceDirectorySet = New-Object 'System.Collections.Generic.HashSet[string]' `
    ([StringComparer]::Ordinal)
foreach ($key in $sourceDirectoryKeys) {
    [void]$sourceDirectorySet.Add([string]$key)
}
$remainingSemanticRunKeys = @($ledgerRunKeys | Where-Object {
    $semanticDirectorySet.Contains([string]$_)
})
$remainingSourceRunKeys = @($ledgerRunKeys | Where-Object {
    $sourceDirectorySet.Contains([string]$_)
})
$snapshot.purgeManifest | Add-Member -NotePropertyName physicalRunDirectoryProof `
    -NotePropertyValue ([ordered]@{
        ledgerRunDirectoryCount = $ledgerRunKeys.Count
        currentSemanticRunDirectoryCount = $semanticDirectoryKeys.Count
        currentSourceRunDirectoryCount = $sourceDirectoryKeys.Count
        legacySemanticRunDirectoryRemainingCount = $remainingSemanticRunKeys.Count
        legacySourceRunDirectoryRemainingCount = $remainingSourceRunKeys.Count
    })

$calibrationByVersion = @{}
Get-ChildItem -LiteralPath $calibrationRootPath -Directory | ForEach-Object {
    $summaryPath = Join-Path $_.FullName 'summary.json'
    if (-not (Test-Path -LiteralPath $summaryPath)) {
        return
    }
    try {
        $summary = [IO.File]::ReadAllText($summaryPath, [Text.Encoding]::UTF8) |
            ConvertFrom-Json
    } catch {
        return
    }
    if (-not (Test-HasProperty -Value $summary -Name 'caseResults')) {
        return
    }
    foreach ($result in @($summary.caseResults)) {
        if ($null -eq $result -or
            -not (Test-HasProperty -Value $result -Name 'passed') -or
            -not (Test-HasProperty -Value $result -Name 'modelCallCount') -or
            -not [bool]$result.passed -or
            [int]$result.modelCallCount -ne 3) {
            continue
        }
        $versionId = [string]$result.evaluatorVersionId
        if ([string]::IsNullOrWhiteSpace($versionId)) {
            continue
        }
        $resultRunIds = if (Test-HasProperty -Value $result -Name 'runIds') {
            @($result.runIds | ForEach-Object { [string]$_ })
        } elseif (Test-HasProperty -Value $result -Name 'runId') {
            @([string]$result.runId)
        } else {
            @()
        }
        $candidate = [ordered]@{
            summaryPath = $summaryPath.Substring($repositoryRoot.Length + 1).Replace('\', '/')
            summaryCreatedAt = [string]$summary.createdAt
            matrixSchemaVersion = [string]$summary.matrixSchemaVersion
            fullCampaignAchieved = [bool]$summary.fullTargetAchieved
            evaluatorVersionId = $versionId
            runIds = $resultRunIds
            goodScore = [decimal]$result.goodScore
            badScore = [decimal]$result.badScore
            boundaryScore = [decimal]$result.boundaryScore
            modelCallCount = [int]$result.modelCallCount
            exactExchangeCount = [int]$result.exactExchangeCount
            strictSequential = [bool]$result.strictSequential
            passed = $true
        }
        if (-not $calibrationByVersion.ContainsKey($versionId) -or
            [DateTimeOffset]$candidate.summaryCreatedAt -gt
                [DateTimeOffset]$calibrationByVersion[$versionId].summaryCreatedAt) {
            $calibrationByVersion[$versionId] = $candidate
        }
    }
}

foreach ($row in @($snapshot.bootstrapEvaluators)) {
    $versionId = [string]$row.bootstrapProjectVersionId
    $calibration = if ($calibrationByVersion.ContainsKey($versionId)) {
        $calibrationByVersion[$versionId]
    } else {
        $null
    }
    $row | Add-Member -NotePropertyName calibration -NotePropertyValue $calibration
    $row | Add-Member -NotePropertyName invalidOutputCase `
        -NotePropertyValue (New-InvalidOutputCase `
            -ScoreScaleMode ([string]$row.scoreScaleMode))
}
foreach ($row in @($snapshot.projectEvaluators)) {
    $versionId = [string]$row.evaluatorVersionId
    $calibration = if ($calibrationByVersion.ContainsKey($versionId)) {
        $calibrationByVersion[$versionId]
    } else {
        $null
    }
    $row | Add-Member -NotePropertyName calibration -NotePropertyValue $calibration
    $row | Add-Member -NotePropertyName invalidOutputCase `
        -NotePropertyValue (New-InvalidOutputCase `
            -ScoreScaleMode ([string]$row.scoreScaleMode))
}

$bootstrapCalibrated = @($snapshot.bootstrapEvaluators | Where-Object {
    $null -ne $_.calibration -and [bool]$_.calibration.passed
}).Count
$projectCalibrated = @($snapshot.projectEvaluators | Where-Object {
    $null -ne $_.calibration -and [bool]$_.calibration.passed
}).Count
$reviewedBootstrapOverrideCount = @($snapshot.bootstrapEvaluators |
    Where-Object {
        [int]$_.activePackagedPromptDigestMismatchCount -gt 0 -and
        [string]$_.bootstrapProjectPromptDigest -ne
            [string]$_.templatePromptDigest -and
        $null -ne $_.calibration -and
        [bool]$_.calibration.passed
    } | ForEach-Object {
        [int]$_.activePackagedPromptDigestMismatchCount
    } | Measure-Object -Sum).Sum
if ($null -eq $reviewedBootstrapOverrideCount) {
    $reviewedBootstrapOverrideCount = 0
}
$unreviewedPackagedPromptOverrideCount =
    [int]$snapshot.invariants.activePackagedPromptDigestMismatchCount -
    [int]$reviewedBootstrapOverrideCount
$snapshot.invariants | Add-Member -NotePropertyName bootstrapCalibratedEvaluatorCount `
    -NotePropertyValue $bootstrapCalibrated
$snapshot.invariants | Add-Member -NotePropertyName projectCalibratedEvaluatorCount `
    -NotePropertyValue $projectCalibrated
$snapshot.invariants | Add-Member -NotePropertyName reviewedBootstrapPromptOverrideCount `
    -NotePropertyValue ([int]$reviewedBootstrapOverrideCount)
$snapshot.invariants | Add-Member -NotePropertyName unreviewedPackagedPromptOverrideCount `
    -NotePropertyValue ([int]$unreviewedPackagedPromptOverrideCount)

$i = $snapshot.invariants
Assert-Condition ([int]$snapshot.flywayHead -ge 606) 'Flyway hard cutover is not applied.'
Assert-Condition ([int]$i.templateCount -eq 51) 'Expected 51 current template definitions.'
Assert-Condition ([int]$i.binaryTemplateCount -eq 9) 'Expected 9 binary templates.'
Assert-Condition ([int]$i.continuousTemplateCount -eq 42) 'Expected 42 continuous templates.'
Assert-Condition ([int]$i.templateSplitLabelCount -eq 0) 'Template current/production labels are split.'
Assert-Condition ([int]$i.legacyTemplateVersionCount -eq 0) 'Legacy template versions remain.'
Assert-Condition ([int]$i.legacyPromptVersionCount -eq 0) 'Legacy prompt versions remain.'
Assert-Condition ([int]$i.activeLlmSplitLabelCount -eq 0) 'Active LLM current/production labels are split.'
Assert-Condition ([int]$i.activeLlmNonNumericCount -eq 0) 'Active non-numeric LLM versions remain.'
Assert-Condition ([int]$i.unreviewedPackagedPromptOverrideCount -eq 0) `
    'An active packaged prompt override lacks exact-version calibration.'
Assert-Condition ([int]$i.bootstrapProjectVersionCount -eq 51) `
    'Bootstrap project does not expose all 51 active packaged evaluators.'
Assert-Condition ([int]$i.referenceAwareEvaluatorCount -eq 28) 'Expected 28 reference-aware evaluators.'
Assert-Condition ([int]$i.referenceSlotCount -eq 50) 'Expected 50 exact reference slots.'
Assert-Condition ([int]$i.invalidReferenceSlotCount -eq 0) 'An exact reference slot is invalid.'
Assert-Condition ([int]$i.nonNumericPublishedProfileCount -eq 0) 'A published profile is not numeric v2.'
Assert-Condition ([int]$i.nonNumericPublishedProfileBindingCount -eq 0) `
    'A published profile binding is not numeric v2.'
Assert-Condition ([int]$i.categoricalExecutionAttemptCountAfterCutover -eq 0) `
    'A categorical execution attempt exists after hard cutover.'
Assert-Condition ($bootstrapCalibrated -eq 51) 'Not all 51 bootstrap evaluators have exact calibration.'
Assert-Condition ($projectCalibrated -eq [int]$i.activeProjectLlmVersionCount) `
    'Not all current project-owned LLM evaluators have exact calibration.'
Assert-Condition (@($snapshot.bootstrapEvaluators | Where-Object {
    $null -eq $_.invalidOutputCase -or
    [string]::IsNullOrWhiteSpace([string]$_.invalidOutputCase.expectedViolation)
}).Count -eq 0) 'A bootstrap evaluator lacks an exact invalid-output case.'
Assert-Condition (@($snapshot.projectEvaluators | Where-Object {
    $null -eq $_.invalidOutputCase -or
    [string]::IsNullOrWhiteSpace([string]$_.invalidOutputCase.expectedViolation)
}).Count -eq 0) 'A project-owned evaluator lacks an exact invalid-output case.'
Assert-Condition ([int]$snapshot.purgeManifest.artifactUnresolvedCount -eq 0) `
    'The V606 purge artifact ledger has unresolved rows.'
Assert-Condition (
    [int]$snapshot.purgeManifest.runDirectoryCount -eq $ledgerRunKeys.Count
) 'The exact purge run-directory inventory does not match the ledger count.'
Assert-Condition (
    [int]$snapshot.purgeManifest.deletedRunDirectoryCount -eq $ledgerRunKeys.Count
) 'A purge run-directory ledger row is not marked deleted.'
Assert-Condition (
    [int]$snapshot.purgeManifest.physicalRunDirectoryProof.legacySemanticRunDirectoryRemainingCount -eq 0
) 'A legacy semantic run directory still exists after the purge.'
Assert-Condition (
    [int]$snapshot.purgeManifest.physicalRunDirectoryProof.legacySourceRunDirectoryRemainingCount -eq 0
) 'A legacy source run directory still exists after the purge.'

$json = $snapshot | ConvertTo-Json -Depth 40
[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($jsonOutputPath)) | Out-Null
[IO.File]::WriteAllText($jsonOutputPath, $json + "`n", $utf8NoBom)

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add('# Final numeric-v2 cutover matrix')
$lines.Add('')
$lines.Add("Database snapshot: ``$($snapshot.databaseSnapshotAt)``. Flyway: ``V$($snapshot.flywayHead)``.")
$lines.Add('')
$lines.Add('## Invariants')
$lines.Add('')
$lines.Add("- Templates: **$($i.templateCount)/51**, BINARY **$($i.binaryTemplateCount)/9**, CONTINUOUS **$($i.continuousTemplateCount)/42**.")
$lines.Add("- Active LLM versions: **$($i.activeLlmVersionCount)**; packaged **$($i.activePackagedLlmVersionCount)**, project-owned **$($i.activeProjectLlmVersionCount)**.")
$lines.Add("- Legacy template/prompt versions: **$($i.legacyTemplateVersionCount)/$($i.legacyPromptVersionCount)**.")
$lines.Add("- Published profiles/bindings: **$($i.publishedProfileCount)/$($i.publishedProfileBindingCount)**; non-numeric **$($i.nonNumericPublishedProfileCount)/$($i.nonNumericPublishedProfileBindingCount)**.")
$lines.Add("- Exact references: **$($i.referenceAwareEvaluatorCount)** evaluators, **$($i.referenceSlotCount)** slots, invalid **$($i.invalidReferenceSlotCount)**.")
$lines.Add("- Exact calibration: bootstrap **$bootstrapCalibrated/51**, project-owned **$projectCalibrated/$($i.activeProjectLlmVersionCount)**.")
$lines.Add("- Exact invalid-output cases: bootstrap **$(@($snapshot.bootstrapEvaluators).Count)/51**, project-owned **$(@($snapshot.projectEvaluators).Count)/$($i.activeProjectLlmVersionCount)**.")
$lines.Add("- Reviewed bootstrap prompt overrides: **$($i.reviewedBootstrapPromptOverrideCount)**; unreviewed packaged overrides **$($i.unreviewedPackagedPromptOverrideCount)**.")
$lines.Add("- Post-cutover categorical attempts: **$($i.categoricalExecutionAttemptCountAfterCutover)**.")
$lines.Add("- Purge ledger: **$($snapshot.purgeManifest.artifactDeletedCount)/$($snapshot.purgeManifest.artifactCount)** deleted, unresolved **$($snapshot.purgeManifest.artifactUnresolvedCount)**.")
$lines.Add("- Exact purge ledger SHA-256: ``$($snapshot.purgeManifest.artifactLedgerSha256)``.")
$lines.Add("- Legacy run directories physically remaining: semantic **$($snapshot.purgeManifest.physicalRunDirectoryProof.legacySemanticRunDirectoryRemainingCount)**, source **$($snapshot.purgeManifest.physicalRunDirectoryProof.legacySourceRunDirectoryRemainingCount)** of **$($snapshot.purgeManifest.physicalRunDirectoryProof.ledgerRunDirectoryCount)** ledger entries.")
$lines.Add('')
$lines.Add('## 51 bootstrap evaluators')
$lines.Add('')
$lines.Add('| Code | Scale | Active packaged | Exact version | Calibration |')
$lines.Add('|---|---:|---:|---|---|')
foreach ($row in @($snapshot.bootstrapEvaluators)) {
    $calibration = $row.calibration
    $lines.Add("| ``$($row.evaluatorCode)`` | $($row.scoreScaleMode) | $($row.activePackagedVersionCount) | ``$($row.bootstrapProjectVersionId)`` | $($calibration.goodScore)/$($calibration.badScore)/$($calibration.boundaryScore), $($calibration.modelCallCount) calls |")
}
$lines.Add('')
$lines.Add('## Project-owned evaluators')
$lines.Add('')
$lines.Add('| Code | Exact version | Calibration |')
$lines.Add('|---|---|---|')
foreach ($row in @($snapshot.projectEvaluators)) {
    $calibration = $row.calibration
    $lines.Add("| ``$($row.evaluatorCode)`` | ``$($row.evaluatorVersionId)`` | $($calibration.goodScore)/$($calibration.badScore)/$($calibration.boundaryScore), $($calibration.modelCallCount) calls |")
}
$lines.Add('')
$lines.Add('Machine-readable source: [48zs-final-numeric-v2-cutover-matrix.json](./48zs-final-numeric-v2-cutover-matrix.json).')
[IO.File]::WriteAllLines($markdownOutputPath, $lines, $utf8NoBom)

Write-Output (
    "FINAL_CUTOVER_MATRIX_OK templates=$($i.templateCount); " +
    "activeLlm=$($i.activeLlmVersionCount); profiles=$($i.publishedProfileCount); " +
    "bootstrapCalibrated=$bootstrapCalibrated; projectCalibrated=$projectCalibrated"
)
