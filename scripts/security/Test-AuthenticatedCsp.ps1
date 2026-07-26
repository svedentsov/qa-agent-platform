[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$credential = $null
$createdId = $null
$locationPushed = $false
$frontendDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../src/main/resources/frontend'))

function Invoke-Psql {
    param([Parameter(Mandatory)][string]$Sql)

    $result = & docker exec rag-postgres psql -U user -d ragdb -At -F '|' -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) {
        throw 'Temporary CSP probe account database operation failed.'
    }
    return $result
}

try {
    $accountSql = @'
WITH generated AS MATERIALIZED (
    SELECT
        gen_random_uuid() AS id,
        'csp_probe_' || substr(encode(gen_random_bytes(8), 'hex'), 1, 12) AS username,
        encode(gen_random_bytes(24), 'hex') AS password
),
inserted_user AS (
    INSERT INTO iam_users (
        id, username, normalized_username, display_name, password_hash,
        status, interactive_login_allowed, must_change_password, credential_changed_at
    )
    SELECT
        id, username, lower(username), 'Temporary CSP security probe',
        crypt(password, gen_salt('bf', 12)),
        'ACTIVE', true, false, now()
    FROM generated
    RETURNING id
),
assigned_role AS (
    INSERT INTO iam_user_roles (user_id, role_id, assigned_at, reason)
    SELECT generated.id, roles.id, now(), 'temporary authenticated CSP probe'
    FROM generated
    JOIN iam_roles roles ON roles.code = 'ADMIN' AND NOT roles.is_archived
    JOIN inserted_user ON inserted_user.id = generated.id
    RETURNING user_id
)
SELECT generated.id, generated.username, generated.password
FROM generated
JOIN assigned_role ON assigned_role.user_id = generated.id;
'@

    $row = "$(Invoke-Psql -Sql $accountSql)".Trim()
    $parts = $row -split '\|', 3
    if ($parts.Count -ne 3) {
        throw 'Expected one temporary CSP probe account.'
    }

    $createdId = $parts[0]
    $credential = [pscustomobject]@{
        Username = $parts[1]
        Password = $parts[2]
    }

    $env:REAL_BACKEND_BASE_URL = $BaseUrl.TrimEnd('/')
    $env:QA_CSP_PROBE_USERNAME = $credential.Username
    $env:QA_CSP_PROBE_PASSWORD = $credential.Password

    Push-Location -LiteralPath $frontendDirectory
    $locationPushed = $true
    & npm.cmd exec -- playwright test --config playwright.real.config.ts `
        e2e-real/csp-authenticated-runtime.real.spec.ts
    if ($LASTEXITCODE -ne 0) {
        throw 'Authenticated strict CSP runtime probe failed.'
    }
}
finally {
    if ($locationPushed) {
        Pop-Location
        $locationPushed = $false
    }

    Remove-Item Env:REAL_BACKEND_BASE_URL -ErrorAction SilentlyContinue
    Remove-Item Env:QA_CSP_PROBE_USERNAME -ErrorAction SilentlyContinue
    Remove-Item Env:QA_CSP_PROBE_PASSWORD -ErrorAction SilentlyContinue

    if ($credential) {
        $credential.Password = $null
    }

    if ($createdId -and $createdId -match '^[0-9a-fA-F-]{36}$') {
        $cleanupSql = @"
BEGIN;
DELETE FROM iam_user_roles WHERE user_id = '$createdId'::uuid;
DELETE FROM iam_user_permissions WHERE user_id = '$createdId'::uuid;
DELETE FROM iam_users WHERE id = '$createdId'::uuid;
COMMIT;
"@
        Invoke-Psql -Sql $cleanupSql | Out-Null
    }
}
