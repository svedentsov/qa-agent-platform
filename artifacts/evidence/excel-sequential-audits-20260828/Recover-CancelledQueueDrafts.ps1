[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\.secrets\push-quality-e2e-admin-password',
    [string]$QueuePath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\excel-sequential-audits-20260828\global-sequential-queue.json',
    [string]$ManifestPath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\excel-sequential-audits-20260828\remaining-workbooks.manifest.json',
    [string]$EvidencePath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\excel-sequential-audits-20260828\cancelled-drafts-reupload.json'
)

$ErrorActionPreference = 'Stop'
$utf8 = [Text.UTF8Encoding]::new($false)
$httpRoot = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\.codex-tmp\cancelled-drafts-reupload-20260828'
$cookieJar = Join-Path $httpRoot 'cookies.txt'
$cancelledRunIds = @(
    'dbda8dcf-2928-4fe2-a42f-9b0e33a5affc',
    '62771a8d-24b1-4ca3-a3bb-454638afda31',
    '4de2964d-6f3d-4e79-b09e-e07f8f3f64cf',
    '4833fa5a-9fe4-4469-99fb-92eac42819f5',
    '8a425f15-0e22-448f-828a-ac85a06393fe',
    '914fe7e3-1cf5-4769-a90d-66e9ff592fb0',
    '8aa89544-e5da-4b1b-a5c1-0f339f43b561',
    '1ad46049-5432-45b1-a1dc-27b9f9f8e099',
    '8a05feef-b3c5-4afb-936b-b137d711c556',
    '50a5090e-c616-4bd9-b3c1-6c21266f49d9',
    '38d2180d-060a-474f-9638-ad0c8d7c1923',
    'f02b0324-4955-4a45-8071-e267b34173b1',
    '29b75909-edc9-42a3-92be-eaa092e0c684'
)

New-Item -ItemType Directory -Force -Path $httpRoot | Out-Null
Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
if (Test-Path -LiteralPath $EvidencePath) {
    throw "Evidence already exists: $EvidencePath"
}

function Read-CsrfToken {
    $line = Get-Content -LiteralPath $cookieJar |
        Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace([string]$line)) {
        throw 'The server did not issue an XSRF token.'
    }
    [Uri]::UnescapeDataString(([string]$line).Split("`t")[-1])
}

function Invoke-Json {
    param([string]$Method, [string]$Path, $Payload = $null)
    $response = [IO.Path]::GetTempFileName()
    $request = [IO.Path]::GetTempFileName()
    try {
        $arguments = @(
            '--silent', '--show-error', '--output', $response,
            '--write-out', '%{http_code}', '--cookie', $cookieJar,
            '--cookie-jar', $cookieJar, '--request', $Method,
            '--header', 'Accept: application/json'
        )
        if ($Method -notin @('GET', 'HEAD')) {
            $arguments += @('--header', ('X-XSRF-TOKEN: ' + (Read-CsrfToken)))
        }
        if ($null -ne $Payload) {
            [IO.File]::WriteAllText($request, ($Payload | ConvertTo-Json -Depth 20 -Compress), $utf8)
            $arguments += @('--header', 'Content-Type: application/json', '--data-binary', ('@' + $request.Replace('\', '/')))
        }
        $status = & curl.exe @arguments ($BaseUrl.TrimEnd('/') + $Path)
        $raw = [IO.File]::ReadAllText($response, [Text.Encoding]::UTF8)
        if ($LASTEXITCODE -ne 0 -or [int]$status -notin @(200, 201)) {
            throw "Unexpected HTTP $status for $Method $Path`: $raw"
        }
        $raw | ConvertFrom-Json
    } finally {
        Remove-Item -LiteralPath $response, $request -ErrorAction SilentlyContinue
    }
}

function Save-Evidence($document) {
    [IO.File]::WriteAllText($EvidencePath, ($document | ConvertTo-Json -Depth 30), $utf8)
}

$queue = Get-Content -Raw -LiteralPath $QueuePath | ConvertFrom-Json
$manifest = Get-Content -Raw -LiteralPath $ManifestPath | ConvertFrom-Json
$targets = @($queue.queue | Where-Object { $cancelledRunIds -contains [string]$_.runId })
if ($targets.Count -ne $cancelledRunIds.Count) {
    throw "Queue target mismatch: found $($targets.Count), expected $($cancelledRunIds.Count)."
}

$null = & curl.exe --silent --show-error --output NUL --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
$password = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $PasswordFile))
try {
    $login = Invoke-Json POST '/api/v1/auth/login' ([ordered]@{ username = $Username; password = $password })
} finally {
    $password = $null
}
if ([string]$login.user.username -ne $Username) {
    throw 'Unexpected authenticated user.'
}

$default = Invoke-Json GET "/api/v1/projects/$ProjectId/push-evaluation-profiles/evaluator-default"
$publication = $default.publication.publication
if ([int]$publication.profileVersion -ne 22 -or @($publication.bindings).Count -ne 94) {
    throw "Unexpected default profile: v$($publication.profileVersion), bindings=$(@($publication.bindings).Count)."
}

$evidence = [ordered]@{
    evidenceVersion = 'cancelled-drafts-reupload-v1'
    createdAt = [DateTimeOffset]::UtcNow.ToString('O')
    projectId = $ProjectId
    reason = 'SOFT_DELETED_PENDING_DRAFTS_DISCOVERED_DURING_SEQUENTIAL_E2E'
    defaultProfile = [ordered]@{
        profileId = [string]$publication.profileId
        profileVersion = [int]$publication.profileVersion
        bindingCount = @($publication.bindings).Count
    }
    uploads = @()
}
Save-Evidence $evidence

foreach ($target in ($targets | Sort-Object ordinal)) {
    $entry = @($manifest.entries | Where-Object {
        $_.status -eq 'PREPARED' -and [string]$_.csvSha256 -eq [string]$target.sourceCsvSha256
    })
    if ($entry.Count -ne 1) {
        throw "Manifest match for ordinal $($target.ordinal) returned $($entry.Count) rows."
    }
    $csvPath = (Resolve-Path -LiteralPath ([string]$entry[0].csvPath)).Path
    $responseFile = [IO.Path]::GetTempFileName()
    try {
        $status = & curl.exe --silent --show-error --output $responseFile --write-out '%{http_code}' `
            --cookie $cookieJar --cookie-jar $cookieJar `
            --header ('X-XSRF-TOKEN: ' + (Read-CsrfToken)) `
            --form ('file=@' + $csvPath.Replace('\', '/') + ';filename=' + [string]$target.auditName + ';type=text/csv;charset=utf-8') `
            ($BaseUrl.TrimEnd('/') + "/api/v1/projects/$ProjectId/push-evaluations")
        $raw = [IO.File]::ReadAllText($responseFile, [Text.Encoding]::UTF8)
        if ($LASTEXITCODE -ne 0 -or [int]$status -ne 201) {
            throw "Upload for ordinal $($target.ordinal) returned HTTP $status`: $raw"
        }
        $upload = $raw | ConvertFrom-Json
    } finally {
        Remove-Item -LiteralPath $responseFile -ErrorAction SilentlyContinue
    }
    if ([string]$upload.status -ne 'UPLOADED' -or [string]$upload.preflight.status -ne 'READY') {
        throw "Unexpected upload/preflight status for ordinal $($target.ordinal)."
    }
    if ([int]$upload.totalRows -ne [int]$target.expectedRows -or [string]$upload.sourceSha256 -ne [string]$target.sourceCsvSha256) {
        throw "Row count or SHA mismatch for ordinal $($target.ordinal)."
    }
    $receipt = [ordered]@{
        ordinal = [int]$target.ordinal
        auditName = [string]$target.auditName
        expectedRows = [int]$target.expectedRows
        sourceCsvSha256 = [string]$target.sourceCsvSha256
        previousRunId = [string]$target.runId
        runId = [string]$upload.runId
        status = [string]$upload.status
        preflightStatus = [string]$upload.preflight.status
        uploadedAt = [DateTimeOffset]::UtcNow.ToString('O')
    }
    $evidence.uploads = @($evidence.uploads) + @($receipt)
    Save-Evidence $evidence
    $receipt | ConvertTo-Json -Compress
}

if (@($evidence.uploads).Count -ne $targets.Count) {
    throw 'Not all cancelled drafts were re-uploaded.'
}
$evidence.completedAt = [DateTimeOffset]::UtcNow.ToString('O')
Save-Evidence $evidence
