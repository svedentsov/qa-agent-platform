[CmdletBinding(DefaultParameterSetName = 'Project')]
param(
    [ValidateSet('local')]
    [string]$Environment = 'local',

    [Parameter(Mandatory, ParameterSetName = 'Project')]
    [Guid]$ProjectId,

    [Parameter(Mandatory, ParameterSetName = 'All')]
    [switch]$AllProjects,

    [switch]$Execute,
    [string]$ConfirmationToken,
    [switch]$SkipSnapshotForDisposableLocal,
    [switch]$AbandonStaleActiveWorkForDisposableLocal,
    [string]$ResumeManifestPath,
    [string]$ManifestPath,
    [string]$PostgresContainer = 'rag-postgres',
    [string]$ApplicationContainer = 'rag-app',
    [string]$ArtifactContainer,
    [string]$DatabaseUser = 'user',
    [string]$DatabaseName = 'ragdb',
    [string]$StorageRoot = '/app/state/pushquality'
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$resetSqlPath = Join-Path $PSScriptRoot 'reset-push-quality-operational-v2.sql'
$scopeMode = if ($AllProjects) { 'ALL' } else { 'PROJECT' }
$scopeProjectId = if ($AllProjects) { '' } else { $ProjectId.ToString().ToLowerInvariant() }
$artifactContainerName = if ([string]::IsNullOrWhiteSpace($ArtifactContainer)) {
    $ApplicationContainer
} else {
    $ArtifactContainer.Trim()
}

if ($Environment -ne 'local') {
    throw 'This command intentionally supports only the disposable local environment.'
}
if (-not $StorageRoot.StartsWith('/app/state/pushquality', [StringComparison]::Ordinal)) {
    throw 'StorageRoot must remain inside /app/state/pushquality.'
}
if (-not (Test-Path -LiteralPath $resetSqlPath -PathType Leaf)) {
    throw 'The reset SQL file is missing.'
}

function Invoke-Postgres([string]$Sql) {
    $result = & docker exec $PostgresContainer psql `
        -X -U $DatabaseUser -d $DatabaseName -At -F '|' `
        -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) {
        throw 'PostgreSQL reset inventory command failed.'
    }
    return @($result | ForEach-Object { [string]$_ })
}

function Get-ScopePredicate([string]$Alias = '') {
    $prefix = if ([string]::IsNullOrWhiteSpace($Alias)) { '' } else { "$Alias." }
    if ($scopeMode -eq 'ALL') { return 'TRUE' }
    return "${prefix}project_id = '$scopeProjectId'::uuid"
}

function Get-ScopedCountSelect([string]$Table) {
    if ($Table -notmatch '^push_[a-z0-9_]+$') {
        throw "Unsafe reset table name: $Table"
    }
    if ($scopeMode -eq 'ALL' -or
        $script:globalPreserveTables.Contains($Table)) {
        return "SELECT '$Table' AS table_name,count(*)::bigint AS row_count FROM $Table"
    }
    if ($script:directProjectTables.Contains($Table)) {
        return "SELECT '$Table' AS table_name,count(*)::bigint AS row_count FROM $Table WHERE project_id='$scopeProjectId'::uuid"
    }
    $mapped = switch ($Table) {
        'push_evaluation_export_selections' {
            "SELECT '$Table',count(*)::bigint FROM push_evaluation_export_selections child JOIN push_evaluation_exports parent ON parent.id=child.export_id WHERE $(Get-ScopePredicate 'parent')"
        }
        'push_quality_dataset_predictions' {
            "SELECT '$Table',count(*)::bigint FROM push_quality_dataset_predictions child JOIN push_quality_dataset_quality_runs parent ON parent.id=child.run_id WHERE $(Get-ScopePredicate 'parent')"
        }
        'push_quality_dataset_test_run_items' {
            "SELECT '$Table',count(*)::bigint FROM push_quality_dataset_test_run_items child JOIN push_quality_dataset_test_runs parent ON parent.id=child.run_id WHERE $(Get-ScopePredicate 'parent')"
        }
        'push_row_evaluation_attempts' {
            "SELECT '$Table',count(*)::bigint FROM push_row_evaluation_attempts child JOIN push_row_evaluations parent ON parent.id=child.row_evaluation_id WHERE $(Get-ScopePredicate 'parent')"
        }
        'push_semantic_budget_reservations' {
            "SELECT '$Table',count(*)::bigint FROM push_semantic_budget_reservations child JOIN push_row_evaluations parent ON parent.id=child.row_evaluation_id WHERE $(Get-ScopePredicate 'parent')"
        }
        'push_personalization_decision_actions' {
            "SELECT '$Table',count(*)::bigint FROM push_personalization_decision_actions child JOIN push_personalization_decisions parent ON parent.id=child.decision_id WHERE $(Get-ScopePredicate 'parent')"
        }
        default { "SELECT '$Table',0::bigint" }
    }
    return $mapped
}

function Get-ScopedTableCounts([string[]]$Tables) {
    $result = [ordered]@{}
    $queries = @($Tables | ForEach-Object { Get-ScopedCountSelect $_ })
    $lines = Invoke-Postgres (($queries -join " UNION ALL ") + ' ORDER BY 1;')
    foreach ($line in $lines) {
        $parts = $line -split '\|', 2
        if ($parts.Count -ne 2 -or $Tables -notcontains $parts[0]) {
            throw 'Reset count inventory returned an unexpected row.'
        }
        $result[$parts[0]] = [long]$parts[1]
    }
    foreach ($table in $Tables) {
        if (-not $result.Contains($table)) { $result[$table] = 0L }
    }
    return $result
}

function Get-ForeignKeyDependencyGraph([string[]]$Roots) {
    foreach ($root in $Roots) {
        if ($root -notmatch '^push_[a-z0-9_]+$') {
            throw "Unsafe reset dependency root: $root"
        }
    }
    $rootValues = ($Roots | ForEach-Object {
        "('$_'::text)"
    }) -join ','
    $lines = Invoke-Postgres @"
WITH RECURSIVE
fk_edges AS (
    SELECT constraint_row.conrelid::regclass::text AS child_table,
           constraint_row.confrelid::regclass::text AS parent_table
      FROM pg_constraint constraint_row
     WHERE constraint_row.contype = 'f'
       AND constraint_row.connamespace = 'public'::regnamespace
),
dependency_graph(table_name, root_table, depth) AS (
    SELECT root.table_name, root.table_name, 0
      FROM (VALUES $rootValues) AS root(table_name)
    UNION
    SELECT edge.child_table, graph.root_table, graph.depth + 1
      FROM dependency_graph graph
      JOIN fk_edges edge ON edge.parent_table = graph.table_name
     WHERE graph.depth < 32
)
SELECT root_table, table_name, min(depth)
  FROM dependency_graph
 WHERE table_name LIKE 'push\_%' ESCAPE '\'
 GROUP BY root_table, table_name
 ORDER BY root_table, min(depth), table_name;
"@
    $graph = @()
    foreach ($line in $lines) {
        $parts = $line -split '\|', 3
        if ($parts.Count -ne 3 -or
            $Roots -notcontains $parts[0] -or
            $parts[1] -notmatch '^push_[a-z0-9_]+$' -or
            $parts[2] -notmatch '^\d+$') {
            throw 'Foreign-key dependency discovery returned an unsafe row.'
        }
        $graph += [pscustomobject][ordered]@{
            rootTable = $parts[0]
            tableName = $parts[1]
            depth = [int]$parts[2]
        }
    }
    return @($graph)
}

function Get-RunCoordinates {
    $predicate = Get-ScopePredicate 'run'
    return @(Invoke-Postgres (
        "SELECT run.project_id,run.id FROM push_evaluation_runs run " +
        "WHERE $predicate ORDER BY run.project_id,run.id;"
    ) | ForEach-Object {
        $parts = $_ -split '\|', 2
        if ($parts.Count -ne 2 -or
            $parts[0] -notmatch '^[0-9a-f-]{36}$' -or
            $parts[1] -notmatch '^[0-9a-f-]{36}$') {
            throw 'Database returned an unsafe run coordinate.'
        }
        [ordered]@{ projectId = $parts[0]; runId = $parts[1] }
    })
}

$artifactCoordinateScript = @'
set -eu
root="$1"
scope="$2"
wanted="$3"
case "$root" in /app/state/pushquality|/app/state/pushquality/*) ;; *) exit 65 ;; esac

emit_direct_runs() {
  base="$1"
  if [ ! -d "$base" ]; then return; fi
  if [ -L "$base" ]; then exit 67; fi
  for project_path in "$base"/*
  do
    if [ ! -e "$project_path" ]; then continue; fi
    if [ -L "$project_path" ]; then exit 67; fi
    if [ ! -d "$project_path" ]; then continue; fi
    project=${project_path##*/}
    case "$project" in ????????-????-????-????-????????????) ;; *) continue ;; esac
    if [ "$scope" = PROJECT ] && [ "$project" != "$wanted" ]; then continue; fi
    for run_path in "$project_path"/*
    do
      if [ ! -e "$run_path" ]; then continue; fi
      if [ -L "$run_path" ]; then exit 67; fi
      if [ ! -d "$run_path" ]; then continue; fi
      run=${run_path##*/}
      case "$run" in ????????-????-????-????-????????????) ;; *) continue ;; esac
      printf '%s|%s\n' "$project" "$run"
    done
  done
}

emit_nested_runs() {
  projects="$root/projects"
  if [ ! -d "$projects" ]; then return; fi
  if [ -L "$projects" ]; then exit 67; fi
  for project_path in "$projects"/*
  do
    if [ ! -e "$project_path" ]; then continue; fi
    if [ -L "$project_path" ]; then exit 67; fi
    if [ ! -d "$project_path" ]; then continue; fi
    project=${project_path##*/}
    case "$project" in ????????-????-????-????-????????????) ;; *) continue ;; esac
    if [ "$scope" = PROJECT ] && [ "$project" != "$wanted" ]; then continue; fi
    runs="$project_path/runs"
    if [ ! -d "$runs" ]; then continue; fi
    if [ -L "$runs" ]; then exit 67; fi
    for run_path in "$runs"/*
    do
      if [ ! -e "$run_path" ]; then continue; fi
      if [ -L "$run_path" ]; then exit 67; fi
      if [ ! -d "$run_path" ]; then continue; fi
      run=${run_path##*/}
      case "$run" in ????????-????-????-????-????????????) ;; *) continue ;; esac
      printf '%s|%s\n' "$project" "$run"
    done
  done
}

emit_direct_runs "$root"
emit_nested_runs
emit_direct_runs "$root/ephemeral-exports"
'@

function Get-ArtifactRunCoordinates($DatabaseCoordinates) {
    $scopeArgument = if ($scopeMode -eq 'PROJECT') {
        $scopeProjectId
    } else {
        '__ALL__'
    }
    $filesystemLines = & docker exec $artifactContainerName sh -c `
        $artifactCoordinateScript `_ $StorageRoot $scopeMode $scopeArgument
    if ($LASTEXITCODE -ne 0) {
        throw 'Artifact run-coordinate discovery failed.'
    }
    $coordinates = @{}
    foreach ($coordinate in @($DatabaseCoordinates)) {
        $key = "$($coordinate.projectId)|$($coordinate.runId)"
        $coordinates[$key] = [pscustomobject]@{
            projectId = [string]$coordinate.projectId
            runId = [string]$coordinate.runId
        }
    }
    foreach ($line in @($filesystemLines)) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $parts = ([string]$line) -split '\|', 2
        if ($parts.Count -ne 2 -or
            $parts[0] -notmatch '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' -or
            $parts[1] -notmatch '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' -or
            ($scopeMode -eq 'PROJECT' -and $parts[0] -ne $scopeProjectId)) {
            throw 'Artifact discovery returned an unsafe run coordinate.'
        }
        $key = "$($parts[0])|$($parts[1])"
        $coordinates[$key] = [pscustomobject]@{
            projectId = $parts[0]
            runId = $parts[1]
        }
    }
    return @($coordinates.Values | Sort-Object projectId, runId)
}

$inventoryScript = @'
set -eu
root="$1"
case "$root" in /app/state/pushquality|/app/state/pushquality/*) ;; *) exit 65 ;; esac
cr=$(printf '\r')
while IFS='|' read -r project run
do
  run=${run%"$cr"}
  if [ -z "$project" ] && [ -z "$run" ]; then continue; fi
  case "$project" in ????????-????-????-????-????????????) ;; *) exit 64 ;; esac
  case "$run" in ????????-????-????-????-????????????) ;; *) exit 64 ;; esac
  for target in \
    "$root/$project/$run" \
    "$root/projects/$project/runs/$run" \
    "$root/ephemeral-exports/$project/$run"
  do
    case "$target" in "$root"/*) ;; *) exit 66 ;; esac
    if [ -L "$target" ]; then exit 67; fi
    if [ -d "$target" ]; then
      if find "$target" -type l | grep -q .; then exit 68; fi
      stats=$(find "$target" -type f -printf '%s\n' | awk '{count += 1; bytes += $1} END {printf "%d|%.0f", count, bytes}')
      printf '%s|%s\n' "$target" "$stats"
    fi
  done
done
'@

$deleteScript = @'
set -eu
root="$1"
case "$root" in /app/state/pushquality|/app/state/pushquality/*) ;; *) exit 65 ;; esac
cr=$(printf '\r')
while IFS='|' read -r project run
do
  run=${run%"$cr"}
  if [ -z "$project" ] && [ -z "$run" ]; then continue; fi
  case "$project" in ????????-????-????-????-????????????) ;; *) exit 64 ;; esac
  case "$run" in ????????-????-????-????-????????????) ;; *) exit 64 ;; esac
  for target in \
    "$root/$project/$run" \
    "$root/projects/$project/runs/$run" \
    "$root/ephemeral-exports/$project/$run"
  do
    case "$target" in "$root"/*) ;; *) exit 66 ;; esac
    if [ -L "$target" ]; then exit 67; fi
    if [ -d "$target" ]; then
      if find "$target" -type l | grep -q .; then exit 68; fi
      find "$target" -type f -exec rm -- {} +
      find "$target" -depth -type d -exec rmdir -- {} \; 2>/dev/null || true
    fi
  done
done
'@

function Get-ArtifactInventory($Coordinates) {
    $items = @()
    $coordinateInput = (@($Coordinates) | ForEach-Object {
        "$($_.projectId)|$($_.runId)"
    }) -join "`n"
    $lines = $coordinateInput | & docker exec -i $artifactContainerName `
        sh -c $inventoryScript `_ $StorageRoot
    if ($LASTEXITCODE -ne 0) {
        throw 'Artifact inventory failed for the exact run manifest.'
    }
    foreach ($line in @($lines)) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $parts = ([string]$line) -split '\|', 3
        if ($parts.Count -ne 3 -or -not $parts[0].StartsWith($StorageRoot + '/')) {
            throw 'Artifact inventory returned an unsafe path.'
        }
        $items += [pscustomobject][ordered]@{
            path = $parts[0]
            fileCount = [long]$parts[1]
            bytes = [long]$parts[2]
        }
    }
    return @($items | Sort-Object path)
}

function Remove-ExactRunArtifacts($Coordinates) {
    $coordinateInput = (@($Coordinates) | ForEach-Object {
        "$($_.projectId)|$($_.runId)"
    }) -join "`n"
    $coordinateInput | & docker exec -i $artifactContainerName `
        sh -c $deleteScript `_ $StorageRoot
    if ($LASTEXITCODE -ne 0) {
        throw 'Artifact deletion failed for the exact run manifest.'
    }
}

function Get-Sha256([string]$Value) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        return [Convert]::ToHexString(
            $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($Value))
        ).ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

function Save-Manifest($Manifest, [string]$Path) {
    $parent = Split-Path -Parent $Path
    if (-not [string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    [IO.File]::WriteAllText(
        $Path,
        ($Manifest | ConvertTo-Json -Depth 20),
        $utf8
    )
}

if (-not [string]::IsNullOrWhiteSpace($ResumeManifestPath)) {
    if (-not $Execute) { throw '-ResumeManifestPath requires -Execute.' }
    $resumePath = (Resolve-Path -LiteralPath $ResumeManifestPath).Path
    $resume = Get-Content -LiteralPath $resumePath -Raw | ConvertFrom-Json
    if ($resume.environment -ne 'local' -or $resume.scope.mode -ne $scopeMode -or
        [string]$resume.scope.projectId -ne $scopeProjectId) {
        throw 'Resume manifest scope does not match the requested scope.'
    }
    if ([string]::IsNullOrWhiteSpace($ConfirmationToken) -or
        $ConfirmationToken -cne [string]$resume.confirmationToken) {
        throw 'The typed confirmation token does not match the resume manifest.'
    }
    $resumeCoordinates = if ($null -ne $resume.artifactRunCoordinates) {
        @($resume.artifactRunCoordinates)
    } else {
        @($resume.runCoordinates)
    }
    Remove-ExactRunArtifacts $resumeCoordinates
    $remaining = @(Get-ArtifactInventory $resumeCoordinates)
    if ($remaining.Count -ne 0) {
        throw 'Artifact retry did not remove every exact manifest target.'
    }
    $resume.status = 'COMPLETED_AFTER_ARTIFACT_RETRY'
    $resume.completedAt = [DateTimeOffset]::UtcNow.ToString('O')
    Save-Manifest $resume $resumePath
    Write-Output "Reset artifact retry completed: $resumePath"
    exit 0
}

$purgeTables = @(
    'push_evaluation_runs', 'push_evaluation_jobs', 'push_evaluation_rows',
    'push_evaluation_run_commands', 'push_evaluation_state_events',
    'push_evaluation_batch_staging', 'push_evaluation_batch_promotions',
    'push_agentops_publication_outbox',
    'push_content_revisions', 'push_row_evaluations',
    'push_row_evaluation_attempts', 'push_row_evaluation_commands',
    'push_row_evaluation_jobs', 'push_row_metric_results',
    'push_evaluation_findings',
    'push_row_review_decisions', 'push_row_review_projections',
    'push_corrected_run_inputs', 'push_corrected_run_review_snapshots',
    'push_evaluation_exports', 'push_evaluation_export_selections',
    'push_semantic_batches', 'push_semantic_stage_attempts',
    'push_semantic_stage_results', 'push_semantic_llm_exchanges',
    'push_semantic_budget_scopes', 'push_semantic_budget_reservations',
    'push_semantic_execution_approvals',
    'push_semantic_clustering_runs', 'push_semantic_content_embeddings',
    'push_evaluation_clusters', 'push_semantic_cluster_memberships',
    'push_semantic_artifact_manifests', 'push_retention_work',
    'push_dashboard_snapshots', 'push_dashboard_snapshot_tokens',
    'push_personalization_actions', 'push_personalization_decisions',
    'push_personalization_decision_actions',
    'push_personalization_send_events', 'push_personalization_outcomes',
    'push_project_operational_observations',
    'push_profile_preview_requests', 'push_user_context_snapshots',
    'push_retention_orphan_scan',
    'push_quality_dataset_test_run_items', 'push_quality_dataset_test_runs',
    'push_quality_dataset_predictions', 'push_quality_dataset_quality_runs'
)
$preserveTables = @(
    'push_evaluator_template_definitions', 'push_evaluator_template_versions',
    'push_evaluation_profile_families', 'push_evaluation_profiles',
    'push_evaluation_profile_defaults', 'push_evaluator_profile_publications',
    'push_evaluation_profile_commands', 'push_evaluation_profile_drafts',
    'push_evaluation_profile_events',
    'push_evaluation_profile_version_bindings',
    'push_evaluator_profile_default_events',
    'push_profile_publication_snapshots',
    'push_project_dictionary_versions', 'push_reference_snapshots',
    'push_project_dictionary_commands', 'push_project_dictionary_drafts',
    'push_project_dictionary_events',
    'push_global_evaluator_cutover_manifests',
    'push_global_evaluator_cutover_objects',
    'push_numeric_cutover_purge_manifests',
    'push_numeric_cutover_purge_artifacts',
    'push_personalization_bandit_policies',
    'push_personalization_experiments',
    'push_personalization_experiment_arms',
    'push_quality_datasets', 'push_quality_dataset_items',
    'push_quality_dataset_revisions', 'push_quality_dataset_revision_items',
    'push_quality_dataset_test_suites'
)
$dependencyRoots = @(
    'push_evaluation_runs',
    'push_content_revisions',
    'push_quality_dataset_test_runs',
    'push_quality_dataset_quality_runs'
)
$foreignKeyDependencyGraph = @(
    Get-ForeignKeyDependencyGraph $dependencyRoots
)
$classifiedTables = [Collections.Generic.HashSet[string]]::new(
    [StringComparer]::Ordinal
)
foreach ($table in @($purgeTables) + @($preserveTables)) {
    [void]$classifiedTables.Add($table)
}
$foreignKeyUnclassifiedTables = @(
    $foreignKeyDependencyGraph |
        ForEach-Object { $_.tableName } |
        Sort-Object -Unique |
        Where-Object { -not $classifiedTables.Contains($_) }
)
$preserveTableSet = [Collections.Generic.HashSet[string]]::new(
    [string[]]$preserveTables,
    [StringComparer]::Ordinal
)
$foreignKeyPreserveEdges = @(
    $foreignKeyDependencyGraph |
        Where-Object { $preserveTableSet.Contains($_.tableName) }
)
$directProjectTableNames = Invoke-Postgres (
    "SELECT table_name FROM information_schema.columns " +
    "WHERE table_schema='public' AND column_name='project_id' " +
    "AND table_name LIKE 'push_%' ORDER BY table_name;"
)
$script:directProjectTables = [Collections.Generic.HashSet[string]]::new(
    [string[]]$directProjectTableNames,
    [StringComparer]::Ordinal
)
$script:globalPreserveTables = [Collections.Generic.HashSet[string]]::new(
    [StringComparer]::Ordinal
)
foreach ($table in $preserveTables) {
    if (-not $script:directProjectTables.Contains($table)) {
        [void]$script:globalPreserveTables.Add($table)
    }
}

$runCoordinates = Get-RunCoordinates
$artifactRunCoordinates = Get-ArtifactRunCoordinates $runCoordinates
$artifacts = @(Get-ArtifactInventory $artifactRunCoordinates)
$artifactFileCount = 0L
$artifactBytes = 0L
foreach ($artifact in $artifacts) {
    $artifactFileCount += [long]$artifact.fileCount
    $artifactBytes += [long]$artifact.bytes
}
$purgeCounts = Get-ScopedTableCounts $purgeTables
$preserveCounts = Get-ScopedTableCounts $preserveTables
$scopePredicate = Get-ScopePredicate 'run'
$activeWork = [ordered]@{
    nonTerminalRuns = [long](@(Invoke-Postgres (
        "SELECT count(*) FROM push_evaluation_runs run WHERE $scopePredicate " +
        "AND status NOT IN ('COMPLETED','FAILED','CANCELLED');"
    ))[0])
    activeDatasetTestRuns = [long](@(Invoke-Postgres (
        "SELECT count(*) FROM push_quality_dataset_test_runs run WHERE " +
        "$(Get-ScopePredicate 'run') AND status IN ('PREPARING','RUNNING');"
    ))[0])
}
$flywayVersion = [string](@(Invoke-Postgres (
    "SELECT COALESCE(max(version::integer)::text,'NONE') " +
    "FROM flyway_schema_history WHERE success AND version <> '' " +
    "AND version !~ '[^0-9]';"
))[0])

$tokenMaterial = [ordered]@{
    contractVersion = 'push-quality-operational-reset-v2'
    environment = $Environment
    scope = [ordered]@{ mode = $scopeMode; projectId = $scopeProjectId }
    flywayVersion = $flywayVersion
    abandonStaleActiveWorkForDisposableLocal = [bool]$AbandonStaleActiveWorkForDisposableLocal
    runCoordinates = $runCoordinates
    artifactRunCoordinates = $artifactRunCoordinates
    foreignKeyDependencyGraph = $foreignKeyDependencyGraph
    foreignKeyUnclassifiedTables = $foreignKeyUnclassifiedTables
    foreignKeyPreserveEdges = $foreignKeyPreserveEdges
    purgeCounts = $purgeCounts
    preserveCounts = $preserveCounts
    artifactInventory = $artifacts
}
$tokenDigest = Get-Sha256 ($tokenMaterial | ConvertTo-Json -Depth 20 -Compress)
$expectedToken = 'RESET-PUSH-V2-' + $tokenDigest.Substring(0, 24).ToUpperInvariant()
$manifest = [ordered]@{
    contractVersion = 'push-quality-operational-reset-v2'
    status = if ($Execute) { 'PREPARED' } else { 'DRY_RUN' }
    generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
    environment = $Environment
    scope = $tokenMaterial.scope
    flywayVersion = $flywayVersion
    abandonStaleActiveWorkForDisposableLocal = [bool]$AbandonStaleActiveWorkForDisposableLocal
    runCoordinates = $runCoordinates
    artifactRunCoordinates = $artifactRunCoordinates
    foreignKeyDependencyGraph = $foreignKeyDependencyGraph
    foreignKeyUnclassifiedTables = $foreignKeyUnclassifiedTables
    foreignKeyPreserveEdges = $foreignKeyPreserveEdges
    foreignKeyGraphStatus = if ($foreignKeyUnclassifiedTables.Count -eq 0) {
        'CLASSIFIED'
    } else {
        'NO_GO_UNCLASSIFIED_TABLES'
    }
    purgeCounts = $purgeCounts
    preserveCounts = $preserveCounts
    preserveListHash = Get-Sha256 ($preserveCounts | ConvertTo-Json -Compress)
    artifactInventory = $artifacts
    artifactDirectoryCount = $artifacts.Count
    artifactCount = $artifactFileCount
    artifactBytes = $artifactBytes
    activeWork = $activeWork
    confirmationToken = $expectedToken
}

if ([string]::IsNullOrWhiteSpace($ManifestPath)) {
    $name = if ($Execute) { 'execution.json' } else { 'dry-run.json' }
    $ManifestPath = Join-Path $repoRoot "build\reports\push-quality-reset\$name"
} elseif (-not [IO.Path]::IsPathRooted($ManifestPath)) {
    $ManifestPath = Join-Path $repoRoot $ManifestPath
}
$ManifestPath = [IO.Path]::GetFullPath($ManifestPath)
Save-Manifest $manifest $ManifestPath

if (-not $Execute) {
    Write-Output "Dry-run manifest: $ManifestPath"
    Write-Output "Confirmation token: $expectedToken"
    exit 0
}
if ($foreignKeyUnclassifiedTables.Count -ne 0) {
    throw 'Execution is blocked because the FK-derived purge manifest contains unclassified push tables.'
}
if (-not $SkipSnapshotForDisposableLocal) {
    throw 'Execution requires -SkipSnapshotForDisposableLocal or an external snapshot workflow.'
}
if ($activeWork.nonTerminalRuns -ne 0 -or $activeWork.activeDatasetTestRuns -ne 0) {
    if (-not $AbandonStaleActiveWorkForDisposableLocal) {
        throw 'Active work exists; freeze workers and finish/cancel runs before reset.'
    }
    $applicationRunning = [string](& docker inspect `
        --format '{{.State.Running}}' $ApplicationContainer)
    if ($LASTEXITCODE -ne 0 -or $applicationRunning.Trim() -cne 'false') {
        throw 'Stale active work can be abandoned only while the application container is stopped.'
    }
}
if ([string]::IsNullOrWhiteSpace($ConfirmationToken) -or
    $ConfirmationToken -cne $expectedToken) {
    throw 'The typed confirmation token does not match the current dry-run state.'
}

try {
    Get-Content -LiteralPath $resetSqlPath -Raw | & docker exec -i `
        $PostgresContainer psql -X -U $DatabaseUser -d $DatabaseName `
        -v ON_ERROR_STOP=1 -v "scope_mode=$scopeMode" `
        -v "project_id=$scopeProjectId" `
        -v "allow_stale_active_work=$([bool]$AbandonStaleActiveWorkForDisposableLocal)" `
        -f -
    if ($LASTEXITCODE -ne 0) { throw 'Database reset transaction failed.' }
    Remove-ExactRunArtifacts $artifactRunCoordinates
    $remainingArtifacts = @(Get-ArtifactInventory $artifactRunCoordinates)
    if ($remainingArtifacts.Count -ne 0) {
        throw 'Database reset committed, but exact artifact cleanup is incomplete.'
    }
    $remainingRuns = [long](@(Invoke-Postgres (
        "SELECT count(*) FROM push_evaluation_runs run WHERE $(Get-ScopePredicate 'run');"
    ))[0])
    $remainingTestRuns = [long](@(Invoke-Postgres (
        "SELECT count(*) FROM push_quality_dataset_test_runs run WHERE $(Get-ScopePredicate 'run');"
    ))[0])
    if ($remainingRuns -ne 0 -or $remainingTestRuns -ne 0) {
        throw 'Post-reset reconciliation found remaining operational rows.'
    }
    $postPurgeCounts = Get-ScopedTableCounts $purgeTables
    $remainingPurgeRows = @($postPurgeCounts.GetEnumerator() | Where-Object {
        [long]$_.Value -ne 0
    })
    if ($remainingPurgeRows.Count -ne 0) {
        throw 'Post-reset reconciliation found rows in the purge allowlist.'
    }
    $postPreserveCounts = Get-ScopedTableCounts $preserveTables
    foreach ($table in $preserveTables) {
        if ([long]$postPreserveCounts[$table] -ne [long]$preserveCounts[$table]) {
            throw "Preserve-list count changed for $table."
        }
    }
    $manifest.status = 'COMPLETED'
    $manifest.completedAt = [DateTimeOffset]::UtcNow.ToString('O')
    $manifest.remainingRuns = $remainingRuns
    $manifest.remainingDatasetTestRuns = $remainingTestRuns
    $manifest.postPurgeCounts = $postPurgeCounts
    $manifest.postPreserveCounts = $postPreserveCounts
    Save-Manifest $manifest $ManifestPath
    Write-Output "Reset completed: $ManifestPath"
} catch {
    $manifest.status = 'NO_GO'
    $manifest.failure = $_.Exception.Message
    $manifest.failedAt = [DateTimeOffset]::UtcNow.ToString('O')
    Save-Manifest $manifest $ManifestPath
    throw
}
