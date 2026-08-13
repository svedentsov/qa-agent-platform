[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$CookieJar = '.codex-tmp\push-quality-e2e\admin.cookies',
    [string]$EvidencePath = '.codex-tmp\pcqg-e11\project-evaluator-reconciliation.json',
    [switch]$Execute
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$cookiePath = (Resolve-Path (Join-Path $repoRoot $CookieJar)).Path
$evidenceFile = Join-Path $repoRoot $EvidencePath
$baseUri = [Uri]$BaseUrl

if (-not $baseUri.IsLoopback) {
    throw 'This reconciliation script is restricted to the local loopback RC.'
}

function Import-E2eSession([string]$Path) {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    Get-Content -LiteralPath $Path | ForEach-Object {
        $line = $_.Replace('#HttpOnly_', '')
        if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) {
            return
        }
        $parts = $line -split "`t"
        if ($parts.Count -lt 7) {
            return
        }
        $cookie = New-Object System.Net.Cookie(
            $parts[5],
            $parts[6],
            $parts[2],
            $parts[0]
        )
        # Browsers accept Secure cookies on localhost. Windows PowerShell 5
        # does not, so relax only the in-memory copy after the loopback guard.
        $cookie.Secure = $false
        $session.Cookies.Add($cookie)
    }
    return $session
}

$session = Import-E2eSession $cookiePath

function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Path,
        [int]$TimeoutSec = 120
    )
    try {
        $response = Invoke-WebRequest `
            -UseBasicParsing `
            -Uri ($script:BaseUrl.TrimEnd('/') + $Path) `
            -Method GET `
            -Headers @{ Accept = 'application/json' } `
            -WebSession $script:session `
            -TimeoutSec $TimeoutSec
    } catch {
        $status = if ($null -eq $_.Exception.Response) {
            0
        } else {
            [int]$_.Exception.Response.StatusCode
        }
        throw "Unexpected HTTP $status for GET ${Path}: $($_.Exception.Message)"
    }
    if ([int]$response.StatusCode -ne 200) {
        throw "Unexpected HTTP $($response.StatusCode) for GET $Path."
    }
    $content = if ($null -ne $response.RawContentStream) {
        [Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    } else {
        [string]$response.Content
    }
    return $content | ConvertFrom-Json
}

$projects = Invoke-Api -Path '/api/v1/projects?status=ALL'
$orderedProjects = @($projects | Sort-Object id)
$results = @()
$startedAt = [DateTimeOffset]::UtcNow

if ($Execute) {
    for ($index = 0; $index -lt $orderedProjects.Count; $index++) {
        $project = $orderedProjects[$index]
        $position = $index + 1
        Write-Progress `
            -Activity 'Reconciling numeric evaluator versions' `
            -Status "$position / $($orderedProjects.Count): $($project.id)" `
            -PercentComplete (($position * 100) / $orderedProjects.Count)
        $projectStartedAt = [DateTimeOffset]::UtcNow
        try {
            # Catalog reads invoke the application-owned idempotent seed
            # reconciliation. limit=1 bounds the response; reconciliation
            # still evaluates the complete persisted template inventory.
            $catalog = Invoke-Api `
                -Path "/api/v1/projects/$($project.id)/push-evaluators?limit=1&offset=0"
            $results += [pscustomobject]@{
                projectId = [string]$project.id
                projectStatus = [string]$project.status
                result = 'RECONCILED'
                evaluatorTotal = [int]$catalog.total
                durationMs = [long]([DateTimeOffset]::UtcNow - $projectStartedAt).TotalMilliseconds
            }
        } catch {
            $results += [pscustomobject]@{
                projectId = [string]$project.id
                projectStatus = [string]$project.status
                result = 'FAILED'
                evaluatorTotal = $null
                durationMs = [long]([DateTimeOffset]::UtcNow - $projectStartedAt).TotalMilliseconds
                error = [string]$_.Exception.Message
            }
        }
    }
    Write-Progress -Activity 'Reconciling numeric evaluator versions' -Completed
}

$failed = @($results | Where-Object { $_.result -eq 'FAILED' })
$evidence = [ordered]@{
    evidenceVersion = 'pcqg-e11-project-evaluator-reconciliation-v1'
    generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
    baseUrl = $BaseUrl
    execute = [bool]$Execute
    discoveredProjectCount = $orderedProjects.Count
    reconciledProjectCount = @($results | Where-Object {
        $_.result -eq 'RECONCILED'
    }).Count
    failedProjectCount = $failed.Count
    durationMs = [long]([DateTimeOffset]::UtcNow - $startedAt).TotalMilliseconds
    projects = @($results)
}

$evidenceDirectory = Split-Path -Parent $evidenceFile
New-Item -ItemType Directory -Path $evidenceDirectory -Force | Out-Null
[IO.File]::WriteAllText(
    $evidenceFile,
    ($evidence | ConvertTo-Json -Depth 20),
    $utf8
)

([pscustomobject]$evidence) | Select-Object `
    execute,
    discoveredProjectCount,
    reconciledProjectCount,
    failedProjectCount,
    durationMs | Format-List

if ($failed.Count -gt 0) {
    $failed | Select-Object projectId,error | Format-Table -AutoSize
    exit 1
}
