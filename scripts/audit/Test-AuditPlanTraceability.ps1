[CmdletBinding()]
param(
    [ValidateSet("Structural", "Release")]
    [string]$Mode = "Structural",

    [string]$RepositoryRoot
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($RepositoryRoot)) {
    $RepositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\\..")).Path
} else {
    $RepositoryRoot = (Resolve-Path $RepositoryRoot).Path
}

$auditDocs = Join-Path $RepositoryRoot "docs\\audit"
$requiredFiles = @(
    "REFACTORING_PLAN.md",
    "REFACTORING_WORK_BREAKDOWN.md",
    "SECURITY_AUDIT.md",
    "SECURITY_RISK_REGISTER.md",
    "E2E_TEST_PLAN.md",
    "IMPLEMENTATION_LOG.md",
    "TEST_DEFECT_LOG.md",
    "RACI.md"
)

$errors = [System.Collections.Generic.List[string]]::new()

function Add-TraceabilityError {
    param([string]$Message)
    $errors.Add($Message)
}

function Read-AuditDocument {
    param([string]$Name)
    $path = Join-Path $auditDocs $Name
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        Add-TraceabilityError "Missing required document: $Name"
        return ""
    }
    return [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
}

foreach ($required in $requiredFiles) {
    $path = Join-Path $auditDocs $required
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        Add-TraceabilityError "Missing required document: $required"
    }
}

$plan = Read-AuditDocument "REFACTORING_PLAN.md"
$wbs = Read-AuditDocument "REFACTORING_WORK_BREAKDOWN.md"
$securityAudit = Read-AuditDocument "SECURITY_AUDIT.md"
$riskRegister = Read-AuditDocument "SECURITY_RISK_REGISTER.md"
$e2e = Read-AuditDocument "E2E_TEST_PLAN.md"
$raci = Read-AuditDocument "RACI.md"

$rfMatches = [regex]::Matches($plan, "(?m)^\|\s*(AUD-RF-[0-9]{3})\s*\|")
$rfIds = @($rfMatches | ForEach-Object { $_.Groups[1].Value })
$rfUnique = @($rfIds | Sort-Object -Unique)
if ($rfIds.Count -ne $rfUnique.Count) {
    Add-TraceabilityError "Duplicate AUD-RF row IDs detected."
}
if ($rfUnique.Count -ne 50) {
    Add-TraceabilityError "Expected 50 AUD-RF rows, found $($rfUnique.Count)."
}

$wpMatches = [regex]::Matches(
    $wbs,
    "(?m)^\|\s*(AUD-WP-([0-9]{3})-[0-9]{2})\s*\|([^\r\n]*)$"
)
$wpIds = @($wpMatches | ForEach-Object { $_.Groups[1].Value })
$wpUnique = @($wpIds | Sort-Object -Unique)
if ($wpIds.Count -ne $wpUnique.Count) {
    Add-TraceabilityError "Duplicate AUD-WP row IDs detected."
}
if ($wpUnique.Count -ne 125) {
    Add-TraceabilityError "Expected 125 AUD-WP rows, found $($wpUnique.Count)."
}

$wpByParent = @{}
foreach ($match in $wpMatches) {
    $wpId = $match.Groups[1].Value
    $parent = "AUD-RF-$($match.Groups[2].Value)"
    $declaredParent = [regex]::Match($match.Groups[3].Value, "^\s*(AUD-RF-[0-9]{3})\s*\|")
    if ($declaredParent.Success -and $declaredParent.Groups[1].Value -ne $parent) {
        Add-TraceabilityError "$wpId declares parent $($declaredParent.Groups[1].Value), expected $parent from its stable ID."
    }
    if ($parent -notin $rfUnique) {
        Add-TraceabilityError "$wpId references unknown parent $parent."
    }
    if (-not $wpByParent.ContainsKey($parent)) {
        $wpByParent[$parent] = [System.Collections.Generic.List[string]]::new()
    }
    $wpByParent[$parent].Add($wpId)
}
foreach ($rf in $rfUnique) {
    if (-not $wpByParent.ContainsKey($rf) -or $wpByParent[$rf].Count -eq 0) {
        Add-TraceabilityError "$rf has no executable AUD-WP child."
    }
}

$scenarioMatches = [regex]::Matches(
    $e2e,
    "(?m)^\|\s*([0-9]{1,3})\s+\u00B7\s+([A-Z]{2}-[A-Z]+-[0-9]{3})\s*\|"
)
$scenarioNumbers = @($scenarioMatches | ForEach-Object { [int]$_.Groups[1].Value })
$scenarioIds = @($scenarioMatches | ForEach-Object { $_.Groups[2].Value })
$scenarioUnique = @($scenarioIds | Sort-Object -Unique)
if ($scenarioMatches.Count -ne 100 -or $scenarioUnique.Count -ne 100) {
    Add-TraceabilityError "Expected 100 unique E2E scenarios, found rows=$($scenarioMatches.Count), unique=$($scenarioUnique.Count)."
}
if ((($scenarioNumbers | Sort-Object) -join ",") -ne ((1..100) -join ",")) {
    Add-TraceabilityError "E2E scenario ordinals must be exactly 1..100."
}

$riskRows = [regex]::Matches($riskRegister, "(?m)^\|\s*(AUD-SEC-[0-9]{2})\s*\|[^\r\n]+$")
$riskIds = @($riskRows | ForEach-Object { $_.Groups[1].Value })
$riskUnique = @($riskIds | Sort-Object -Unique)
if ($riskIds.Count -ne $riskUnique.Count) {
    Add-TraceabilityError "Duplicate primary security finding rows detected."
}
if ($riskUnique.Count -ne 19) {
    Add-TraceabilityError "Expected 19 security findings, found $($riskUnique.Count)."
}

foreach ($rowMatch in $riskRows) {
    $line = $rowMatch.Value.Trim()
    $cells = @($line.Trim("|").Split("|") | ForEach-Object { $_.Trim() })
    if ($cells.Count -lt 8) {
        Add-TraceabilityError "Malformed security row: $line"
        continue
    }
    $finding = $cells[0]
    $related = $cells[3]
    $tests = $cells[4]
    $owner = $cells[5]
    $status = $cells[6]

    $relatedRf = @([regex]::Matches($related, "AUD-RF-[0-9]{3}") | ForEach-Object { $_.Value } | Sort-Object -Unique)
    if ($relatedRf.Count -eq 0) {
        Add-TraceabilityError "$finding has no AUD-RF remediation link."
    }
    foreach ($rf in $relatedRf) {
        if ($rf -notin $rfUnique) {
            Add-TraceabilityError "$finding references unknown $rf."
        } elseif (-not $wpByParent.ContainsKey($rf)) {
            Add-TraceabilityError "$finding remediation $rf has no AUD-WP children."
        }
    }

    $testIds = @([regex]::Matches($tests, "[A-Z]{2}-[A-Z]+-[0-9]{3}") | ForEach-Object { $_.Value } | Sort-Object -Unique)
    if ($testIds.Count -eq 0) {
        Add-TraceabilityError "$finding has no executable E2E/test ID."
    }
    foreach ($testId in $testIds) {
        if ($testId -notin $scenarioUnique) {
            Add-TraceabilityError "$finding references unknown scenario $testId."
        }
    }

    if ([string]::IsNullOrWhiteSpace($owner) -or $owner -match "(?i)TBD|UNASSIGNED") {
        Add-TraceabilityError "$finding has no accountable role."
    }
    if ($securityAudit -notmatch [regex]::Escape($finding)) {
        Add-TraceabilityError "$finding is absent from SECURITY_AUDIT.md."
    }
    if ($status -notin @("OPEN", "MITIGATING", "MITIGATED", "ACCEPTED", "EXPIRED", "NOT_APPLICABLE")) {
        Add-TraceabilityError "$finding has unsupported status $status."
    }
}

$markdownFiles = Get-ChildItem -LiteralPath $auditDocs -Filter "*.md" -File -Recurse
foreach ($file in $markdownFiles) {
    $text = [System.IO.File]::ReadAllText($file.FullName, [System.Text.Encoding]::UTF8)
    $links = [regex]::Matches($text, "\[[^\]]+\]\(([^)]+)\)")
    foreach ($link in $links) {
        $target = $link.Groups[1].Value.Split("#")[0]
        if ([string]::IsNullOrWhiteSpace($target) -or $target -match "^(?i:https?://|/)") {
            continue
        }
        if ($target -notmatch "(?i)\.(md|json)$") {
            continue
        }
        $resolved = Join-Path $file.DirectoryName $target
        if (-not (Test-Path -LiteralPath $resolved)) {
            Add-TraceabilityError "Broken local link in $($file.Name): $target"
        }
    }
}

if ($Mode -eq "Release") {
    $raciRows = [regex]::Matches($raci, "(?m)^\|\s*(TL|BE|FE|DBA|SEC|PRIV|QA|SRE|PO)\s*\|[^\r\n]+$")
    $raciRoles = @($raciRows | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    if ($raciRoles.Count -ne 9) {
        Add-TraceabilityError "Release mode requires all 9 RACI roles."
    }
    foreach ($raciRow in $raciRows) {
        if ($raciRow.Value -match "(?i)UNASSIGNED|PENDING|REQUIRED") {
            Add-TraceabilityError "Release mode rejects incomplete RACI row: $($raciRow.Groups[1].Value)."
        }
    }
}

if ($errors.Count -gt 0) {
    $errors | ForEach-Object { Write-Error $_ -ErrorAction Continue }
    throw "Audit plan traceability failed in $Mode mode with $($errors.Count) error(s)."
}

Write-Information (
    "Audit plan traceability passed: mode={0}, RF={1}, WP={2}, findings={3}, E2E={4}, Markdown={5}." -f
    $Mode, $rfUnique.Count, $wpUnique.Count, $riskUnique.Count, $scenarioUnique.Count, $markdownFiles.Count
) -InformationAction Continue
