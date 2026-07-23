[CmdletBinding()]
param(
    [ValidateSet('Bootstrap', 'PostBootstrap')]
    [string]$Phase = 'PostBootstrap',

    [string[]]$ComposeFile = @(),

    [string]$EnvironmentFile = '',

    [switch]$VerifyRunningStack,

    [string]$EvidencePath = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$checks = New-Object 'System.Collections.Generic.List[object]'
$violations = New-Object 'System.Collections.Generic.List[string]'

$usingDefaultCompose = $ComposeFile.Count -eq 0
if ($usingDefaultCompose) {
    $ComposeFile = @(
        (Join-Path $PSScriptRoot 'local-runtime\docker-compose.yml')
    )
}

$resolvedComposeFiles = @($ComposeFile | ForEach-Object { [System.IO.Path]::GetFullPath($_) })
$resolvedCompose = $resolvedComposeFiles[0]
if ([string]::IsNullOrWhiteSpace($EnvironmentFile)) {
    $EnvironmentFile = if ($usingDefaultCompose) {
        Join-Path $PSScriptRoot '..\..\.env'
    } else {
        Join-Path (Split-Path -Parent $resolvedCompose) '.env'
    }
}
$resolvedEnvironment = [System.IO.Path]::GetFullPath($EnvironmentFile)
$dotenv = @{}
if (Test-Path -LiteralPath $resolvedEnvironment -PathType Leaf) {
    foreach ($line in [System.IO.File]::ReadAllLines($resolvedEnvironment)) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith('#')) { continue }
        $separator = $trimmed.IndexOf('=')
        if ($separator -le 0) { continue }
        $name = $trimmed.Substring(0, $separator).Trim()
        $value = $trimmed.Substring($separator + 1).Trim()
        if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) `
                -or ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        if ($name -match '^[A-Za-z_][A-Za-z0-9_]*$') {
            $dotenv[$name] = $value
        }
    }
}

$composeArguments = @('compose')
foreach ($composePath in $resolvedComposeFiles) {
    $composeArguments += @('-f', $composePath)
}
if (Test-Path -LiteralPath $resolvedEnvironment -PathType Leaf) {
    $composeArguments += @('--env-file', $resolvedEnvironment)
}

function Add-Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    $checks.Add([pscustomobject]@{ name = $Name; passed = $Passed; detail = $Detail })
    if (-not $Passed) {
        $violations.Add($Name)
    }
}

function Get-ProcessEnvironmentValue {
    param([string]$Name)
    $value = [Environment]::GetEnvironmentVariable($Name, 'Process')
    if ($null -ne $value) { return $value.Trim() }
    if ($dotenv.ContainsKey($Name)) { return ([string]$dotenv[$Name]).Trim() }
    return ''
}

function Test-Placeholder {
    param([string]$Value)
    if ([string]::IsNullOrWhiteSpace($Value)) { return $true }
    $normalized = $Value.Trim().ToLowerInvariant()
    $markers = @(
        'replace-with', 'change-me', 'changeme', 'example.invalid', 'example.com',
        '<secret', '<password', '${', 'todo', 'initial.admin'
    )
    foreach ($marker in $markers) {
        if ($normalized.Contains($marker)) { return $true }
    }
    return $normalized.StartsWith('your-') -or $normalized.EndsWith('-here')
}

function Test-OperationalValue {
    param([string]$Name)
    $value = Get-ProcessEnvironmentValue $Name
    return -not (Test-Placeholder $value)
}

function Test-SecretValue {
    param([string]$Name, [int]$MinimumLength)
    $value = Get-ProcessEnvironmentValue $Name
    return $value.Length -ge $MinimumLength -and -not (Test-Placeholder $value)
}

function Write-Evidence {
    param([object]$Evidence)
    $json = $Evidence | ConvertTo-Json -Depth 8
    if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
        $json
        return
    }
    $target = [System.IO.Path]::GetFullPath($EvidencePath)
    $parent = Split-Path -Parent $target
    if (-not [string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    [System.IO.File]::WriteAllText($target, $json, [System.Text.UTF8Encoding]::new($false))
    Write-Host "IAM production configuration evidence: $target"
}

Add-Check 'compose-files-exist' `
    (-not (@($resolvedComposeFiles | Where-Object { -not (Test-Path -LiteralPath $_ -PathType Leaf) }).Count)) `
    'All configured Docker Compose definitions exist.'

$secretNames = @(
    'POSTGRES_SUPERUSER_PASSWORD',
    'APP_DB_MIGRATION_PASSWORD',
    'APP_DB_RUNTIME_PASSWORD',
    'APP_DB_AUDIT_QUERY_PASSWORD',
    'APP_DB_AUDIT_RETENTION_PASSWORD',
    'APP_INTEGRATIONS_NEO4J_PASSWORD'
)
$secretChecks = @($secretNames | ForEach-Object { Test-SecretValue $_ 16 })
Add-Check 'non-placeholder-secrets' (-not ($secretChecks -contains $false)) `
    'All required secrets are at least 16 characters and are not example placeholders.'

$secretFingerprints = @($secretNames | ForEach-Object {
    $value = Get-ProcessEnvironmentValue $_
    if ([string]::IsNullOrEmpty($value)) { return '' }
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($value)
    $hash = [System.Security.Cryptography.SHA256]::Create()
    try { return [Convert]::ToBase64String($hash.ComputeHash($bytes)) }
    finally { $hash.Dispose(); [Array]::Clear($bytes, 0, $bytes.Length) }
})
$nonEmptyFingerprints = @($secretFingerprints | Where-Object { -not [string]::IsNullOrEmpty($_) })
Add-Check 'distinct-secrets' (($nonEmptyFingerprints | Select-Object -Unique).Count -eq $secretNames.Count) `
    'Database owner, migration, runtime, Audit query, Audit retention and Neo4j secrets are pairwise distinct.'

$configuredRetentionDays = Get-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_RETENTION_DAYS'
if ([string]::IsNullOrWhiteSpace($configuredRetentionDays)) { $configuredRetentionDays = '365' }
$retentionDays = 0
$retentionValid = [int]::TryParse(
    $configuredRetentionDays,
    [ref]$retentionDays
) -and $retentionDays -ge 1 -and $retentionDays -le 365
Add-Check 'audit-retention-window' $retentionValid `
    'IAM audit retention is an approved value between 1 and 365 days.'

$auditMetadata = @(
    'APP_SECURITY_IAM_AUDIT_RETENTION_OWNER',
    'APP_SECURITY_IAM_AUDIT_ACCESS_OWNER',
    'APP_SECURITY_IAM_AUDIT_PII_OWNER',
    'APP_SECURITY_IAM_AUDIT_POLICY_REFERENCE'
)
$auditChecks = @($auditMetadata | ForEach-Object { Test-OperationalValue $_ })
Add-Check 'audit-governance-approval' (-not ($auditChecks -contains $false)) `
    'Retention, access and PII owners plus an approved policy reference are present.'

$expectedReplicas = Get-ProcessEnvironmentValue 'APP_SECURITY_DEPLOYMENT_EXPECTED_REPLICAS'
if ([string]::IsNullOrWhiteSpace($expectedReplicas)) { $expectedReplicas = '1' }
Add-Check 'declared-single-instance' ($expectedReplicas -eq '1') `
    'Process-local WebSession and login throttling are declared for exactly one replica.'

$forwardedHeaderStrategy = (Get-ProcessEnvironmentValue 'SERVER_FORWARD_HEADERS_STRATEGY').ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($forwardedHeaderStrategy)) { $forwardedHeaderStrategy = 'none' }
$trustedProxyAttestation = `
    (Get-ProcessEnvironmentValue 'APP_SECURITY_DEPLOYMENT_TRUSTED_PROXY_FORWARDED_HEADERS').ToLowerInvariant()
$forwardedHeaderStrategyValid = @('none', 'framework', 'native') -contains $forwardedHeaderStrategy
$forwardedHeaderTrustValid = $forwardedHeaderStrategyValid -and (
    ($forwardedHeaderStrategy -eq 'none' -and ($trustedProxyAttestation -eq '' -or $trustedProxyAttestation -eq 'false')) `
    -or ($forwardedHeaderStrategy -ne 'none' -and $trustedProxyAttestation -eq 'true')
)
Add-Check 'forwarded-header-trust-boundary' $forwardedHeaderTrustValid `
    'Forwarded headers are ignored or coupled to an attested sanitizing boundary proxy.'

$cors = Get-ProcessEnvironmentValue 'APP_SECURITY_CORS_ALLOWED_ORIGIN_PATTERNS'
$corsValid = $true
if (-not [string]::IsNullOrWhiteSpace($cors)) {
    foreach ($origin in ($cors -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })) {
        $parsed = $null
        if ($origin.Contains('*') -or -not [Uri]::TryCreate($origin, [UriKind]::Absolute, [ref]$parsed) `
                -or $parsed.Scheme -ne 'https' -or $parsed.IsLoopback) {
            $corsValid = $false
        }
    }
}
Add-Check 'production-cors' $corsValid `
    'CORS is same-origin only or contains explicit non-loopback HTTPS origins.'

$bootstrapNames = @(
    'APP_SECURITY_IAM_BOOTSTRAP_USERNAME',
    'APP_SECURITY_IAM_BOOTSTRAP_DISPLAY_NAME',
    'APP_SECURITY_IAM_BOOTSTRAP_EMAIL',
    'APP_SECURITY_IAM_BOOTSTRAP_PASSWORD'
)
$bootstrapEnabled = (Get-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_ENABLED').ToLowerInvariant()
if ($Phase -eq 'Bootstrap') {
    $bootstrapValuesValid = @($bootstrapNames | ForEach-Object { Test-OperationalValue $_ })
    $bootstrapPasswordValid = Test-SecretValue 'APP_SECURITY_IAM_BOOTSTRAP_PASSWORD' 15
    Add-Check 'bootstrap-phase' `
        ($bootstrapEnabled -eq 'true' -and -not ($bootstrapValuesValid -contains $false) -and $bootstrapPasswordValid) `
        'Bootstrap is explicitly enabled with a non-placeholder one-time administrator identity.'
} else {
    $bootstrapValuesAbsent = @($bootstrapNames | ForEach-Object {
        [string]::IsNullOrWhiteSpace((Get-ProcessEnvironmentValue $_))
    })
    Add-Check 'bootstrap-secret-removed' `
        (($bootstrapEnabled -eq '' -or $bootstrapEnabled -eq 'false') -and -not ($bootstrapValuesAbsent -contains $false)) `
        'Bootstrap is disabled and all bootstrap identity/secret environment values are absent.'
}

$composeConfig = $null
if (-not (@($resolvedComposeFiles | Where-Object { -not (Test-Path -LiteralPath $_ -PathType Leaf) }).Count)) {
    $rendered = & docker @composeArguments config --format json 2>&1
    $composeExitCode = $LASTEXITCODE
    if ($composeExitCode -eq 0) {
        try { $composeConfig = ($rendered -join "`n") | ConvertFrom-Json }
        catch { $composeExitCode = 1 }
    }
    Add-Check 'compose-config' ($composeExitCode -eq 0 -and $null -ne $composeConfig) `
        'Docker Compose interpolation and schema validation succeed without exposing values.'
}

if ($null -ne $composeConfig) {
    $app = $composeConfig.services.'rag-app'
    $replicas = 1
    $deployProperty = $app.PSObject.Properties['deploy']
    if ($null -ne $deployProperty) {
        $deploy = $deployProperty.Value
        if ($null -ne $deploy -and $null -ne $deploy.PSObject.Properties['replicas']) {
            $replicas = [int]$deploy.replicas
        }
    }
    Add-Check 'rendered-single-instance' `
        ($replicas -eq 1) `
        'Rendered deployment contains one application replica; the production runtime validates the canonical default.'
    Add-Check 'rendered-production-profile' `
        (@('prod', 'production') -contains ([string]$app.environment.SPRING_PROFILES_ACTIVE).ToLowerInvariant()) `
        'Rendered application uses a hardened production profile.'
}

if ($VerifyRunningStack) {
    $runningServices = @(& docker @composeArguments ps --services --filter status=running 2>$null)
    $runningAppCount = @($runningServices | Where-Object { $_ -eq 'rag-app' }).Count
    Add-Check 'actual-single-running-instance' ($runningAppCount -eq 1) `
        'Exactly one rag-app container is currently running in this Compose project.'

    $migrationCount = & docker @composeArguments exec -T postgres `
        psql -X -U user -d ragdb -Atc "SELECT count(*) FROM flyway_schema_history WHERE version = '415' AND success" 2>$null
    Add-Check 'flyway-v415-applied' ($LASTEXITCODE -eq 0 -and [string]$migrationCount -eq '1') `
        'The target database has the successful IAM migration chain through V415.'

    if ($Phase -eq 'PostBootstrap') {
        $activeAdminCount = & docker @composeArguments exec -T postgres `
            psql -X -U user -d ragdb -Atc "SELECT count(DISTINCT u.id) FROM iam_users u JOIN iam_user_roles ur ON ur.user_id = u.id JOIN iam_roles r ON r.id = ur.role_id WHERE u.status = 'ACTIVE' AND u.account_type = 'HUMAN' AND u.interactive_login_allowed AND r.code = 'ADMIN' AND NOT r.is_archived" 2>$null
        $parsedAdminCount = 0
        $adminCountValid = $LASTEXITCODE -eq 0 -and [int]::TryParse([string]$activeAdminCount, [ref]$parsedAdminCount)
        Add-Check 'two-active-administrators' ($adminCountValid -and $parsedAdminCount -ge 2) `
            'At least two active interactive HUMAN administrators exist in the target database.'

        $legacyDelegationCount = & docker @composeArguments exec -T postgres `
            psql -X -U user -d ragdb -Atc "SELECT count(*) FROM agent_async_delegations WHERE status IN ('READY','RUNNING','RETRY_WAIT','WAITING_CHILDREN','REENTRY_PENDING') AND command_schema_version < 2" 2>$null
        Add-Check 'durable-delegation-schema-2-drained' `
            ($LASTEXITCODE -eq 0 -and [string]$legacyDelegationCount -eq '0') `
            'No non-terminal durable delegation with command schema below version 2 remains.'
    }
}

$commit = (& git -C (Split-Path -Parent $resolvedCompose) rev-parse HEAD 2>$null)
if ($LASTEXITCODE -ne 0) { $commit = '' }
$dirty = $false
if (-not [string]::IsNullOrWhiteSpace([string]$commit)) {
    $dirty = @(& git -C (Split-Path -Parent $resolvedCompose) status --porcelain 2>$null).Count -gt 0
}

$evidence = [ordered]@{
    schemaVersion = 1
    evidenceType = 'iam-production-configuration'
    capturedAt = [DateTimeOffset]::UtcNow.ToString('o')
    phase = $Phase
    composeFiles = @($resolvedComposeFiles | ForEach-Object {
        [ordered]@{
            path = $_
            sha256 = if (Test-Path -LiteralPath $_) {
                (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash.ToLowerInvariant()
            } else { '' }
        }
    })
    sourceCommit = ([string]$commit).Trim()
    sourceWorktreeDirty = $dirty
    verifyRunningStack = [bool]$VerifyRunningStack
    environmentFilePresent = (Test-Path -LiteralPath $resolvedEnvironment -PathType Leaf)
    # Preserve the original field for evidence consumers; composeFiles captures
    # every layer used to render the production deployment.
    composeSha256 = if (Test-Path -LiteralPath $resolvedCompose) {
        (Get-FileHash -LiteralPath $resolvedCompose -Algorithm SHA256).Hash.ToLowerInvariant()
    } else { '' }
    passed = $violations.Count -eq 0
    checks = $checks
}

Write-Evidence $evidence
if ($violations.Count -gt 0) {
    throw "IAM production configuration gate failed: $($violations -join ', ')"
}
