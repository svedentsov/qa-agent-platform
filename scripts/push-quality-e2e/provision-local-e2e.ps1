[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [switch]$SkipAdminRecovery
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$secretRoot = Join-Path $repoRoot '.secrets'
$temporaryRoot = Join-Path $repoRoot '.codex-tmp\push-quality-e2e'
$utf8WithoutBom = New-Object System.Text.UTF8Encoding($false)

$adminUsername = 'pcqg-e2e-admin'
$userAUsername = 'pcqg-e2e-user-a'
$userBUsername = 'pcqg-e2e-user-b'
$projectAName = 'PCQG E2E Project A'
$projectBName = 'PCQG E2E Project B'
$profileName = 'PCQG E2E Content-only v1'
$profileVersion = 2
$profileSchemaVersion = 'push-evaluation-profile-v1'
$profileConfigFingerprint = '298ab13915530d28abd45e2146233b5c7b6ca113b23ee2cea5fe9c9f8524270d'
$semanticClusteringThresholdsJson = '{"semanticClustering":{"enabled":true,"profileVersion":"push-semantic-clustering-v1","algorithmVersion":"semantic-cluster-union-v1","candidateIndexVersion":"pgvector-hnsw-cosine-v1","embeddingVersion":"mxbai-embed-large:1.0.0","thresholdVersion":"push-semantic-cosine-ru-v1","cosineThreshold":0.85,"maxCandidatesPerContent":32,"embeddingModelDigest":"468836162de7f81e041c43663fedbbba921dcea9b9fefea135685a39b2d83dd8","normalizationVersion":"push-title-body-nfc-l2-v1","calibrationManifestDigest":"3949e0f187b0c32cbf71020675215255f06997a24b75d2c2eeca4c92f8a140f9","dimensions":1024,"embeddingBatchSize":64,"candidatePageSize":2048}}'
$volumeProfileName = 'PCQG E2E Deterministic volume v1'
$volumeProfileVersion = 1
$volumeProfileConfigFingerprint = 'a225fe13d98b741710cee03a11a6d4b71c3644447972345e98716e808bd9b184'
$volumeThresholdsJson = '{"semanticEvaluation":{"enabled":false},"semanticClustering":{"enabled":false}}'
$incompatibleProfileName = 'ZZ PCQG E2E Incompatible metrics v1'
$incompatibleProfileConfigFingerprint = 'ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff'

New-Item -ItemType Directory -Force -Path $secretRoot, $temporaryRoot | Out-Null

function New-StrongSecret {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
    } finally {
        $generator.Dispose()
    }
    return 'Aa1!' + [BitConverter]::ToString($bytes).Replace('-', '')
}

function Ensure-SecretFile([string]$Name) {
    $path = Join-Path $secretRoot $Name
    if (-not (Test-Path -LiteralPath $path) -or (Get-Item -LiteralPath $path).Length -lt 40) {
        [System.IO.File]::WriteAllText($path, (New-StrongSecret), $utf8WithoutBom)
    }
    return $path
}

function Read-Secret([string]$Path) {
    return [System.IO.File]::ReadAllText((Resolve-Path -LiteralPath $Path))
}

$adminRecoverySecretPath = Ensure-SecretFile 'push-quality-e2e-admin-recovery-password'
$adminSecretPath = Ensure-SecretFile 'push-quality-e2e-admin-password'
$userASecretPath = Ensure-SecretFile 'push-quality-e2e-user-a-password'
$userBSecretPath = Ensure-SecretFile 'push-quality-e2e-user-b-password'

function Read-Csrf([string]$CookieJar, [switch]$AllowMissing) {
    $line = Get-Content -LiteralPath $CookieJar |
            Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
            Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace($line)) {
        if ($AllowMissing) {
            return $null
        }
        throw 'The backend did not issue the XSRF-TOKEN cookie.'
    }
    return [Uri]::UnescapeDataString($line.Split("`t")[-1])
}

function New-E2eSession([string]$Name) {
    $cookieJar = Join-Path $temporaryRoot "$Name.cookies"
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
    & curl.exe --silent --output NUL --cookie-jar $cookieJar "$BaseUrl/api/v1/auth/me"
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to initialize the $Name browser session."
    }
    return [pscustomobject]@{
        Name = $Name
        CookieJar = $cookieJar
        Csrf = Read-Csrf $cookieJar
    }
}

function Invoke-E2eRequest {
    param(
        [Parameter(Mandatory)]$Session,
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        $Payload,
        [int[]]$ExpectedStatus = @(200)
    )

    $requestId = [Guid]::NewGuid().ToString('N')
    $outputPath = Join-Path $temporaryRoot "$requestId.response"
    $bodyPath = Join-Path $temporaryRoot "$requestId.request"
    $arguments = @(
        '--silent',
        '--output', $outputPath,
        '--write-out', '%{http_code}',
        '--cookie', $Session.CookieJar,
        '--cookie-jar', $Session.CookieJar,
        '--header', "X-XSRF-TOKEN: $($Session.Csrf)",
        '--header', 'Accept: application/json',
        '--request', $Method
    )

    if ($null -ne $Payload) {
        $json = $Payload | ConvertTo-Json -Depth 20 -Compress
        [System.IO.File]::WriteAllText($bodyPath, $json, $utf8WithoutBom)
        $arguments += @(
            '--header', 'Content-Type: application/json',
            '--data-binary', ('@' + $bodyPath.Replace('\', '/'))
        )
    }

    try {
        $statusText = & curl.exe @arguments "$BaseUrl$Path"
        if ($LASTEXITCODE -ne 0) {
            throw "HTTP request failed before receiving a response: $Method $Path"
        }
        $status = [int]$statusText
        $responseText = if (Test-Path -LiteralPath $outputPath) {
            [System.IO.File]::ReadAllText((Resolve-Path -LiteralPath $outputPath))
        } else {
            ''
        }
        if ($status -notin $ExpectedStatus) {
            $errorCode = ''
            if (-not [string]::IsNullOrWhiteSpace($responseText)) {
                try {
                    $errorCode = ([string]($responseText | ConvertFrom-Json).code)
                } catch {
                    $errorCode = ''
                }
            }
            throw "Unexpected HTTP $status for $Method $Path (code=$errorCode)"
        }
        $nextCsrf = Read-Csrf $Session.CookieJar -AllowMissing
        if (-not [string]::IsNullOrWhiteSpace($nextCsrf)) {
            $Session.Csrf = $nextCsrf
        }
        if ([string]::IsNullOrWhiteSpace($responseText)) {
            return $null
        }
        return $responseText | ConvertFrom-Json
    } finally {
        Remove-Item -LiteralPath $bodyPath, $outputPath -ErrorAction SilentlyContinue
    }
}

function Login-E2eUser([string]$SessionName, [string]$Username, [string]$Password) {
    if ([string]::IsNullOrWhiteSpace($Password)) {
        throw "Password is missing for $Username."
    }
    $session = New-E2eSession $SessionName
    $response = Invoke-E2eRequest -Session $session -Method POST -Path '/api/v1/auth/login' -Payload @{
        username = $Username
        password = $Password
    }
    return [pscustomobject]@{
        Session = $session
        User = $response.user
    }
}

function Change-E2ePassword($Login, [string]$CurrentPassword, [string]$NewPassword) {
    if ([string]::IsNullOrWhiteSpace($CurrentPassword)) {
        throw 'The current temporary password is missing.'
    }
    if ([string]::IsNullOrWhiteSpace($NewPassword)) {
        throw 'The final password is missing.'
    }
    Invoke-E2eRequest -Session $Login.Session -Method POST -Path '/api/v1/users/me/password' -Payload @{
        currentPassword = $CurrentPassword
        newPassword = $NewPassword
    } -ExpectedStatus @(204) | Out-Null
}

function Recover-E2eAdministrator {
    $temporaryPassword = Read-Secret $adminRecoverySecretPath
    Push-Location $repoRoot
    try {
        & docker compose run --rm --no-deps `
            -e SPRING_PROFILES_ACTIVE=local `
            -e SPRING_MAIN_WEB_APPLICATION_TYPE=none `
            -e APP_SECURITY_IAM_RECOVERY_ENABLED=true `
            -e APP_SECURITY_IAM_RECOVERY_USERNAME=$adminUsername `
            -e 'APP_SECURITY_IAM_RECOVERY_DISPLAY_NAME=Push Quality E2E Admin' `
            -e APP_SECURITY_IAM_RECOVERY_EMAIL=pcqg-e2e-admin@example.invalid `
            -e "APP_SECURITY_IAM_RECOVERY_TEMPORARY_PASSWORD=$temporaryPassword" `
            -e APP_SECURITY_IAM_RECOVERY_OPERATOR=codex-local-e2e `
            -e 'APP_SECURITY_IAM_RECOVERY_REASON=PCQG-E3-12 local E2E provisioning' `
            -e APP_SECURITY_IAM_RECOVERY_CHANGE_TICKET=PCQG-E3-12 `
            rag-app
        if ($LASTEXITCODE -ne 0) {
            throw 'The web-less IAM recovery job failed.'
        }
    } finally {
        Pop-Location
    }

    $adminLogin = Login-E2eUser 'admin-temporary' $adminUsername $temporaryPassword
    if (-not $adminLogin.User.mustChangePassword) {
        throw 'The recovered E2E administrator did not receive a temporary credential.'
    }
    Change-E2ePassword $adminLogin $temporaryPassword (Read-Secret $adminSecretPath)
}

function Ensure-E2eUser($AdminSession, [string]$Username, [string]$DisplayName) {
    $page = Invoke-E2eRequest -Session $AdminSession -Method GET `
        -Path ("/api/v1/admin/users?search=$([Uri]::EscapeDataString($Username))&page=0&size=25")
    $existing = @($page.items) | Where-Object { $_.username -eq $Username } | Select-Object -First 1
    if ($null -eq $existing) {
        $created = Invoke-E2eRequest -Session $AdminSession -Method POST -Path '/api/v1/admin/users' -Payload @{
            username = $Username
            displayName = $DisplayName
            email = "$Username@example.invalid"
            reason = 'PCQG-E3-12 project-isolated browser account'
        } -ExpectedStatus @(201)
        return [pscustomobject]@{
            Id = [string]$created.user.id
            TemporaryPassword = [string]$created.temporaryPassword
        }
    }

    $reset = Invoke-E2eRequest -Session $AdminSession -Method POST `
        -Path "/api/v1/admin/users/$($existing.id)/temporary-password" `
        -Payload @{ reason = 'PCQG-E3-12 deterministic credential rotation' }
    return [pscustomobject]@{
        Id = [string]$existing.id
        TemporaryPassword = [string]$reset.temporaryPassword
    }
}

function Activate-E2eUser(
    [string]$SessionName,
    [string]$Username,
    [string]$TemporaryPassword,
    [string]$SecretPath
) {
    $temporaryLogin = Login-E2eUser "$SessionName-temporary" $Username $TemporaryPassword
    if (-not $temporaryLogin.User.mustChangePassword) {
        throw "The $Username account did not receive a temporary credential."
    }
    $finalPassword = Read-Secret $SecretPath
    Change-E2ePassword $temporaryLogin $TemporaryPassword $finalPassword
    return Login-E2eUser $SessionName $Username $finalPassword
}

function Ensure-E2eProject($Login, [string]$ProjectName) {
    $projects = Invoke-E2eRequest -Session $Login.Session -Method GET -Path '/api/v1/tms/projects/active'
    $project = @($projects) | Where-Object { $_.name -eq $ProjectName } | Select-Object -First 1
    if ($null -ne $project) {
        return $project
    }
    return Invoke-E2eRequest -Session $Login.Session -Method POST -Path '/api/v1/tms/projects' -Payload @{
        name = $ProjectName
        description = 'Versioned Push Quality browser E2E project'
        confluenceUrl = $null
        jiraProjectKey = $null
    } -ExpectedStatus @(201)
}

function Ensure-E2eProfile(
    $Project,
    [string]$OwnerUsername,
    [string]$Name,
    [int]$Version,
    [string]$ConfigFingerprint,
    [string]$ThresholdsJson
) {
    if ($Version -lt 1) {
        throw "Invalid Push Quality profile version for $Name."
    }
    if ($ConfigFingerprint -notmatch '^[0-9a-f]{64}$') {
        throw "Invalid Push Quality profile fingerprint for $Name."
    }
    try {
        $null = $ThresholdsJson | ConvertFrom-Json
    } catch {
        throw "Invalid Push Quality profile thresholds for $Name."
    }
    $projectId = [Guid]::Parse([string]$Project.id).ToString()
    $safeOwner = $OwnerUsername.Replace("'", "''")
    $safeName = $Name.Replace("'", "''")
    $safeSchemaVersion = $profileSchemaVersion.Replace("'", "''")
    $safeThresholdsJson = $ThresholdsJson.Replace("'", "''")
    $sql = @"
INSERT INTO push_evaluation_profiles (
    id, project_id, name, version, status, profile_schema_version,
    platform_profile, brand_policy, rules_json, thresholds_json,
    model_capability_profile, calibration_policy, config_fingerprint,
    created_by
)
VALUES (
    gen_random_uuid(), '$projectId', '$safeName', $Version, 'PUBLISHED',
    '$safeSchemaVersion', '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
    '$safeThresholdsJson'::jsonb,
    '{}'::jsonb, '{}'::jsonb, '$ConfigFingerprint', '$safeOwner'
)
ON CONFLICT (project_id, name, version) DO NOTHING;
"@

    $sql | & docker exec --interactive rag-postgres `
        psql --quiet --set ON_ERROR_STOP=1 --username user --dbname ragdb
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to provision the published Push Quality profile for $projectId."
    }
}

if (-not $SkipAdminRecovery) {
    Recover-E2eAdministrator
}

$adminLogin = Login-E2eUser 'admin' $adminUsername (Read-Secret $adminSecretPath)
$userAProvisioning = Ensure-E2eUser $adminLogin.Session $userAUsername 'Push Quality E2E User A'
$userBProvisioning = Ensure-E2eUser $adminLogin.Session $userBUsername 'Push Quality E2E User B'

$userALogin = Activate-E2eUser 'user-a' $userAUsername `
    $userAProvisioning.TemporaryPassword $userASecretPath
$userBLogin = Activate-E2eUser 'user-b' $userBUsername `
    $userBProvisioning.TemporaryPassword $userBSecretPath

$projectA = Ensure-E2eProject $userALogin $projectAName
$projectB = Ensure-E2eProject $userBLogin $projectBName

Ensure-E2eProfile $projectA $userAUsername `
    $profileName $profileVersion $profileConfigFingerprint `
    $semanticClusteringThresholdsJson
Ensure-E2eProfile $projectB $userBUsername `
    $profileName $profileVersion $profileConfigFingerprint `
    $semanticClusteringThresholdsJson
Ensure-E2eProfile $projectA $userAUsername `
    $volumeProfileName $volumeProfileVersion `
    $volumeProfileConfigFingerprint $volumeThresholdsJson
Ensure-E2eProfile $projectB $userBUsername `
    $volumeProfileName $volumeProfileVersion `
    $volumeProfileConfigFingerprint $volumeThresholdsJson
Ensure-E2eProfile $projectA $userAUsername `
    $incompatibleProfileName 1 $incompatibleProfileConfigFingerprint '{}'
Ensure-E2eProfile $projectB $userBUsername `
    $incompatibleProfileName 1 $incompatibleProfileConfigFingerprint '{}'

$ownA = Invoke-E2eRequest -Session $userALogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectA.id)/push-evaluation-profiles"
$ownB = Invoke-E2eRequest -Session $userBLogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectB.id)/push-evaluation-profiles"
$profileA = @($ownA) | Where-Object { $_.name -eq $profileName } | Select-Object -First 1
$profileB = @($ownB) | Where-Object { $_.name -eq $profileName } | Select-Object -First 1
$volumeProfileA = @($ownA) |
    Where-Object { $_.name -eq $volumeProfileName } |
    Select-Object -First 1
$volumeProfileB = @($ownB) |
    Where-Object { $_.name -eq $volumeProfileName } |
    Select-Object -First 1
$incompatibleProfileA = @($ownA) |
    Where-Object { $_.name -eq $incompatibleProfileName } |
    Select-Object -First 1
$incompatibleProfileB = @($ownB) |
    Where-Object { $_.name -eq $incompatibleProfileName } |
    Select-Object -First 1
if (
    $null -eq $profileA -or
    $null -eq $profileB -or
    $null -eq $volumeProfileA -or
    $null -eq $volumeProfileB -or
    $null -eq $incompatibleProfileA -or
    $null -eq $incompatibleProfileB
) {
    throw 'The versioned published Push Quality E2E profile is missing.'
}
Invoke-E2eRequest -Session $userALogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectB.id)/push-evaluation-profiles" `
    -ExpectedStatus @(404) | Out-Null
Invoke-E2eRequest -Session $userBLogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectA.id)/push-evaluation-profiles" `
    -ExpectedStatus @(404) | Out-Null

$runtimeManifest = [ordered]@{
    schemaVersion = 'push-quality-e2e-runtime-v1'
    generatedAt = (Get-Date).ToUniversalTime().ToString('o')
    baseUrl = $BaseUrl
    accounts = @(
        [ordered]@{
            username = $userAUsername
            role = 'USER'
            passwordSecretFile = '.secrets/push-quality-e2e-user-a-password'
            projectId = [string]$projectA.id
        },
        [ordered]@{
            username = $userBUsername
            role = 'USER'
            passwordSecretFile = '.secrets/push-quality-e2e-user-b-password'
            projectId = [string]$projectB.id
        }
    )
    projects = @(
        [ordered]@{ id = [string]$projectA.id; name = [string]$projectA.name; owner = $userAUsername },
        [ordered]@{ id = [string]$projectB.id; name = [string]$projectB.name; owner = $userBUsername }
    )
    publishedProfileCounts = [ordered]@{
        projectA = @($ownA).Count
        projectB = @($ownB).Count
    }
    evaluationProfiles = @(
        [ordered]@{
            id = [string]$profileA.id
            projectId = [string]$projectA.id
            name = [string]$profileA.name
            version = [int]$profileA.version
        },
        [ordered]@{
            id = [string]$profileB.id
            projectId = [string]$projectB.id
            name = [string]$profileB.name
            version = [int]$profileB.version
        },
        [ordered]@{
            id = [string]$volumeProfileA.id
            projectId = [string]$projectA.id
            name = [string]$volumeProfileA.name
            version = [int]$volumeProfileA.version
        },
        [ordered]@{
            id = [string]$volumeProfileB.id
            projectId = [string]$projectB.id
            name = [string]$volumeProfileB.name
            version = [int]$volumeProfileB.version
        },
        [ordered]@{
            id = [string]$incompatibleProfileA.id
            projectId = [string]$projectA.id
            name = [string]$incompatibleProfileA.name
            version = [int]$incompatibleProfileA.version
        },
        [ordered]@{
            id = [string]$incompatibleProfileB.id
            projectId = [string]$projectB.id
            name = [string]$incompatibleProfileB.name
            version = [int]$incompatibleProfileB.version
        }
    )
    dashboardProfileVariants = [ordered]@{
        compatible = [ordered]@{
            name = $profileName
            version = $profileVersion
            profileConfigFingerprint = $profileConfigFingerprint
        }
        incompatible = [ordered]@{
            name = $incompatibleProfileName
            version = 1
            profileConfigFingerprint = $incompatibleProfileConfigFingerprint
        }
    }
    isolation = [ordered]@{
        ownProjectA = 200
        ownProjectB = 200
        crossProjectAtoB = 404
        crossProjectBtoA = 404
    }
}

$manifestPath = Join-Path $repoRoot '.codex-tmp\push-quality-e2e-runtime.json'
[System.IO.File]::WriteAllText(
    $manifestPath,
    ($runtimeManifest | ConvertTo-Json -Depth 20),
    $utf8WithoutBom
)

Get-ChildItem -LiteralPath $temporaryRoot -Filter '*.cookies' |
        Remove-Item -Force -ErrorAction SilentlyContinue

Write-Output (
    "Provisioned $userAUsername/$($projectA.id) and " +
    "$userBUsername/$($projectB.id); own=200, cross=404; " +
    "runtime manifest=.codex-tmp/push-quality-e2e-runtime.json"
)
