[CmdletBinding()]
param(
    [string]$ComposeFile = '',

    [string]$EvidenceDirectory = '',

    [ValidateRange(1024, 65535)]
    [int]$HttpsPort = 18443,

    [switch]$SkipBuild,

    [switch]$KeepStack
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repositoryRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
if ([string]::IsNullOrWhiteSpace($ComposeFile)) {
    $ComposeFile = Join-Path $PSScriptRoot 'local-runtime\docker-compose.yml'
}
if ([string]::IsNullOrWhiteSpace($EvidenceDirectory)) {
    $EvidenceDirectory = Join-Path $repositoryRoot 'build\iam-runtime-validation\evidence'
}
$resolvedCompose = [System.IO.Path]::GetFullPath($ComposeFile)
$resolvedEvidence = [System.IO.Path]::GetFullPath($EvidenceDirectory)
$configurationGate = Join-Path $PSScriptRoot 'Test-IamProductionConfiguration.ps1'
$httpsSmoke = Join-Path $PSScriptRoot 'Invoke-IamProductionHttpsSmoke.ps1'
$baseUrl = [Uri]"https://localhost:$HttpsPort"
$composeArguments = @('compose', '-f', $resolvedCompose)
$completed = $false
$stackStarted = $false

$environmentNames = @(
    'COMPOSE_PROJECT_NAME',
    'IAM_RUNTIME_HTTPS_PORT',
    'IAM_RUNTIME_OLLAMA_BASE_URL',
    'SPRING_PROFILES_ACTIVE',
    'POSTGRES_SUPERUSER_PASSWORD',
    'APP_DB_MIGRATION_PASSWORD',
    'APP_DB_RUNTIME_PASSWORD',
    'APP_DB_AUDIT_QUERY_PASSWORD',
    'APP_DB_AUDIT_RETENTION_PASSWORD',
    'APP_INTEGRATIONS_NEO4J_PASSWORD',
    'APP_SECURITY_DEPLOYMENT_EXPECTED_REPLICAS',
    'SERVER_FORWARD_HEADERS_STRATEGY',
    'APP_SECURITY_DEPLOYMENT_TRUSTED_PROXY_FORWARDED_HEADERS',
    'APP_SECURITY_CORS_ALLOWED_ORIGIN_PATTERNS',
    'APP_SECURITY_IAM_BOOTSTRAP_ENABLED',
    'APP_SECURITY_IAM_BOOTSTRAP_USERNAME',
    'APP_SECURITY_IAM_BOOTSTRAP_DISPLAY_NAME',
    'APP_SECURITY_IAM_BOOTSTRAP_EMAIL',
    'APP_SECURITY_IAM_BOOTSTRAP_PASSWORD',
    'APP_SECURITY_IAM_AUDIT_RETENTION_DAYS',
    'APP_SECURITY_IAM_AUDIT_MONITORING_INTERVAL',
    'APP_SECURITY_IAM_AUDIT_MONITORING_INITIAL_DELAY',
    'APP_SECURITY_IAM_AUDIT_RETENTION_OWNER',
    'APP_SECURITY_IAM_AUDIT_ACCESS_OWNER',
    'APP_SECURITY_IAM_AUDIT_PII_OWNER',
    'APP_SECURITY_IAM_AUDIT_POLICY_REFERENCE'
)
$originalEnvironment = @{}
foreach ($name in $environmentNames) {
    $originalEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

$previousCertificateCallback = [System.Net.ServicePointManager]::ServerCertificateValidationCallback
$previousSecurityProtocol = [System.Net.ServicePointManager]::SecurityProtocol

# Windows PowerShell 5.1 may invoke a script-block TLS callback on a thread
# without a PowerShell runspace. Use a native delegate for this localhost-only,
# self-signed validation endpoint and restore the process callback in finally.
if (-not ('IamLocalRuntimeCertificateValidation' -as [type])) {
    Add-Type -TypeDefinition @'
using System.Net.Security;

public static class IamLocalRuntimeCertificateValidation
{
    public static readonly RemoteCertificateValidationCallback AcceptLocalCertificate =
        delegate { return true; };
}
'@
}

function New-RuntimeSecret {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
        return (([Convert]::ToBase64String($bytes) -replace '[+/=]', 'x') + '!Aa9')
    } finally {
        $generator.Dispose()
        [Array]::Clear($bytes, 0, $bytes.Length)
    }
}

function Set-ProcessEnvironmentValue {
    param([string]$Name, [string]$Value)
    [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
}

function Remove-ProcessEnvironmentValue {
    param([string]$Name)
    [Environment]::SetEnvironmentVariable($Name, $null, 'Process')
}

function Invoke-Docker {
    param([string[]]$Arguments, [switch]$IgnoreFailure)
    & docker @Arguments
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0 -and -not $IgnoreFailure) {
        throw "Docker command failed with exit code $exitCode."
    }
    return $exitCode
}

function Invoke-Compose {
    param([string[]]$Arguments, [switch]$IgnoreFailure)
    return Invoke-Docker -Arguments ($composeArguments + $Arguments) -IgnoreFailure:$IgnoreFailure
}

function Convert-ResponseContentToText {
    param([object]$Content)
    if ($Content -is [byte[]]) {
        return [System.Text.Encoding]::UTF8.GetString($Content)
    }
    return [string]$Content
}

function Invoke-LocalRequest {
    param(
        [string]$Path,
        [string]$Method = 'GET',
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session,
        [hashtable]$Headers = @{},
        [string]$Body = ''
    )
    $uri = [Uri]::new($baseUrl, $Path)
    $parameters = @{
        Uri = $uri
        Method = $Method
        Headers = $Headers
        UseBasicParsing = $true
        MaximumRedirection = 0
    }
    if ($null -ne $Session) { $parameters.WebSession = $Session }
    if (-not [string]::IsNullOrEmpty($Body)) {
        $parameters.Body = $Body
        $parameters.ContentType = 'application/json'
    }
    try {
        try {
            $response = Invoke-WebRequest @parameters
            return [pscustomobject]@{
                status = [int]$response.StatusCode
                headers = $response.Headers
                body = Convert-ResponseContentToText $response.Content
            }
        } catch [System.Net.WebException] {
            $response = $_.Exception.Response
            if ($null -eq $response) { throw }
            $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
            try { $body = $reader.ReadToEnd() } finally { $reader.Dispose() }
            return [pscustomobject]@{
                status = [int]$response.StatusCode
                headers = $response.Headers
                body = $body
            }
        }
    } finally {
        # Windows PowerShell 5.1 copies -Headers into WebRequestSession.Headers.
        # Keep headers request-scoped so negative CSRF checks cannot silently
        # reuse a token sent by an earlier request.
        if ($null -ne $Session) { $Session.Headers.Clear() }
    }
}

function Get-CsrfToken {
    param([Microsoft.PowerShell.Commands.WebRequestSession]$Session)
    $cookie = $Session.Cookies.GetCookies($baseUrl) |
        Where-Object { $_.Name -eq 'XSRF-TOKEN' } |
        Select-Object -First 1
    if ($null -eq $cookie) { return '' }
    return [System.Net.WebUtility]::UrlDecode($cookie.Value)
}

function Assert-Status {
    param([object]$Response, [int[]]$Expected, [string]$Operation)
    if ($Expected -notcontains [int]$Response.status) {
        $safeBody = if ([string]::IsNullOrWhiteSpace([string]$Response.body)) {
            '<empty>'
        } else {
            ([string]$Response.body).Substring(0, [Math]::Min(500, ([string]$Response.body).Length))
        }
        throw "$Operation returned HTTP $($Response.status); response=$safeBody"
    }
}

function Open-AuthenticatedSession {
    param([string]$Username, [string]$Password)
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $bootstrap = Invoke-LocalRequest -Path '/api/v1/auth/me' -Session $session
    Assert-Status -Response $bootstrap -Expected @(401) -Operation 'CSRF bootstrap'
    $csrf = Get-CsrfToken $session
    if ([string]::IsNullOrWhiteSpace($csrf)) {
        throw 'Authentication session did not receive an XSRF-TOKEN cookie.'
    }
    $payload = @{ username = $Username; password = $Password } | ConvertTo-Json -Compress
    $login = Invoke-LocalRequest -Path '/api/v1/auth/login' -Method 'POST' -Session $session `
        -Headers @{ 'X-XSRF-TOKEN' = $csrf } -Body $payload
    Assert-Status -Response $login -Expected @(200) -Operation "Login for $Username"
    return $session
}

function Invoke-AuthenticatedJson {
    param(
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session,
        [string]$Path,
        [string]$Method,
        [object]$Payload
    )
    $csrf = Get-CsrfToken $Session
    $headers = @{}
    if (-not [string]::IsNullOrWhiteSpace($csrf)) {
        $headers['X-XSRF-TOKEN'] = $csrf
    }
    $body = if ($null -eq $Payload) { '' } else { $Payload | ConvertTo-Json -Depth 8 -Compress }
    return Invoke-LocalRequest -Path $Path -Method $Method -Session $Session -Headers $headers -Body $body
}

function Close-AuthenticatedSession {
    param([Microsoft.PowerShell.Commands.WebRequestSession]$Session)
    if ($null -eq $Session) { return }
    $csrf = Get-CsrfToken $Session
    if ([string]::IsNullOrWhiteSpace($csrf)) { return }
    [void](Invoke-LocalRequest -Path '/api/v1/auth/logout' -Method 'POST' -Session $Session `
        -Headers @{ 'X-XSRF-TOKEN' = $csrf })
}

function Complete-TemporaryCredential {
    param([string]$Username, [string]$TemporaryPassword, [string]$PermanentPassword)
    $session = Open-AuthenticatedSession -Username $Username -Password $TemporaryPassword
    try {
        $response = Invoke-AuthenticatedJson -Session $session -Path '/api/v1/users/me/password' `
            -Method 'POST' -Payload @{
                currentPassword = $TemporaryPassword
                newPassword = $PermanentPassword
            }
        Assert-Status -Response $response -Expected @(204) -Operation "Password change for $Username"
    } finally {
        Close-AuthenticatedSession $session
    }
}

function Wait-ForApplication {
    param([int]$TimeoutSeconds = 360)
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds($TimeoutSeconds)
    do {
        try {
            $response = Invoke-LocalRequest -Path '/actuator/health'
            if ($response.status -eq 200) {
                $health = $response.body | ConvertFrom-Json
                if ([string]$health.status -eq 'UP') { return }
            }
        } catch {
            # The TLS proxy may be ready before the application accepts traffic.
        }

        $exitedContainer = [string](& docker @composeArguments ps --status exited -q rag-app 2>$null)
        if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace($exitedContainer)) {
            & docker @composeArguments logs --tail 200 rag-app
            throw 'Application container exited before it became healthy.'
        }
        Start-Sleep -Seconds 2
    } while ([DateTimeOffset]::UtcNow -lt $deadline)

    [void](Invoke-Compose -Arguments @('ps') -IgnoreFailure)
    [void](Invoke-Compose -Arguments @('logs', '--tail', '200', 'rag-app') -IgnoreFailure)
    throw "Application did not become healthy within $TimeoutSeconds seconds."
}

function Read-Evidence {
    param([string]$Path)
    return Get-Content -Raw -LiteralPath $Path | ConvertFrom-Json
}

function Invoke-PostgresScalar {
    param([string]$Sql)
    $output = & docker @composeArguments exec -T postgres `
        psql -X -U user -d ragdb -Atc $Sql 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw 'PostgreSQL runtime evidence query failed.'
    }
    return ([string]$output).Trim()
}

if (-not (Test-Path -LiteralPath $resolvedCompose -PathType Leaf)) {
    throw "Local runtime Compose file does not exist: $resolvedCompose"
}
if (-not (Test-Path -LiteralPath $configurationGate -PathType Leaf) -or
        -not (Test-Path -LiteralPath $httpsSmoke -PathType Leaf)) {
    throw 'IAM validation scripts are missing.'
}

New-Item -ItemType Directory -Path $resolvedEvidence -Force | Out-Null
$bootstrapEvidencePath = Join-Path $resolvedEvidence 'bootstrap-running-stack.json'
$postBootstrapEvidencePath = Join-Path $resolvedEvidence 'post-bootstrap-running-stack.json'
$httpsEvidencePath = Join-Path $resolvedEvidence 'https-smoke.json'
$summaryEvidencePath = Join-Path $resolvedEvidence 'local-runtime-summary.json'

$bootstrapUsername = 'runtime.bootstrap.admin'
$secondAdminUsername = 'runtime.second.admin'
$standardUsername = 'runtime.standard.user'
$bootstrapPassword = New-RuntimeSecret
$secondAdminPassword = New-RuntimeSecret
$standardPassword = New-RuntimeSecret

try {
    [System.Net.ServicePointManager]::SecurityProtocol = `
        [System.Net.ServicePointManager]::SecurityProtocol -bor [System.Net.SecurityProtocolType]::Tls12
    [System.Net.ServicePointManager]::ServerCertificateValidationCallback = `
        [IamLocalRuntimeCertificateValidation]::AcceptLocalCertificate

    Set-ProcessEnvironmentValue 'COMPOSE_PROJECT_NAME' 'qa-iam-runtime-validation'
    Set-ProcessEnvironmentValue 'IAM_RUNTIME_HTTPS_PORT' ([string]$HttpsPort)
    Set-ProcessEnvironmentValue 'IAM_RUNTIME_OLLAMA_BASE_URL' 'http://host.docker.internal:11434'
    Set-ProcessEnvironmentValue 'SPRING_PROFILES_ACTIVE' 'production'
    Set-ProcessEnvironmentValue 'POSTGRES_SUPERUSER_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_DB_MIGRATION_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_DB_RUNTIME_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_DB_AUDIT_QUERY_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_DB_AUDIT_RETENTION_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_INTEGRATIONS_NEO4J_PASSWORD' (New-RuntimeSecret)
    Set-ProcessEnvironmentValue 'APP_SECURITY_DEPLOYMENT_EXPECTED_REPLICAS' '1'
    Set-ProcessEnvironmentValue 'SERVER_FORWARD_HEADERS_STRATEGY' 'framework'
    Set-ProcessEnvironmentValue 'APP_SECURITY_DEPLOYMENT_TRUSTED_PROXY_FORWARDED_HEADERS' 'true'
    Set-ProcessEnvironmentValue 'APP_SECURITY_CORS_ALLOWED_ORIGIN_PATTERNS' ''
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_RETENTION_DAYS' '365'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_MONITORING_INTERVAL' '15m'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_MONITORING_INITIAL_DELAY' '1m'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_RETENTION_OWNER' 'local-runtime-security-owner'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_ACCESS_OWNER' 'local-runtime-platform-owner'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_PII_OWNER' 'local-runtime-privacy-owner'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_AUDIT_POLICY_REFERENCE' 'LOCAL-RUNTIME-IAM-POLICY-VALIDATION'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_ENABLED' 'true'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_USERNAME' $bootstrapUsername
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_DISPLAY_NAME' 'Runtime Bootstrap Administrator'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_EMAIL' 'runtime.bootstrap.admin@local.test'
    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_PASSWORD' $bootstrapPassword

    [void](Invoke-Compose -Arguments @('down', '--volumes', '--remove-orphans') -IgnoreFailure)
    & $configurationGate -Phase Bootstrap -ComposeFile $resolvedCompose `
        -EnvironmentFile (Join-Path $resolvedEvidence 'missing.env') `
        -EvidencePath $bootstrapEvidencePath

    if (-not $SkipBuild) {
        [void](Invoke-Compose -Arguments @('build', '--quiet', 'rag-app'))
    }
    $stackStarted = $true
    [void](Invoke-Compose -Arguments @('up', '-d', 'postgres', 'neo4j', 'rag-app', 'edge'))
    Wait-ForApplication

    # Re-run the bootstrap phase against the actual stack to prove one running
    # application instance and the complete migration chain.
    & $configurationGate -Phase Bootstrap -ComposeFile $resolvedCompose `
        -EnvironmentFile (Join-Path $resolvedEvidence 'missing.env') -VerifyRunningStack `
        -EvidencePath $bootstrapEvidencePath

    $adminSession = Open-AuthenticatedSession -Username $bootstrapUsername -Password $bootstrapPassword
    try {
        $rolesResponse = Invoke-AuthenticatedJson -Session $adminSession `
            -Path '/api/v1/admin/roles' -Method 'GET' -Payload $null
        Assert-Status -Response $rolesResponse -Expected @(200) -Operation 'Read IAM roles'
        # Windows PowerShell 5.1 preserves a top-level JSON array as one
        # pipeline object. Parse first so the following pipeline enumerates the
        # roles instead of treating ADMIN and USER as one multi-valued object.
        $rolesDocument = $rolesResponse.body | ConvertFrom-Json
        $adminRole = @($rolesDocument | Where-Object { $_.code -eq 'ADMIN' }) |
            Select-Object -First 1
        if ($null -eq $adminRole) { throw 'ADMIN role was not returned by the runtime API.' }
        $adminRoleId = [Guid]::Empty
        if (-not [Guid]::TryParse([string]$adminRole.id, [ref]$adminRoleId)) {
            throw 'ADMIN role returned an invalid identifier.'
        }

        $secondAdminCreate = Invoke-AuthenticatedJson -Session $adminSession `
            -Path '/api/v1/admin/users' -Method 'POST' -Payload @{
                username = $secondAdminUsername
                displayName = 'Runtime Second Administrator'
                email = 'runtime.second.admin@local.test'
                reason = 'Local production-like runtime validation'
            }
        Assert-Status -Response $secondAdminCreate -Expected @(201) -Operation 'Create second administrator'
        $secondAdminCreated = $secondAdminCreate.body | ConvertFrom-Json

        $reauth = Invoke-AuthenticatedJson -Session $adminSession `
            -Path '/api/v1/auth/reauthenticate' -Method 'POST' `
            -Payload @{ password = $bootstrapPassword }
        Assert-Status -Response $reauth -Expected @(200) -Operation 'Administrator reauthentication'

        $assignAdmin = Invoke-AuthenticatedJson -Session $adminSession `
            -Path "/api/v1/admin/users/$($secondAdminCreated.user.id)/access" -Method 'PUT' -Payload @{
                roleIds = @($adminRoleId.ToString())
                directPermissions = @()
                version = [long]$secondAdminCreated.user.version
                reason = 'Establish two-administrator rollout invariant'
                confirmed = $true
            }
        Assert-Status -Response $assignAdmin -Expected @(200) -Operation 'Assign ADMIN role'

        $standardCreate = Invoke-AuthenticatedJson -Session $adminSession `
            -Path '/api/v1/admin/users' -Method 'POST' -Payload @{
                username = $standardUsername
                displayName = 'Runtime Standard User'
                email = 'runtime.standard.user@local.test'
                reason = 'Local authorization smoke identity'
            }
        Assert-Status -Response $standardCreate -Expected @(201) -Operation 'Create standard user'
        $standardCreated = $standardCreate.body | ConvertFrom-Json
    } finally {
        Close-AuthenticatedSession $adminSession
    }

    Complete-TemporaryCredential -Username $secondAdminUsername `
        -TemporaryPassword ([string]$secondAdminCreated.temporaryPassword) `
        -PermanentPassword $secondAdminPassword
    Complete-TemporaryCredential -Username $standardUsername `
        -TemporaryPassword ([string]$standardCreated.temporaryPassword) `
        -PermanentPassword $standardPassword

    $secondAdminSession = Open-AuthenticatedSession `
        -Username $secondAdminUsername -Password $secondAdminPassword
    try {
        $secondAdminAccess = Invoke-AuthenticatedJson -Session $secondAdminSession `
            -Path '/api/v1/admin/users?page=0&size=1' -Method 'GET' -Payload $null
        Assert-Status -Response $secondAdminAccess -Expected @(200) `
            -Operation 'Second administrator access check'
    } finally {
        Close-AuthenticatedSession $secondAdminSession
    }

    $standardSession = Open-AuthenticatedSession -Username $standardUsername -Password $standardPassword
    try {
        $standardDenied = Invoke-AuthenticatedJson -Session $standardSession `
            -Path '/api/v1/admin/users?page=0&size=1' -Method 'GET' -Payload $null
        Assert-Status -Response $standardDenied -Expected @(403) -Operation 'Standard user deny check'
    } finally {
        Close-AuthenticatedSession $standardSession
    }

    Set-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_ENABLED' 'false'
    Remove-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_USERNAME'
    Remove-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_DISPLAY_NAME'
    Remove-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_EMAIL'
    Remove-ProcessEnvironmentValue 'APP_SECURITY_IAM_BOOTSTRAP_PASSWORD'
    [void](Invoke-Compose -Arguments @('up', '-d', '--force-recreate', '--no-deps', 'rag-app'))
    Wait-ForApplication

    & $configurationGate -Phase PostBootstrap -ComposeFile $resolvedCompose `
        -EnvironmentFile (Join-Path $resolvedEvidence 'missing.env') -VerifyRunningStack `
        -EvidencePath $postBootstrapEvidencePath

    $adminCredential = New-Object System.Management.Automation.PSCredential(
        $bootstrapUsername,
        (ConvertTo-SecureString $bootstrapPassword -AsPlainText -Force)
    )
    $userCredential = New-Object System.Management.Automation.PSCredential(
        $standardUsername,
        (ConvertTo-SecureString $standardPassword -AsPlainText -Force)
    )
    & $httpsSmoke -BaseUrl $baseUrl -UserCredential $userCredential `
        -AdminCredential $adminCredential -Operator 'development-operator' `
        -ChangeTicket 'LOCAL-IAM-RUNTIME-VALIDATION' -EvidencePath $httpsEvidencePath

    $migrationCount = [int](Invoke-PostgresScalar `
        "SELECT count(*) FROM flyway_schema_history WHERE version = '415' AND success")
    $userCount = [int](Invoke-PostgresScalar 'SELECT count(*) FROM iam_users')
    $adminCount = [int](Invoke-PostgresScalar `
        "SELECT count(DISTINCT u.id) FROM iam_users u JOIN iam_user_roles ur ON ur.user_id=u.id JOIN iam_roles r ON r.id=ur.role_id WHERE u.status='ACTIVE' AND u.account_type='HUMAN' AND u.interactive_login_allowed AND r.code='ADMIN' AND NOT r.is_archived")
    $auditCount = [int](Invoke-PostgresScalar 'SELECT count(*) FROM iam_security_audit_events')
    $databaseRoleCount = [int](Invoke-PostgresScalar `
        "SELECT count(*) FROM pg_roles WHERE rolname IN ('qa_migrator','qa_runtime','qa_audit_retention')")

    $bootstrapEvidence = Read-Evidence $bootstrapEvidencePath
    $postBootstrapEvidence = Read-Evidence $postBootstrapEvidencePath
    $smokeEvidence = Read-Evidence $httpsEvidencePath
    $sourceCommit = (& git -C $repositoryRoot rev-parse HEAD 2>$null)
    if ($LASTEXITCODE -ne 0) { $sourceCommit = '' }
    $imageId = (& docker image inspect qa-agent-platform-iam-runtime-validation:local `
        --format '{{.Id}}' 2>$null)
    if ($LASTEXITCODE -ne 0) { $imageId = '' }

    $summary = [ordered]@{
        schemaVersion = 1
        evidenceType = 'iam-local-production-like-runtime'
        scope = 'local-production-like'
        capturedAt = [DateTimeOffset]::UtcNow.ToString('o')
        sourceCommit = ([string]$sourceCommit).Trim()
        imageId = ([string]$imageId).Trim()
        composeSha256 = (Get-FileHash -LiteralPath $resolvedCompose -Algorithm SHA256).Hash.ToLowerInvariant()
        passed = [bool]($bootstrapEvidence.passed -and $postBootstrapEvidence.passed `
            -and $smokeEvidence.passed -and $migrationCount -eq 1 `
            -and $userCount -ge 3 -and $adminCount -ge 2 `
            -and $auditCount -gt 0 -and $databaseRoleCount -eq 3)
        checks = @(
            [ordered]@{ name = 'bootstrap-running-stack'; passed = [bool]$bootstrapEvidence.passed; detail = "$(@($bootstrapEvidence.checks | Where-Object passed).Count)/$(@($bootstrapEvidence.checks).Count)" },
            [ordered]@{ name = 'post-bootstrap-running-stack'; passed = [bool]$postBootstrapEvidence.passed; detail = "$(@($postBootstrapEvidence.checks | Where-Object passed).Count)/$(@($postBootstrapEvidence.checks).Count)" },
            [ordered]@{ name = 'https-security-smoke'; passed = [bool]$smokeEvidence.passed; detail = "$(@($smokeEvidence.checks | Where-Object passed).Count)/$(@($smokeEvidence.checks).Count)" },
            [ordered]@{ name = 'flyway-v415'; passed = $migrationCount -eq 1; detail = "successful rows=$migrationCount" },
            [ordered]@{ name = 'runtime-users'; passed = $userCount -ge 3; detail = "users=$userCount" },
            [ordered]@{ name = 'two-active-administrators'; passed = $adminCount -ge 2; detail = "administrators=$adminCount" },
            [ordered]@{ name = 'security-audit-written'; passed = $auditCount -gt 0; detail = "events=$auditCount" },
            [ordered]@{ name = 'database-role-separation'; passed = $databaseRoleCount -eq 3; detail = "roles=$databaseRoleCount" }
        )
    }
    [System.IO.File]::WriteAllText(
        $summaryEvidencePath,
        ($summary | ConvertTo-Json -Depth 8),
        [System.Text.UTF8Encoding]::new($false)
    )
    if (-not $summary.passed) {
        throw 'Local production-like runtime evidence did not pass every check.'
    }

    $completed = $true
    Write-Host "IAM local runtime evidence: $summaryEvidencePath"
    Write-Host "Bootstrap running-stack gate: $(@($bootstrapEvidence.checks | Where-Object passed).Count)/$(@($bootstrapEvidence.checks).Count)"
    Write-Host "Post-bootstrap running-stack gate: $(@($postBootstrapEvidence.checks | Where-Object passed).Count)/$(@($postBootstrapEvidence.checks).Count)"
    Write-Host "HTTPS security smoke: $(@($smokeEvidence.checks | Where-Object passed).Count)/$(@($smokeEvidence.checks).Count)"
} finally {
    if ($completed -and $stackStarted -and -not $KeepStack) {
        [void](Invoke-Compose -Arguments @('down', '--volumes', '--remove-orphans') -IgnoreFailure)
    } elseif (-not $completed -and $stackStarted) {
        Write-Warning 'Validation failed; the isolated stack was left running for diagnostics.'
    }
    [System.Net.ServicePointManager]::ServerCertificateValidationCallback = $previousCertificateCallback
    [System.Net.ServicePointManager]::SecurityProtocol = $previousSecurityProtocol
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $originalEnvironment[$name], 'Process')
    }
    $bootstrapPassword = $null
    $secondAdminPassword = $null
    $standardPassword = $null
}
