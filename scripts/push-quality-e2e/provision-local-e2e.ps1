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
$readOnlyUsername = 'pcqg-e2e-read-only'
$projectAName = 'PCQG E2E Project A'
$projectBName = 'PCQG E2E Project B'
$evaluatorLifecycleProjectName = 'PCQG E2E Evaluator Lifecycle'
$readOnlyProjectName = 'PCQG E2E Read-only Project'
$profileName = 'PCQG E2E Configurable checks'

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
$readOnlySecretPath = Ensure-SecretFile 'push-quality-e2e-read-only-password'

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
        [hashtable]$Headers = @{},
        [int[]]$ExpectedStatus = @(200)
    )

    $requestId = [Guid]::NewGuid().ToString('N')
    $outputPath = Join-Path $temporaryRoot "$requestId.response"
    $bodyPath = Join-Path $temporaryRoot "$requestId.request"
    $headerPath = Join-Path $temporaryRoot "$requestId.headers"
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
    if ($Headers.Count -gt 0) {
        $headerLines = @($Headers.GetEnumerator() | ForEach-Object {
            "$($_.Key): $($_.Value)"
        })
        [System.IO.File]::WriteAllLines(
            $headerPath,
            [string[]]$headerLines,
            $utf8WithoutBom
        )
        $arguments += @(
            '--header', ('@' + $headerPath.Replace('\', '/'))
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
            $errorMessage = ''
            if (-not [string]::IsNullOrWhiteSpace($responseText)) {
                try {
                    $problem = $responseText | ConvertFrom-Json
                    $errorCode = [string]$problem.code
                    $errorMessage = [string]$problem.message
                    if ([string]::IsNullOrWhiteSpace($errorMessage)) {
                        $errorMessage = [string]$problem.detail
                    }
                    if ([string]::IsNullOrWhiteSpace($errorCode) -and $problem.errors) {
                        $errorCode = [string]$problem.errors[0].code
                    }
                    if ([string]::IsNullOrWhiteSpace($errorMessage) -and $problem.errors) {
                        $errorMessage = [string]$problem.errors[0].message
                    }
                } catch {
                    $errorCode = ''
                    $errorMessage = ''
                }
            }
            throw "Unexpected HTTP $status for $Method $Path (code=$errorCode; message=$errorMessage)"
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
        Remove-Item -LiteralPath $bodyPath, $outputPath, $headerPath `
            -ErrorAction SilentlyContinue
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
        & docker compose `
            -f docker-compose.yml `
            -f docker-compose.local-backend.yml `
            run --rm --no-deps `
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

function Ensure-E2ePushQualityAccess($AdminSession, [string]$UserId) {
    $detail = Invoke-E2eRequest -Session $AdminSession -Method GET `
        -Path "/api/v1/admin/users/$UserId"
    $roleIds = @($detail.roles | ForEach-Object { [string]$_.id })
    if ($roleIds.Count -eq 0) {
        throw "The E2E user $UserId has no IAM role."
    }
    $directPermissions = @(
        @($detail.directPermissions) +
        'PUSH_QUALITY_PROFILE_READ' +
        'PUSH_QUALITY_PROFILE_EDIT' +
        'PUSH_QUALITY_PROFILE_PUBLISH' +
        'PUSH_QUALITY_PROMPT_EDIT' +
        'PUSH_QUALITY_EVALUATOR_CREATE' +
        'PUSH_QUALITY_EVALUATOR_EDIT' +
        'PUSH_QUALITY_EVALUATOR_ARCHIVE' +
        'PUSH_QUALITY_EVALUATOR_RESTORE' +
        'PUSH_QUALITY_EVALUATOR_DELETE' +
        'PUSH_QUALITY_DICTIONARY_EDIT'
    ) | Sort-Object -Unique
    Invoke-E2eRequest -Session $AdminSession -Method PUT `
        -Path "/api/v1/admin/users/$UserId/access" `
        -Payload @{
            roleIds = $roleIds
            directPermissions = $directPermissions
            version = [long]$detail.version
            reason = 'Push Quality v1 configurable evaluator E2E access'
            confirmed = $false
        } | Out-Null
}

function Ensure-E2ePushQualityReadOnlyAccess(
    $AdminSession,
    [string]$UserId
) {
    $detail = Invoke-E2eRequest -Session $AdminSession -Method GET `
        -Path "/api/v1/admin/users/$UserId"
    $roleIds = @($detail.roles | ForEach-Object { [string]$_.id })
    if ($roleIds.Count -eq 0) {
        throw "The read-only E2E user $UserId has no IAM role."
    }
    $forbidden = @(
        'PUSH_QUALITY_PROFILE_EDIT',
        'PUSH_QUALITY_PROFILE_PUBLISH',
        'PUSH_QUALITY_PROMPT_EDIT',
        'PUSH_QUALITY_LLM_TRACE_READ',
        'PUSH_QUALITY_DICTIONARY_EDIT'
    )
    $directPermissions = @(@(
        @($detail.directPermissions | Where-Object {
            $forbidden -notcontains [string]$_
        }) +
        'PUSH_QUALITY_PROFILE_READ'
    ) | Sort-Object -Unique)
    Invoke-E2eRequest -Session $AdminSession -Method PUT `
        -Path "/api/v1/admin/users/$UserId/access" `
        -Payload @{
            roleIds = $roleIds
            directPermissions = $directPermissions
            version = [long]$detail.version
            reason = 'Push Quality evaluator library read-only production E2E access'
            confirmed = $false
        } | Out-Null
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

function New-E2eDraftEtag([long]$Revision) {
    if ($Revision -lt 1) {
        throw 'A profile draft revision must be positive.'
    }
    return '"push-profile-draft-v1-' + $Revision + '"'
}

function New-E2eStableKeyFragment([string]$Value) {
    if ([string]::IsNullOrWhiteSpace($Value)) {
        throw 'The idempotency key source value must not be blank.'
    }
    $sha256 = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Value)
        $hex = [BitConverter]::ToString($sha256.ComputeHash($bytes))
        $hex = $hex.Replace('-', '').Substring(0, 16)
        return $hex.ToLowerInvariant()
    } finally {
        $sha256.Dispose()
    }
}

function Select-E2eConfigurableEvaluator($Login, [string]$ProjectId) {
    $catalog = Invoke-E2eRequest -Session $Login.Session -Method GET `
        -Path "/api/v1/projects/$ProjectId/push-evaluators?lifecycle=ACTIVE&limit=100&offset=0"
    $evaluator = @($catalog.items) | Where-Object {
        [string]$_.lifecycleState -eq 'ACTIVE' -and
        -not [string]::IsNullOrWhiteSpace([string]$_.versionRef.evaluatorVersionId) -and
        (@($_.mechanisms) -contains 'SEMANTIC' -or @($_.mechanisms) -contains 'HYBRID')
    } | Sort-Object -Property evaluatorCode | Select-Object -First 1
    if ($null -eq $evaluator) {
        throw "Project $ProjectId has no active stored configurable LLM evaluator."
    }
    return $evaluator
}

function Ensure-ConfigurableE2eProfile(
    $Login,
    $Project,
    [string]$Name
) {
    $projectId = [Guid]::Parse([string]$Project.id).ToString()
    $evaluator = Select-E2eConfigurableEvaluator $Login $projectId
    $expectedCode = [string]$evaluator.evaluatorCode
    $expectedVersionId = [Guid]::Parse(
        [string]$evaluator.versionRef.evaluatorVersionId
    ).ToString()
    $families = Invoke-E2eRequest -Session $Login.Session -Method GET `
        -Path "/api/v1/projects/$projectId/push-evaluation-profile-families?limit=100&offset=0"
    $family = @($families) |
        Where-Object { $_.name -eq $Name } |
        Select-Object -First 1
    $draft = $null
    $published = $null

    if ($null -eq $family) {
        $draft = Invoke-E2eRequest -Session $Login.Session -Method POST `
            -Path "/api/v1/projects/$projectId/push-evaluation-profile-drafts" `
            -Payload @{ presetCode = 'RECOMMENDED' } `
            -Headers @{
                'Idempotency-Key' = "configurable-profile-create-$projectId-$(New-E2eStableKeyFragment $Name)"
            } `
            -ExpectedStatus @(201)
    } elseif (-not [string]::IsNullOrWhiteSpace([string]$family.draftId)) {
        $draft = Invoke-E2eRequest -Session $Login.Session -Method GET `
            -Path ("/api/v1/projects/$projectId/push-evaluation-profile-drafts/" +
                [string]$family.draftId)
    } elseif (-not [string]::IsNullOrWhiteSpace([string]$family.latestProfileId)) {
        $detail = Invoke-E2eRequest -Session $Login.Session -Method GET `
            -Path ("/api/v1/projects/$projectId/push-evaluation-profile-families/" +
                "$($family.profileFamilyId)/versions/$($family.latestVersion)")
        $published = $detail.version
    } else {
        throw "Configurable profile family $Name has no draft or published version."
    }

    if ($null -ne $draft) {
        $currentBindings = @($draft.form.evaluatorBindings)
        $bindingMatches = $currentBindings.Count -eq 1 -and
            [string]$currentBindings[0].evaluatorCode -eq $expectedCode -and
            [string]$currentBindings[0].evaluatorVersionId -eq $expectedVersionId
        if ([string]$draft.form.name -ne $Name -or -not $bindingMatches) {
            $form = $draft.form
            $form.name = $Name
            $form.description = 'API-created configurable profile for clean rollout E2E.'
            $form.evaluatorBindings = @(
                [ordered]@{
                    evaluatorCode = $expectedCode
                    evaluatorVersionId = $expectedVersionId
                }
            )
            $draft = Invoke-E2eRequest -Session $Login.Session -Method PATCH `
                -Path ("/api/v1/projects/$projectId/push-evaluation-profile-drafts/" +
                    [string]$draft.id) `
                -Payload @{ form = $form } `
                -Headers @{
                    'If-Match' = New-E2eDraftEtag ([long]$draft.revision)
                }
        }
        if ([string]$draft.validationState -ne 'VALID') {
            $draft = Invoke-E2eRequest -Session $Login.Session -Method POST `
                -Path ("/api/v1/projects/$projectId/push-evaluation-profile-drafts/" +
                    "$($draft.id)/validate") `
                -Headers @{
                    'If-Match' = New-E2eDraftEtag ([long]$draft.revision)
                    'Idempotency-Key' = "configurable-profile-validate-$($draft.id)-$($draft.revision)"
                }
        }
        if ([string]$draft.validationState -ne 'VALID') {
            $errors = @($draft.validationIssues | Where-Object {
                [string]$_.severity -eq 'ERROR'
            })
            throw "Configurable profile $Name is invalid: $($errors.code -join ', ')."
        }
        $published = Invoke-E2eRequest -Session $Login.Session -Method POST `
            -Path ("/api/v1/projects/$projectId/push-evaluation-profile-drafts/" +
                "$($draft.id)/publish") `
            -Headers @{
                'If-Match' = New-E2eDraftEtag ([long]$draft.revision)
                'Idempotency-Key' = "configurable-profile-publish-$($draft.id)-$($draft.revision)"
            }
    }

    $publicationPath = "/api/v1/projects/$projectId/push-evaluation-profiles/" +
        "$($published.profileId)/versions/$($published.version)/evaluator-publication"
    $plan = Invoke-E2eRequest -Session $Login.Session -Method GET `
        -Path $publicationPath -ExpectedStatus @(200)
    $actualBindings = @($plan.publication.bindings)
    if ($actualBindings.Count -ne 1 -or
        [string]$actualBindings[0].evaluatorCode -ne $expectedCode -or
        [string]$actualBindings[0].evaluatorVersionId -ne $expectedVersionId) {
        throw "Published evaluator plan for $Name does not preserve its exact draft binding."
    }
    $selectionPath = "/api/v1/projects/$projectId/push-evaluation-profiles/evaluator-default"
    $selection = Invoke-E2eRequest -Session $Login.Session -Method GET `
        -Path $selectionPath -ExpectedStatus @(200, 404)
    if ([string]$selection.publication.id -ne [string]$plan.id) {
        $selection = Invoke-E2eRequest -Session $Login.Session -Method POST `
            -Path $selectionPath `
            -Payload @{
                profileId = [string]$published.profileId
                profileVersion = [int]$published.version
            }
    }
    $runtime = Invoke-E2eRequest -Session $Login.Session -Method GET `
        -Path "/api/v1/projects/$projectId/push-evaluation-profiles"
    if ([string]$runtime.id -ne [string]$published.profileId) {
        throw "Runtime default does not match configurable profile $Name."
    }

    return [pscustomobject]@{
        id = [string]$published.profileId
        profileFamilyId = [string]$published.profileFamilyId
        projectId = $projectId
        name = [string]$published.name
        version = [int]$published.version
        configFingerprint = [string]$published.configFingerprint
        evaluatorPublicationId = [string]$plan.id
        evaluatorCodes = @($plan.publication.bindings | ForEach-Object {
            [string]$_.evaluatorCode
        })
        defaultPublicationId = [string]$selection.publication.id
    }
}

if (-not $SkipAdminRecovery) {
    Recover-E2eAdministrator
}

$adminLogin = Login-E2eUser 'admin' $adminUsername (Read-Secret $adminSecretPath)
$userAProvisioning = Ensure-E2eUser $adminLogin.Session $userAUsername 'Push Quality E2E User A'
$userBProvisioning = Ensure-E2eUser $adminLogin.Session $userBUsername 'Push Quality E2E User B'
$readOnlyProvisioning = Ensure-E2eUser $adminLogin.Session $readOnlyUsername 'Push Quality E2E Read-only User'

Ensure-E2ePushQualityAccess $adminLogin.Session $userAProvisioning.Id
Ensure-E2ePushQualityAccess $adminLogin.Session $userBProvisioning.Id
Ensure-E2ePushQualityReadOnlyAccess $adminLogin.Session $readOnlyProvisioning.Id

$userALogin = Activate-E2eUser 'user-a' $userAUsername `
    $userAProvisioning.TemporaryPassword $userASecretPath
$userBLogin = Activate-E2eUser 'user-b' $userBUsername `
    $userBProvisioning.TemporaryPassword $userBSecretPath
$readOnlyLogin = Activate-E2eUser 'read-only' $readOnlyUsername `
    $readOnlyProvisioning.TemporaryPassword $readOnlySecretPath

$projectA = Ensure-E2eProject $userALogin $projectAName
$projectB = Ensure-E2eProject $userBLogin $projectBName
$evaluatorLifecycleProject = Ensure-E2eProject $userALogin $evaluatorLifecycleProjectName
$readOnlyProject = Ensure-E2eProject $readOnlyLogin $readOnlyProjectName

# A project created after login becomes visible immediately to its owner, but
# re-authentication also verifies that the durable IAM scope is correct.
$userALogin = Login-E2eUser 'user-a' $userAUsername `
    (Read-Secret $userASecretPath)
$userBLogin = Login-E2eUser 'user-b' $userBUsername `
    (Read-Secret $userBSecretPath)
$readOnlyLogin = Login-E2eUser 'read-only' $readOnlyUsername `
    (Read-Secret $readOnlySecretPath)

$profileA = Ensure-ConfigurableE2eProfile `
    $userALogin $projectA $profileName
$profileB = Ensure-ConfigurableE2eProfile `
    $userBLogin $projectB $profileName

$ownA = Invoke-E2eRequest -Session $userALogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectA.id)/push-evaluation-profiles"
$ownB = Invoke-E2eRequest -Session $userBLogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectB.id)/push-evaluation-profiles"
if (
    [string]$ownA.id -ne [string]$profileA.id -or
    [string]$ownB.id -ne [string]$profileB.id
) {
    throw 'The configurable Push Quality E2E runtime profile is missing.'
}
Invoke-E2eRequest -Session $userALogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectB.id)/push-evaluation-profiles" `
    -ExpectedStatus @(404) | Out-Null
Invoke-E2eRequest -Session $userBLogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectA.id)/push-evaluation-profiles" `
    -ExpectedStatus @(404) | Out-Null
$readOnlyCapabilities = Invoke-E2eRequest -Session $readOnlyLogin.Session -Method GET `
    -Path "/api/v1/projects/$($readOnlyProject.id)/push-evaluator-capabilities" `
    -ExpectedStatus @(200)
if (-not $readOnlyCapabilities.readOnly) {
    throw 'Read-only evaluator capability was not reported by the backend.'
}
$readOnlyConfigure = @($readOnlyCapabilities.operations) |
        Where-Object { $_.code -eq 'CONFIGURE_EVALUATOR_IN_PROFILE' } |
        Select-Object -First 1
if ($null -eq $readOnlyConfigure -or $readOnlyConfigure.allowed) {
    throw 'Read-only evaluator configuration capability is not fail-closed.'
}
Invoke-E2eRequest -Session $readOnlyLogin.Session -Method GET `
    -Path "/api/v1/projects/$($readOnlyProject.id)/push-evaluators" `
    -ExpectedStatus @(200) | Out-Null
Invoke-E2eRequest -Session $readOnlyLogin.Session -Method POST `
    -Path "/api/v1/projects/$($readOnlyProject.id)/push-evaluation-profile-drafts" `
    -Payload @{ presetCode = 'RECOMMENDED' } `
    -Headers @{ 'Idempotency-Key' = 'read-only-create-draft-denied-v1' } `
    -ExpectedStatus @(403) | Out-Null
Invoke-E2eRequest -Session $readOnlyLogin.Session -Method GET `
    -Path "/api/v1/projects/$($projectA.id)/push-evaluators" `
    -ExpectedStatus @(404) | Out-Null

$runtimeManifest = [ordered]@{
    schemaVersion = 'push-quality-e2e-runtime-v2'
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
        },
        [ordered]@{
            username = $readOnlyUsername
            role = 'USER_READ_ONLY_PUSH_QUALITY'
            passwordSecretFile = '.secrets/push-quality-e2e-read-only-password'
            projectId = [string]$readOnlyProject.id
        }
    )
    projects = @(
        [ordered]@{ id = [string]$projectA.id; name = [string]$projectA.name; owner = $userAUsername },
        [ordered]@{ id = [string]$projectB.id; name = [string]$projectB.name; owner = $userBUsername },
        [ordered]@{ id = [string]$evaluatorLifecycleProject.id; name = [string]$evaluatorLifecycleProject.name; owner = $userAUsername },
        [ordered]@{ id = [string]$readOnlyProject.id; name = [string]$readOnlyProject.name; owner = $readOnlyUsername }
    )
    publishedProfileCounts = [ordered]@{
        projectA = 1
        projectB = 1
    }
    evaluationProfiles = @(
        [ordered]@{
            id = [string]$profileA.id
            profileFamilyId = [string]$profileA.profileFamilyId
            projectId = [string]$projectA.id
            name = [string]$profileA.name
            version = [int]$profileA.version
            configFingerprint = [string]$profileA.configFingerprint
            evaluatorPublicationId = [string]$profileA.evaluatorPublicationId
            defaultPublicationId = [string]$profileA.defaultPublicationId
            evaluatorCodes = @($profileA.evaluatorCodes)
        },
        [ordered]@{
            id = [string]$profileB.id
            profileFamilyId = [string]$profileB.profileFamilyId
            projectId = [string]$projectB.id
            name = [string]$profileB.name
            version = [int]$profileB.version
            configFingerprint = [string]$profileB.configFingerprint
            evaluatorPublicationId = [string]$profileB.evaluatorPublicationId
            defaultPublicationId = [string]$profileB.defaultPublicationId
            evaluatorCodes = @($profileB.evaluatorCodes)
        }
    )
    isolation = [ordered]@{
        ownProjectA = 200
        ownProjectB = 200
        crossProjectAtoB = 404
        crossProjectBtoA = 404
        readOnlyOwnCatalog = 200
        readOnlyCreateDraft = 403
        readOnlyCrossProject = 404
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
    "$userBUsername/$($projectB.id), evaluator lifecycle " +
    "$userAUsername/$($evaluatorLifecycleProject.id), plus read-only " +
    "$readOnlyUsername/$($readOnlyProject.id); own=200, cross=404, mutation=403; " +
    "runtime manifest=.codex-tmp/push-quality-e2e-runtime.json"
)
