[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [Uri]$BaseUrl,

    [Parameter(Mandatory = $true)]
    [System.Management.Automation.PSCredential]$UserCredential,

    [Parameter(Mandatory = $true)]
    [System.Management.Automation.PSCredential]$AdminCredential,

    [Parameter(Mandatory = $true)]
    [string]$Operator,

    [Parameter(Mandatory = $true)]
    [string]$ChangeTicket,

    [string]$EvidencePath = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($BaseUrl.Scheme -ne 'https') {
    throw 'Production IAM smoke requires an HTTPS BaseUrl.'
}
if ([string]::IsNullOrWhiteSpace($Operator) -or [string]::IsNullOrWhiteSpace($ChangeTicket)) {
    throw 'Operator and ChangeTicket are required rollout evidence.'
}

$checks = New-Object 'System.Collections.Generic.List[object]'
$violations = New-Object 'System.Collections.Generic.List[string]'

function Add-Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    $checks.Add([pscustomobject]@{ name = $Name; passed = $Passed; detail = $Detail })
    if (-not $Passed) { $violations.Add($Name) }
}

function Convert-ResponseContentToText {
    param([object]$Content)
    if ($Content -is [byte[]]) {
        return [System.Text.Encoding]::UTF8.GetString($Content)
    }
    return [string]$Content
}

function Invoke-SmokeRequest {
    param(
        [string]$Path,
        [string]$Method = 'GET',
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session,
        [hashtable]$Headers = @{},
        [string]$Body = ''
    )
    $uri = [Uri]::new($BaseUrl, $Path)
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
            try { $bodyText = $reader.ReadToEnd() } finally { $reader.Dispose() }
            return [pscustomobject]@{
                status = [int]$response.StatusCode
                headers = $response.Headers
                body = $bodyText
            }
        }
    } finally {
        # PowerShell 5.1 persists -Headers in WebRequestSession. Clear them so
        # this helper models browser requests and missing-CSRF is genuinely
        # missing rather than inherited from login.
        if ($null -ne $Session) { $Session.Headers.Clear() }
    }
}

function Get-Header {
    param([object]$Headers, [string]$Name)
    $value = $Headers[$Name]
    if ($null -eq $value) { return '' }
    return [string]$value
}

function Get-CsrfToken {
    param([Microsoft.PowerShell.Commands.WebRequestSession]$Session)
    $cookie = $Session.Cookies.GetCookies($BaseUrl) | Where-Object { $_.Name -eq 'XSRF-TOKEN' } | Select-Object -First 1
    if ($null -eq $cookie) { return '' }
    return [System.Net.WebUtility]::UrlDecode($cookie.Value)
}

function Convert-SecurePassword {
    param([Security.SecureString]$SecurePassword)
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecurePassword)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}

function Open-AuthenticatedSession {
    param([System.Management.Automation.PSCredential]$Credential)
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $bootstrap = Invoke-SmokeRequest -Path '/api/v1/auth/me' -Session $session
    $csrf = Get-CsrfToken $session
    if ($bootstrap.status -ne 401 -or [string]::IsNullOrWhiteSpace($csrf)) {
        throw 'Unable to bootstrap the CSRF-protected authentication session.'
    }
    $password = Convert-SecurePassword $Credential.Password
    try {
        $body = @{ username = $Credential.UserName; password = $password } | ConvertTo-Json -Compress
        $login = Invoke-SmokeRequest -Path '/api/v1/auth/login' -Method 'POST' -Session $session `
            -Headers @{ 'X-XSRF-TOKEN' = $csrf } -Body $body
    } finally {
        $password = $null
        $body = $null
    }
    if ($login.status -ne 200) {
        throw "Authentication smoke failed with HTTP $($login.status)."
    }
    return $session
}

function Close-AuthenticatedSession {
    param([Microsoft.PowerShell.Commands.WebRequestSession]$Session)
    $csrf = Get-CsrfToken $Session
    if (-not [string]::IsNullOrWhiteSpace($csrf)) {
        [void](Invoke-SmokeRequest -Path '/api/v1/auth/logout' -Method 'POST' -Session $Session `
            -Headers @{ 'X-XSRF-TOKEN' = $csrf })
    }
}

$health = Invoke-SmokeRequest -Path '/actuator/health'
$healthShapeValid = $false
if ($health.status -eq 200) {
    try {
        $healthJson = $health.body | ConvertFrom-Json
        $healthKeys = @($healthJson.PSObject.Properties.Name)
        $healthShapeValid = $healthKeys.Count -eq 1 -and $healthKeys[0] -eq 'status'
    } catch { $healthShapeValid = $false }
}
Add-Check 'anonymous-health-summary-only' ($health.status -eq 200 -and $healthShapeValid) `
    'Anonymous health exposes only the aggregate status.'

foreach ($surface in @(
    @{ name = 'actuator-info-closed'; path = '/actuator/info' },
    @{ name = 'openapi-closed'; path = '/api-docs' },
    @{ name = 'swagger-closed'; path = '/swagger-ui.html' },
    @{ name = 'admin-api-anonymous-closed'; path = '/api/v1/admin/users' }
)) {
    $response = Invoke-SmokeRequest -Path $surface.path
    Add-Check $surface.name (@(401, 403, 404) -contains $response.status) `
        'The anonymous diagnostic or administrative surface is not exposed.'
}

$headersResponse = Invoke-SmokeRequest -Path '/login'
$headerChecks = @(
    @{ name = 'Content-Security-Policy'; predicate = { param($v) $v.Contains("default-src 'self'") } },
    @{ name = 'Strict-Transport-Security'; predicate = { param($v) $v.Contains('max-age=31536000') } },
    @{ name = 'X-Frame-Options'; predicate = { param($v) $v.ToUpperInvariant() -eq 'DENY' } },
    @{ name = 'Referrer-Policy'; predicate = { param($v) -not [string]::IsNullOrWhiteSpace($v) } },
    @{ name = 'Permissions-Policy'; predicate = { param($v) $v.Contains('camera=()') } },
    @{ name = 'Cross-Origin-Opener-Policy'; predicate = { param($v) $v.ToLowerInvariant() -eq 'same-origin' } }
)
foreach ($headerCheck in $headerChecks) {
    $value = Get-Header $headersResponse.headers $headerCheck.name
    Add-Check ("security-header-" + $headerCheck.name.ToLowerInvariant()) `
        (& $headerCheck.predicate $value) `
        ("Required production header is present: " + $headerCheck.name)
}

$spoof = Invoke-SmokeRequest -Path '/api/v1/admin/users' -Headers @{
    'X-User-Name' = 'spoofed-admin'
    'X-User-Roles' = 'ROLE_ADMIN'
    'X-User-Permissions' = 'IAM_USERS_MANAGE'
}
Add-Check 'legacy-identity-headers-ignored' (@(401, 403) -contains $spoof.status) `
    'Unsigned legacy identity headers cannot authenticate or elevate an anonymous request.'

$untrustedCors = Invoke-SmokeRequest -Path '/api/v1/auth/me' -Headers @{ Origin = 'https://untrusted.invalid' }
$allowOrigin = Get-Header $untrustedCors.headers 'Access-Control-Allow-Origin'
Add-Check 'untrusted-cors-denied' ([string]::IsNullOrWhiteSpace($allowOrigin)) `
    'An untrusted Origin is not reflected in CORS response headers.'

$userSession = $null
$adminSession = $null
try {
    $userSession = Open-AuthenticatedSession $UserCredential
    $userAdminResponse = Invoke-SmokeRequest -Path '/api/v1/admin/users' -Session $userSession
    Add-Check 'user-admin-api-denied' ($userAdminResponse.status -eq 403) `
        'A normal USER receives HTTP 403 from the IAM control plane.'

    $adminSession = Open-AuthenticatedSession $AdminCredential
    $adminResponse = Invoke-SmokeRequest -Path '/api/v1/admin/users?page=0&size=1' -Session $adminSession
    Add-Check 'admin-users-api-allowed' ($adminResponse.status -eq 200) `
        'A database-backed ADMIN can read the users API.'

    $missingCsrf = Invoke-SmokeRequest `
        -Path '/api/v1/admin/users/00000000-0000-0000-0000-000000000000/sessions/revoke' `
        -Method 'POST' -Session $adminSession -Body '{}'
    Add-Check 'admin-mutation-requires-csrf' ($missingCsrf.status -eq 403) `
        "An authenticated administrative mutation without CSRF is rejected before domain access (HTTP $($missingCsrf.status))."
} finally {
    if ($null -ne $userSession) { Close-AuthenticatedSession $userSession }
    if ($null -ne $adminSession) { Close-AuthenticatedSession $adminSession }
}

$evidence = [ordered]@{
    schemaVersion = 1
    evidenceType = 'iam-production-https-smoke'
    capturedAt = [DateTimeOffset]::UtcNow.ToString('o')
    baseUrl = $BaseUrl.GetLeftPart([UriPartial]::Authority)
    operator = $Operator
    changeTicket = $ChangeTicket
    passed = $violations.Count -eq 0
    checks = $checks
}
$json = $evidence | ConvertTo-Json -Depth 8
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $json
} else {
    $target = [System.IO.Path]::GetFullPath($EvidencePath)
    $parent = Split-Path -Parent $target
    if (-not [string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    [System.IO.File]::WriteAllText($target, $json, [System.Text.UTF8Encoding]::new($false))
    Write-Host "IAM production HTTPS smoke evidence: $target"
}

if ($violations.Count -gt 0) {
    throw "IAM production HTTPS smoke failed: $($violations -join ', ')"
}
