[CmdletBinding()]
param(
    [ValidateSet("Preflight", "UpDatabase", "Up", "Status", "Verify", "Down")]
    [string]$Action = "Status",
    [string]$SharedSecretRoot = "",
    [switch]$ReuseVerifiedFrontendBundle
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$runtimeRepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$runtimeComposePath = Join-Path $runtimeRepoRoot "docker-compose.push-profile-worktree.yml"
$runtimeProjectName = "qa-push-profile-decision"
$runtimeInstanceId = "push-profile-decision-policy"
$runtimeSourceRef = "master"
$runtimeBackendPort = 18081
$runtimePostgresPort = 55433
$runtimeDatabaseName = "ragdb_push_profile_decision"
$runtimeExpectedBranch = "master"

if ([string]::IsNullOrWhiteSpace($SharedSecretRoot)) {
    $runtimeWorkspaceParent = Split-Path $runtimeRepoRoot -Parent
    $SharedSecretRoot = Join-Path $runtimeWorkspaceParent "qa-agent-platform\.secrets"
}
$runtimeSecretRoot = [System.IO.Path]::GetFullPath($SharedSecretRoot)

function Invoke-RuntimeCompose {
    param([Parameter(Mandatory)][string[]]$ComposeArguments)

    & docker compose --file $runtimeComposePath --project-name $runtimeProjectName @ComposeArguments
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose failed with exit code $LASTEXITCODE"
    }
}

function Get-RunningServiceContainer {
    param([Parameter(Mandatory)][string]$Service)

    $runtimeContainerId = & docker compose --file $runtimeComposePath --project-name $runtimeProjectName ps --quiet $Service
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to inspect compose service '$Service'."
    }
    return ($runtimeContainerId | Select-Object -First 1)
}

function Assert-PortAvailable {
    param(
        [Parameter(Mandatory)][int]$Port,
        [Parameter(Mandatory)][string]$Service
    )

    if (-not [string]::IsNullOrWhiteSpace((Get-RunningServiceContainer -Service $Service))) {
        return
    }
    $runtimeListener = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue
    if ($null -ne $runtimeListener) {
        throw "Port $Port is already occupied; refusing to start isolated service '$Service'."
    }
}

function Get-RenderedEnvironmentValue {
    param(
        [Parameter(Mandatory)][object]$Environment,
        [Parameter(Mandatory)][string]$Name
    )

    $runtimeProperty = $Environment.PSObject.Properties[$Name]
    if ($null -eq $runtimeProperty) {
        throw "Rendered backend environment is missing '$Name'."
    }
    return [string]$runtimeProperty.Value
}

function Assert-RenderedRuntimeIsolation {
    $runtimeRenderedLines = & docker compose --file $runtimeComposePath --project-name $runtimeProjectName config --format json
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to render the isolated Compose contract."
    }
    try {
        $runtimeRendered = ($runtimeRenderedLines -join "`n") |
            ConvertFrom-Json
    } catch {
        throw "Rendered isolated Compose contract is not valid JSON."
    }

    $runtimeBackend = $runtimeRendered.services.backend
    $runtimePostgres = $runtimeRendered.services.postgres
    if ($null -eq $runtimeBackend -or $null -eq $runtimePostgres) {
        throw "Rendered Compose contract must contain backend and postgres services."
    }

    $runtimeR2dbcUrl = "r2dbc:postgresql://postgres:5432/$runtimeDatabaseName"
    $runtimeJdbcUrl = "jdbc:postgresql://postgres:5432/${runtimeDatabaseName}?sslmode=disable"
    $runtimeExpectedEnvironment = [ordered]@{
        APP_INSTANCE_ID = $runtimeInstanceId
        APP_SOURCE_REF = $runtimeSourceRef
        APP_EXPECTED_DATABASE_NAME = $runtimeDatabaseName
        APP_EXPECTED_DATABASE_HOST = "postgres"
        APP_EXPECTED_DATABASE_PORT = "5432"
        APP_RUNTIME_ISOLATION_REQUIRED = "true"
        SERVER_PORT = [string]$runtimeBackendPort
        APP_DB_RUNTIME_R2DBC_URL = $runtimeR2dbcUrl
        APP_DB_RUNTIME_JDBC_URL = $runtimeJdbcUrl
        APP_DB_MIGRATION_JDBC_URL = $runtimeJdbcUrl
        APP_DB_AUDIT_QUERY_R2DBC_URL = $runtimeR2dbcUrl
        APP_DB_AUDIT_RETENTION_R2DBC_URL = $runtimeR2dbcUrl
    }
    foreach ($runtimeExpectedEntry in $runtimeExpectedEnvironment.GetEnumerator()) {
        $runtimeActualValue = Get-RenderedEnvironmentValue `
            -Environment $runtimeBackend.environment `
            -Name $runtimeExpectedEntry.Key
        if ($runtimeActualValue -ne [string]$runtimeExpectedEntry.Value) {
            throw "Rendered backend environment '$($runtimeExpectedEntry.Key)' does not match the isolated contour."
        }
    }

    if ([string]$runtimePostgres.environment.POSTGRES_DB -ne $runtimeDatabaseName) {
        throw "Rendered PostgreSQL database does not match the isolated contour."
    }
    if ([string]$runtimeBackend.image -ne "qa-agent-platform:push-profile-decision-policy" -or
        [string]$runtimePostgres.image -ne "qa-postgres:push-profile-decision-policy") {
        throw "Rendered Docker image tags are not worktree-specific."
    }

    $runtimeBackendPortMapping = @($runtimeBackend.ports) | Where-Object {
        [string]$_.host_ip -eq "127.0.0.1" -and
        [int]$_.target -eq $runtimeBackendPort -and
        [int]$_.published -eq $runtimeBackendPort
    }
    $runtimePostgresPortMapping = @($runtimePostgres.ports) | Where-Object {
        [string]$_.host_ip -eq "127.0.0.1" -and
        [int]$_.target -eq 5432 -and
        [int]$_.published -eq $runtimePostgresPort
    }
    if ($runtimeBackendPortMapping.Count -ne 1 -or
        $runtimePostgresPortMapping.Count -ne 1) {
        throw "Rendered host port mappings are not isolated."
    }

    $runtimeExpectedPostgresVolume = "$runtimeProjectName-postgres-data"
    $runtimeExpectedBackendVolume = "$runtimeProjectName-backend-state"
    if ([string]$runtimeRendered.volumes.'postgres-data'.name -ne
            $runtimeExpectedPostgresVolume -or
        [string]$runtimeRendered.volumes.'backend-state'.name -ne
            $runtimeExpectedBackendVolume -or
        [string]$runtimeRendered.networks.runtime.name -ne
            "$runtimeProjectName-runtime") {
        throw "Rendered volume or network names are not worktree-specific."
    }
}

function Read-RuntimeSecret {
    param([Parameter(Mandatory)][string]$Name)

    $runtimeSecretPath = Join-Path $runtimeSecretRoot $Name
    return [System.IO.File]::ReadAllText($runtimeSecretPath).Trim()
}

function Assert-MinimumSecretLength {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][int]$MinimumLength
    )

    if ((Read-RuntimeSecret -Name $Name).Length -lt $MinimumLength) {
        throw "Secret file '$Name' must contain at least $MinimumLength characters."
    }
}

function Assert-Base64KeyLength {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][int]$ExpectedBytes
    )

    try {
        $runtimeDecoded = [Convert]::FromBase64String(
            (Read-RuntimeSecret -Name $Name)
        )
    } catch {
        throw "Secret file '$Name' must contain valid Base64."
    }
    if ($runtimeDecoded.Length -ne $ExpectedBytes) {
        throw "Secret file '$Name' must decode to exactly $ExpectedBytes bytes."
    }
}

function Initialize-RuntimeEnvironment {
    $runtimeBranch = (& git -C $runtimeRepoRoot branch --show-current).Trim()
    if ($LASTEXITCODE -ne 0 -or $runtimeBranch -ne $runtimeExpectedBranch) {
        throw "This launcher is restricted to branch '$runtimeExpectedBranch'; current branch is '$runtimeBranch'."
    }
    if ($runtimeBackendPort -eq 8080 -or $runtimePostgresPort -eq 5432 -or $runtimeDatabaseName -eq "ragdb") {
        throw "Isolation defaults overlap the primary runtime contour."
    }
    if (-not (Test-Path -LiteralPath $runtimeSecretRoot -PathType Container)) {
        throw "Secret directory does not exist: $runtimeSecretRoot"
    }

    $runtimeRequiredSecrets = @(
        "postgres-superuser-password",
        "db-migration-password",
        "db-runtime-password",
        "db-audit-query-password",
        "db-audit-retention-password",
        "integration-encryption-key",
        "github-webhook-secret",
        "jira-webhook-secret",
        "audit-cursor-hmac-secret",
        "login-throttle-hmac-secret",
        "signed-context-packet-secret",
        "pushquality-integrity-hmac-secret",
        "iam-bootstrap-password",
        "neo4j-password"
    )
    foreach ($runtimeSecretName in $runtimeRequiredSecrets) {
        $runtimeSecretPath = Join-Path $runtimeSecretRoot $runtimeSecretName
        if (-not (Test-Path -LiteralPath $runtimeSecretPath -PathType Leaf)) {
            throw "Required secret file is missing: $runtimeSecretPath"
        }
    }

    $runtimeDatabaseSecrets = @(
        "postgres-superuser-password",
        "db-migration-password",
        "db-runtime-password",
        "db-audit-query-password",
        "db-audit-retention-password"
    )
    $runtimeDatabaseSecretValues = @{}
    foreach ($runtimeSecretName in $runtimeDatabaseSecrets) {
        Assert-MinimumSecretLength -Name $runtimeSecretName -MinimumLength 16
        $runtimeDatabaseSecretValues[$runtimeSecretName] =
            Read-RuntimeSecret -Name $runtimeSecretName
    }
    if (($runtimeDatabaseSecretValues.Values | Select-Object -Unique).Count -ne
        $runtimeDatabaseSecrets.Count) {
        throw "Every isolated PostgreSQL role must use a distinct password."
    }
    $runtimeDatabaseSecretValues.Clear()

    @(
        "audit-cursor-hmac-secret",
        "login-throttle-hmac-secret",
        "signed-context-packet-secret",
        "pushquality-integrity-hmac-secret",
        "github-webhook-secret",
        "jira-webhook-secret"
    ) | ForEach-Object {
        Assert-MinimumSecretLength -Name $_ -MinimumLength 32
    }
    Assert-Base64KeyLength -Name "integration-encryption-key" -ExpectedBytes 32
    Assert-MinimumSecretLength -Name "neo4j-password" -MinimumLength 1

    $env:COMPOSE_PROJECT_NAME = $runtimeProjectName
    $env:QA_SHARED_SECRET_ROOT = $runtimeSecretRoot.Replace("\", "/")
    $env:PUSH_PROFILE_INSTANCE_ID = $runtimeInstanceId
    $env:PUSH_PROFILE_SOURCE_REF = $runtimeSourceRef
    $env:PUSH_PROFILE_BACKEND_PORT = [string]$runtimeBackendPort
    $env:PUSH_PROFILE_POSTGRES_PORT = [string]$runtimePostgresPort
    $env:PUSH_PROFILE_DB_NAME = $runtimeDatabaseName
    $env:PUSH_PROFILE_BACKEND_IMAGE = "qa-agent-platform:push-profile-decision-policy"
    $env:PUSH_PROFILE_PARSER_IMAGE = "qa-document-parser:push-profile-decision-policy"
    $env:PUSH_PROFILE_POSTGRES_IMAGE = "qa-postgres:push-profile-decision-policy"
    if ($ReuseVerifiedFrontendBundle) {
        $runtimeFrontendManifest = Join-Path $runtimeRepoRoot "src\main\resources\static\assets\.vite\manifest.json"
        if (-not (Test-Path -LiteralPath $runtimeFrontendManifest -PathType Leaf)) {
            throw "A verified frontend manifest is required when -ReuseVerifiedFrontendBundle is used."
        }
        $env:PUSH_PROFILE_SKIP_FRONTEND_BUILD = "true"
    } else {
        $env:PUSH_PROFILE_SKIP_FRONTEND_BUILD = "false"
    }
}

function Invoke-Preflight {
    Initialize-RuntimeEnvironment
    Assert-PortAvailable -Port $runtimeBackendPort -Service "backend"
    Assert-PortAvailable -Port $runtimePostgresPort -Service "postgres"
    Invoke-RuntimeCompose -ComposeArguments @("config", "--quiet")
    Assert-RenderedRuntimeIsolation

    [pscustomobject]@{
        ProjectName = $runtimeProjectName
        InstanceId = $runtimeInstanceId
        SourceRef = $runtimeSourceRef
        BackendPort = $runtimeBackendPort
        PostgresPort = $runtimePostgresPort
        DatabaseName = $runtimeDatabaseName
        ComposeFile = $runtimeComposePath
        SecretRoot = $runtimeSecretRoot
    } | Format-List
}

function Invoke-IsolationVerification {
    Initialize-RuntimeEnvironment

    # Production Actuator endpoints are authenticated. Verify process health
    # through Docker and identity through the immutable container environment;
    # RuntimeIsolationHealthIndicator has already failed startup unless these
    # values match the actual JDBC database observed below.
    $runtimeBackendContainer = Get-RunningServiceContainer -Service "backend"
    if ([string]::IsNullOrWhiteSpace($runtimeBackendContainer)) {
        throw "The isolated backend container is not running."
    }
    $runtimeHealth = (& docker inspect $runtimeBackendContainer --format "{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}").Trim()
    if ($LASTEXITCODE -ne 0 -or $runtimeHealth -ne "healthy") {
        throw "Isolated backend Docker health is '$runtimeHealth'."
    }

    $runtimeContainerEnvironment = @{}
    $runtimeEnvironmentLines = & docker inspect $runtimeBackendContainer --format "{{range .Config.Env}}{{println .}}{{end}}"
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to inspect the isolated backend identity."
    }
    foreach ($runtimeEnvironmentLine in $runtimeEnvironmentLines) {
        $runtimeEnvironmentParts = $runtimeEnvironmentLine.Split("=", 2)
        if ($runtimeEnvironmentParts.Count -eq 2) {
            $runtimeContainerEnvironment[$runtimeEnvironmentParts[0]] = $runtimeEnvironmentParts[1]
        }
    }
    if (($runtimeContainerEnvironment["APP_INSTANCE_ID"] -ne $runtimeInstanceId) -or
        ($runtimeContainerEnvironment["APP_SOURCE_REF"] -ne $runtimeSourceRef) -or
        ($runtimeContainerEnvironment["APP_EXPECTED_DATABASE_NAME"] -ne $runtimeDatabaseName)) {
        throw "Backend container identity does not match the isolated contour."
    }

    $runtimeActualDatabase = (& docker compose --file $runtimeComposePath --project-name $runtimeProjectName exec -T postgres psql -U user -d $runtimeDatabaseName -Atc "select current_database()") | Select-Object -Last 1
    if ($LASTEXITCODE -ne 0 -or $runtimeActualDatabase.Trim() -ne $runtimeDatabaseName) {
        throw "PostgreSQL current_database() does not match '$runtimeDatabaseName'."
    }

    $runtimeFlywayRows = (& docker compose --file $runtimeComposePath --project-name $runtimeProjectName exec -T postgres psql -U user -d $runtimeDatabaseName -Atc "select count(*) from flyway_schema_history") | Select-Object -Last 1
    if ($LASTEXITCODE -ne 0 -or [int]$runtimeFlywayRows -le 0) {
        throw "Flyway history is missing in the isolated database."
    }

    $runtimeMarkerSql = "create table if not exists public.worktree_isolation_marker (instance_id text primary key, source_ref text not null); insert into public.worktree_isolation_marker(instance_id, source_ref) values ('$runtimeInstanceId', '$runtimeSourceRef') on conflict (instance_id) do update set source_ref = excluded.source_ref;"
    & docker compose --file $runtimeComposePath --project-name $runtimeProjectName exec -T postgres psql -U user -d $runtimeDatabaseName -v ON_ERROR_STOP=1 -c $runtimeMarkerSql | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to write the isolated database marker."
    }

    $runtimePrimaryContainer = (& docker ps --filter "name=^/rag-postgres$" --format "{{.Names}}" | Select-Object -First 1)
    $runtimePrimaryMarkerAbsent = $null
    if ($runtimePrimaryContainer -eq "rag-postgres") {
        $runtimePrimaryMarkerAbsent = ((& docker exec rag-postgres psql -U user -d ragdb -Atc "select to_regclass('public.worktree_isolation_marker') is null") | Select-Object -Last 1).Trim()
    }

    & docker compose --file $runtimeComposePath --project-name $runtimeProjectName exec -T postgres psql -U user -d $runtimeDatabaseName -v ON_ERROR_STOP=1 -c "drop table public.worktree_isolation_marker" | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to remove the isolated database marker after verification."
    }
    if ($runtimePrimaryContainer -eq "rag-postgres" -and $runtimePrimaryMarkerAbsent -ne "t") {
        throw "Isolation marker is visible in the primary database."
    }

    [pscustomobject]@{
        Health = $runtimeHealth
        InstanceId = $runtimeContainerEnvironment["APP_INSTANCE_ID"]
        SourceRef = $runtimeContainerEnvironment["APP_SOURCE_REF"]
        ExpectedDatabase = $runtimeContainerEnvironment["APP_EXPECTED_DATABASE_NAME"]
        ActualDatabase = $runtimeActualDatabase.Trim()
        FlywayRows = [int]$runtimeFlywayRows
        PrimaryMarkerAbsent = $runtimePrimaryMarkerAbsent
    } | Format-List
}

switch ($Action) {
    "Preflight" {
        Invoke-Preflight
    }
    "UpDatabase" {
        Invoke-Preflight
        Invoke-RuntimeCompose -ComposeArguments @("up", "--detach", "--build", "--wait", "--wait-timeout", "180", "postgres")
    }
    "Up" {
        Invoke-Preflight
        Invoke-RuntimeCompose -ComposeArguments @("up", "--detach", "--build", "--wait", "--wait-timeout", "300")
        Invoke-IsolationVerification
    }
    "Status" {
        Initialize-RuntimeEnvironment
        Invoke-RuntimeCompose -ComposeArguments @("ps")
    }
    "Verify" {
        Invoke-IsolationVerification
    }
    "Down" {
        Initialize-RuntimeEnvironment
        Invoke-RuntimeCompose -ComposeArguments @("down", "--remove-orphans")
        $runtimePrimaryServices = & docker ps --filter "name=^/rag-(app|postgres)$" --format "{{.Names}}: {{.Status}}"
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to verify the primary runtime after isolated shutdown."
        }
        $runtimePrimaryServices
    }
}
