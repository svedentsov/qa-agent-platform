[CmdletBinding()]
param(
    [string]$RepositoryRoot,

    [ValidateSet("HEAD", "WORKTREE")]
    [string]$Treeish = "HEAD",

    [ValidateRange(1, 2147483647)]
    [int64]$MaxBlobBytes = 1048576,

    [switch]$SelfTest
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($RepositoryRoot)) {
    $RepositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
} else {
    $RepositoryRoot = (Resolve-Path $RepositoryRoot).Path
}

$forbiddenRules = @(
    [pscustomobject]@{
        id = "CODEX_TEMP"
        pattern = "(^|/)\.codex-tmp(?:/|$)"
    },
    [pscustomobject]@{
        id = "COMPILED_CLASS"
        pattern = "(?i)\.class$"
    },
    [pscustomobject]@{
        id = "NATIVE_CONTEXT"
        pattern = "(^|/)native-confirm-context\.txt$"
    },
    [pscustomobject]@{
        id = "BUILD_DIRECTORY"
        pattern = "(^|/)(?:build|target|out|node_modules)(?:/|$)"
    },
    [pscustomobject]@{
        id = "TEST_REPORT_DIRECTORY"
        pattern = "(^|/)(?:playwright-report(?:-real)?|test-results(?:-real)?|allure-results)(?:/|$)"
    }
)

function Invoke-GitLines {
    param([string[]]$Arguments)

    $output = @(& git -C $RepositoryRoot -c core.quotepath=false @Arguments)
    if ($LASTEXITCODE -ne 0) {
        throw "git $($Arguments -join ' ') failed with exit code $LASTEXITCODE"
    }
    return $output
}

function Get-HeadEntries {
    $entries = [System.Collections.Generic.List[object]]::new()
    foreach ($line in (Invoke-GitLines -Arguments @("ls-tree", "-rl", "HEAD"))) {
        $match = [regex]::Match(
            $line,
            "^[0-9]+\s+blob\s+[0-9a-f]+\s+([0-9]+)\t(.+)$"
        )
        if ($match.Success) {
            $entries.Add([pscustomobject]@{
                path = $match.Groups[2].Value.Replace('\', '/')
                bytes = [int64]$match.Groups[1].Value
            })
        }
    }
    return $entries.ToArray()
}

function Get-WorktreeEntries {
    $entries = [System.Collections.Generic.List[object]]::new()
    $paths = @(Invoke-GitLines -Arguments @(
        "ls-files",
        "--cached",
        "--others",
        "--exclude-standard"
    ) | Sort-Object -Unique)
    foreach ($relativePath in $paths) {
        $normalized = $relativePath.Replace('\', '/')
        $path = Join-Path $RepositoryRoot $relativePath
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            $entries.Add([pscustomobject]@{
                path = $normalized
                bytes = (Get-Item -LiteralPath $path).Length
            })
        }
    }
    return $entries.ToArray()
}

function Test-Entries {
    param([object[]]$Entries)

    $forbidden = [System.Collections.Generic.List[object]]::new()
    $oversized = [System.Collections.Generic.List[object]]::new()
    foreach ($entry in $Entries) {
        foreach ($rule in $forbiddenRules) {
            if ($entry.path -match $rule.pattern) {
                $forbidden.Add([pscustomobject]@{
                    path = $entry.path
                    rule = $rule.id
                })
            }
        }
        if ([int64]$entry.bytes -gt $MaxBlobBytes) {
            $oversized.Add([pscustomobject]@{
                path = $entry.path
                bytes = [int64]$entry.bytes
                limit = $MaxBlobBytes
            })
        }
    }
    return [pscustomobject]@{
        forbidden = @($forbidden | Sort-Object path, rule)
        oversized = @($oversized | Sort-Object bytes -Descending)
    }
}

function Test-GitleaksWorkflowIntegration {
    $workflowPath = Join-Path $RepositoryRoot ".github\workflows\security-gates.yml"
    if (-not (Test-Path -LiteralPath $workflowPath -PathType Leaf)) {
        return [pscustomobject]@{
            configured = $false
            reason = "SECURITY_WORKFLOW_MISSING"
        }
    }
    $workflow = [System.IO.File]::ReadAllText(
        $workflowPath,
        [System.Text.Encoding]::UTF8
    )
    $checks = [ordered]@{
        digestPinned = $workflow -match
            "GITLEAKS_IMAGE:\s*ghcr\.io/gitleaks/gitleaks:v8\.30\.1@sha256:[0-9a-f]{64}"
        completeHistoryCheckout = $workflow -match "fetch-depth:\s*0"
        detectCommand = $workflow -match '"\$GITLEAKS_IMAGE"\s+detect'
        repositorySource = $workflow -match "--source\s+/repo"
        redaction = $workflow -match "--redact"
        nonZeroExit = $workflow -match "--exit-code\s+1"
    }
    $missing = @($checks.Keys | Where-Object { -not $checks[$_] })
    return [pscustomobject]@{
        configured = $missing.Count -eq 0
        engine = "gitleaks"
        version = "8.30.1"
        fullHistory = $checks.completeHistoryCheckout
        checks = $checks
        missing = $missing
    }
}

$selfTestResult = $null
if ($SelfTest) {
    $negative = Test-Entries -Entries @(
        [pscustomobject]@{
            path = ".codex-tmp/synthetic/Fixture.class"
            bytes = 32
        },
        [pscustomobject]@{
            path = "fixtures/synthetic-large.bin"
            bytes = $MaxBlobBytes + 1
        }
    )
    $positive = Test-Entries -Entries @(
        [pscustomobject]@{
            path = "src/test/resources/safe-fixture.json"
            bytes = 64
        }
    )
    $negativePassed = $negative.forbidden.Count -ge 2 -and
        $negative.oversized.Count -eq 1
    $positivePassed = $positive.forbidden.Count -eq 0 -and
        $positive.oversized.Count -eq 0
    if (-not $negativePassed -or -not $positivePassed) {
        throw "Repository hygiene detector self-test failed"
    }
    $selfTestResult = [pscustomobject]@{
        passed = $true
        negativeForbiddenFindings = $negative.forbidden.Count
        negativeOversizedFindings = $negative.oversized.Count
        positiveFindings = 0
    }
}

$entries = if ($Treeish -eq "HEAD") {
    @(Get-HeadEntries)
} else {
    @(Get-WorktreeEntries)
}
$findings = Test-Entries -Entries $entries
$gitleaks = Test-GitleaksWorkflowIntegration
$passed = $findings.forbidden.Count -eq 0 -and
    $findings.oversized.Count -eq 0 -and
    $gitleaks.configured

$result = [ordered]@{
    schema = "push-quality-repository-hygiene-v1"
    treeish = $Treeish
    entryCount = $entries.Count
    maxBlobBytes = $MaxBlobBytes
    largestBlobBytes = ($entries | Measure-Object -Property bytes -Maximum).Maximum
    forbidden = $findings.forbidden
    oversized = $findings.oversized
    secretScan = $gitleaks
    selfTest = $selfTestResult
    passed = $passed
}

$result | ConvertTo-Json -Depth 10
if (-not $passed) {
    throw "Repository hygiene gate failed"
}
