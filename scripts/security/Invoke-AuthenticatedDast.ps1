[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://localhost:8080'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$base = $BaseUrl.TrimEnd('/')
$temporaryRoot = Join-Path $env:TEMP ("qa-authenticated-dast-" + [Guid]::NewGuid().ToString('N'))
$credentials = [Collections.Generic.List[object]]::new()
$checks = [Collections.Generic.List[object]]::new()

function Invoke-Psql {
    param([Parameter(Mandatory)][string]$Sql)
    $result = & docker exec rag-postgres psql -U user -d ragdb -At -F '|' -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) {
        throw 'Temporary DAST account database operation failed.'
    }
    return $result
}

function Get-CsrfToken {
    param([Parameter(Mandatory)][string]$CookieJar)
    $line = Get-Content -LiteralPath $CookieJar |
        Where-Object { $_ -notmatch '^#' -and $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if (-not $line) {
        throw 'CSRF cookie was not issued.'
    }
    $fields = $line -split "`t"
    return [Uri]::UnescapeDataString($fields[6])
}

function Write-JsonFile {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)]$Value
    )
    [IO.File]::WriteAllText(
        $Path,
        ($Value | ConvertTo-Json -Compress),
        [Text.UTF8Encoding]::new($false)
    )
}

function Invoke-HttpCheck {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [int[]]$ExpectedStatus,
        [string]$CookieJar,
        [string]$JsonPath,
        [switch]$WithCsrf,
        [string]$Origin
    )
    $bodyPath = Join-Path $temporaryRoot ("response-" + [Guid]::NewGuid().ToString('N') + '.body')
    $headerPath = "$bodyPath.headers"
    $arguments = [Collections.Generic.List[string]]::new()
    foreach ($value in @(
        '--silent', '--show-error',
        '--request', $Method,
        '--dump-header', $headerPath,
        '--output', $bodyPath,
        '--write-out', '%{http_code}'
    )) {
        $arguments.Add($value)
    }
    if ($CookieJar) {
        $arguments.Add('--cookie')
        $arguments.Add($CookieJar)
        $arguments.Add('--cookie-jar')
        $arguments.Add($CookieJar)
    }
    if ($WithCsrf) {
        $arguments.Add('--header')
        $arguments.Add('X-XSRF-TOKEN: ' + (Get-CsrfToken -CookieJar $CookieJar))
    }
    if ($Origin) {
        $arguments.Add('--header')
        $arguments.Add("Origin: $Origin")
    }
    if ($JsonPath) {
        $arguments.Add('--header')
        $arguments.Add('Content-Type: application/json')
        $arguments.Add('--data-binary')
        $arguments.Add("@$JsonPath")
    }
    $arguments.Add("$base$Path")
    $statusText = & curl.exe @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "HTTP check failed to execute: $Name"
    }
    $status = [int]"$statusText".Trim()
    if ($ExpectedStatus -notcontains $status) {
        throw "HTTP check '$Name' returned unexpected status $status."
    }
    $headers = [IO.File]::ReadAllText($headerPath, [Text.Encoding]::ASCII)
    $checks.Add([pscustomobject]@{
        Name = $Name
        Status = $status
        BodyPath = $bodyPath
        Headers = $headers
    })
    return $checks[$checks.Count - 1]
}

function New-AuthenticatedSession {
    param([Parameter(Mandatory)]$Credential)
    $jar = Join-Path $temporaryRoot "$($Credential.Role.ToLowerInvariant()).cookies"
    Invoke-HttpCheck -Name "$($Credential.Role) CSRF bootstrap" -Method GET `
        -Path '/api/v1/auth/me' -ExpectedStatus 401 -CookieJar $jar | Out-Null
    $loginPath = Join-Path $temporaryRoot "$($Credential.Role.ToLowerInvariant()).login.json"
    Write-JsonFile -Path $loginPath -Value @{
        username = $Credential.Username
        password = $Credential.Password
    }
    Invoke-HttpCheck -Name "$($Credential.Role) login" -Method POST `
        -Path '/api/v1/auth/login' -ExpectedStatus 200 -CookieJar $jar `
        -JsonPath $loginPath -WithCsrf | Out-Null
    Invoke-HttpCheck -Name "$($Credential.Role) authenticated identity" -Method GET `
        -Path '/api/v1/auth/me' -ExpectedStatus 200 -CookieJar $jar | Out-Null
    return $jar
}

New-Item -ItemType Directory -Force -Path $temporaryRoot | Out-Null
if ($env:OS -eq 'Windows_NT') {
    & icacls.exe $temporaryRoot /inheritance:r /grant:r `
        "${env:USERNAME}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' /Q | Out-Null
}

$createdIds = [Collections.Generic.List[string]]::new()
try {
    $accountSql = @'
WITH generated AS MATERIALIZED (
    SELECT
        gen_random_uuid() AS id,
        'dast_user_' || substr(encode(gen_random_bytes(8), 'hex'), 1, 12) AS username,
        encode(gen_random_bytes(24), 'hex') AS password,
        'USER'::text AS role_code
    UNION ALL
    SELECT
        gen_random_uuid(),
        'dast_admin_' || substr(encode(gen_random_bytes(8), 'hex'), 1, 12),
        encode(gen_random_bytes(24), 'hex'),
        'ADMIN'::text
),
inserted_users AS (
    INSERT INTO iam_users (
        id, username, normalized_username, display_name, password_hash,
        status, interactive_login_allowed, must_change_password, credential_changed_at
    )
    SELECT
        id, username, lower(username), 'Temporary security test',
        crypt(password, gen_salt('bf', 12)),
        'ACTIVE', true, false, now()
    FROM generated
    RETURNING id
),
assigned_roles AS (
    INSERT INTO iam_user_roles (user_id, role_id, assigned_at, reason)
    SELECT generated.id, roles.id, now(), 'temporary authenticated DAST'
    FROM generated
    JOIN iam_roles roles ON roles.code = generated.role_code AND NOT roles.is_archived
    JOIN inserted_users ON inserted_users.id = generated.id
    RETURNING user_id
)
SELECT generated.id, generated.username, generated.password, generated.role_code
FROM generated
JOIN assigned_roles ON assigned_roles.user_id = generated.id
ORDER BY generated.role_code;
'@
    $rows = @(Invoke-Psql -Sql $accountSql)
    if ($rows.Count -ne 2) {
        throw 'Expected one USER and one ADMIN temporary DAST account.'
    }
    foreach ($row in $rows) {
        $parts = "$row" -split '\|', 4
        $credentials.Add([pscustomobject]@{
            Id = $parts[0]
            Username = $parts[1]
            Password = $parts[2]
            Role = $parts[3]
        })
        $createdIds.Add($parts[0])
    }

    Invoke-HttpCheck -Name 'anonymous health denied' -Method GET `
        -Path '/actuator/health' -ExpectedStatus @(401, 307) | Out-Null
    Invoke-HttpCheck -Name 'anonymous integration denied' -Method GET `
        -Path '/api/v1/integrations-config' -ExpectedStatus 401 | Out-Null
    $cors = Invoke-HttpCheck -Name 'untrusted origin denied' -Method GET `
        -Path '/api/v1/auth/me' -ExpectedStatus @(401, 403) -Origin 'https://evil.example'
    if ($cors.Headers -match '(?im)^Access-Control-Allow-Origin:\s*https://evil\.example\s*$') {
        throw 'Untrusted Origin received an allow-origin response.'
    }

    $user = $credentials | Where-Object Role -eq 'USER' | Select-Object -First 1
    $admin = $credentials | Where-Object Role -eq 'ADMIN' | Select-Object -First 1
    $userJar = New-AuthenticatedSession -Credential $user
    $adminJar = New-AuthenticatedSession -Credential $admin

    Invoke-HttpCheck -Name 'USER integration view denied' -Method GET `
        -Path '/api/v1/integrations-config' -ExpectedStatus 403 -CookieJar $userJar | Out-Null
    Invoke-HttpCheck -Name 'USER admin API denied' -Method GET `
        -Path '/api/v1/admin/users' -ExpectedStatus 403 -CookieJar $userJar | Out-Null
    Invoke-HttpCheck -Name 'production agent test endpoint absent for USER' -Method POST `
        -Path '/api/v1/registry/agents/sast/test' -ExpectedStatus 404 -CookieJar $userJar `
        -WithCsrf | Out-Null

    $emptyJson = Join-Path $temporaryRoot 'empty.json'
    Write-JsonFile -Path $emptyJson -Value @{}
    Invoke-HttpCheck -Name 'CSRF rejects mutation without token' -Method POST `
        -Path '/api/v1/integrations-config' -ExpectedStatus 403 -CookieJar $adminJar `
        -JsonPath $emptyJson | Out-Null
    Invoke-HttpCheck -Name 'ADMIN integration view allowed' -Method GET `
        -Path '/api/v1/integrations-config' -ExpectedStatus 200 -CookieJar $adminJar | Out-Null
    Invoke-HttpCheck -Name 'ADMIN control plane allowed' -Method GET `
        -Path '/api/v1/admin/users' -ExpectedStatus 200 -CookieJar $adminJar | Out-Null
    Invoke-HttpCheck -Name 'production agent test endpoint absent for ADMIN' -Method POST `
        -Path '/api/v1/registry/agents/sast/test' -ExpectedStatus 404 -CookieJar $adminJar `
        -WithCsrf | Out-Null

    $ssrfJson = Join-Path $temporaryRoot 'ssrf.json'
    Write-JsonFile -Path $ssrfJson -Value @{
        type = 'CUSTOM'
        baseUrl = 'https://127.0.0.1'
    }
    Invoke-HttpCheck -Name 'loopback SSRF rejected' -Method POST `
        -Path '/api/v1/integrations-config/check' -ExpectedStatus @(400, 403, 422) `
        -CookieJar $adminJar -JsonPath $ssrfJson -WithCsrf | Out-Null

    $revokeJson = Join-Path $temporaryRoot 'revoke.json'
    Write-JsonFile -Path $revokeJson -Value @{ reason = 'temporary authenticated DAST' }
    Invoke-HttpCheck -Name 'ADMIN revokes USER sessions' -Method POST `
        -Path "/api/v1/admin/users/$($user.Id)/sessions/revoke" -ExpectedStatus 204 `
        -CookieJar $adminJar -JsonPath $revokeJson -WithCsrf | Out-Null
    Invoke-HttpCheck -Name 'revoked USER session denied' -Method GET `
        -Path '/api/v1/auth/me' -ExpectedStatus 401 -CookieJar $userJar | Out-Null
    Invoke-HttpCheck -Name 'ADMIN logout' -Method POST `
        -Path '/api/v1/auth/logout' -ExpectedStatus 204 -CookieJar $adminJar -WithCsrf | Out-Null
    Invoke-HttpCheck -Name 'logged-out ADMIN session denied' -Method GET `
        -Path '/api/v1/auth/me' -ExpectedStatus 401 -CookieJar $adminJar | Out-Null

    [pscustomobject]@{
        ChecksPassed = $checks.Count
        Roles = 'USER,ADMIN'
        TemporaryAccounts = $credentials.Count
        CriticalOrHighFindings = 0
        ProductionSecretsUsed = $false
    }
}
finally {
    if ($createdIds.Count -gt 0) {
        $idList = ($createdIds | ForEach-Object { "'$_'::uuid" }) -join ','
        $cleanupSql = @"
BEGIN;
DELETE FROM iam_user_roles WHERE user_id IN ($idList);
DELETE FROM iam_user_permissions WHERE user_id IN ($idList);
DELETE FROM iam_users WHERE id IN ($idList);
COMMIT;
"@
        Invoke-Psql -Sql $cleanupSql | Out-Null
    }
    foreach ($credential in $credentials) {
        $credential.Password = $null
    }
    if (Test-Path -LiteralPath $temporaryRoot -PathType Container) {
        $resolvedTemporary = [IO.Path]::GetFullPath($temporaryRoot)
        $resolvedSystemTemp = [IO.Path]::GetFullPath($env:TEMP).TrimEnd('\') + '\'
        if (-not $resolvedTemporary.StartsWith($resolvedSystemTemp, [StringComparison]::OrdinalIgnoreCase) -or
            -not ([IO.Path]::GetFileName($resolvedTemporary)).StartsWith('qa-authenticated-dast-')) {
            throw 'Refusing to remove an unsafe temporary path.'
        }
        Remove-Item -LiteralPath $resolvedTemporary -Recurse -Force
    }
}
