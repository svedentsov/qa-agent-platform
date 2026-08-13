[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

function Assert-True([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}

function Read-Repo([string]$Path) {
    Get-Content -LiteralPath (Join-Path $repoRoot $Path) -Raw -Encoding UTF8
}

function Assert-PowerShellAst([string]$Path) {
    $tokens = $null
    $errors = $null
    [void][System.Management.Automation.Language.Parser]::ParseFile(
        (Join-Path $repoRoot $Path),
        [ref]$tokens,
        [ref]$errors
    )
    Assert-True ($errors.Count -eq 0) "$Path has PowerShell parse errors."
}

$globalPath =
    'scripts\push-quality\reconcile-pcqg-e11-global-template-overrides.ps1'
$projectPath =
    'scripts\push-quality\reconcile-pcqg-e11-project-overrides.ps1'
$profilePath =
    'scripts\push-quality\reconcile-pcqg-e11-profile-publications.ps1'
foreach ($path in @($globalPath, $projectPath, $profilePath)) {
    Assert-PowerShellAst $path
}

$global = Read-Repo $globalPath
$project = Read-Repo $projectPath
$profile = Read-Repo $profilePath
foreach ($required in @(
    '48zo-health-fact-required-evidence-template-successors.json',
    '48zp-health-fact-required-evidence-cases.json',
    'Build-ModeAwareContent',
    'Get-ComparableRuntimeJson $current.runtimeConfiguration',
    '[string[]]$EvaluatorCodes = @()',
    '$current.promptDigest -eq [string]$preview.promptDigest',
    'Measure-ModeAwarePrompt',
    '$preflight.failedCount -gt 0'
)) {
    Assert-True ($global.Contains($required)) `
        "Global reconciliation is missing '$required'."
}
foreach ($required in @(
    '48f-project-override-continuous-calibration-cases.json',
    'Test-CustomPromptParity',
    'Test-ExactRuntimeParity',
    'Test-ModeAwareTemplate',
    'decimal score'
)) {
    Assert-True ($project.Contains($required)) `
        "Project reconciliation is missing '$required'."
}
foreach ($required in @(
    'New-RemappedFormula',
    'New-PrunedFormula',
    'Normalize-IntegerWeights',
    'Formula-PolicyFingerprint',
    'Profile-PolicyFingerprint',
    'PublishPrunedDefault',
    'REPUBLISHED_NUMERIC_PRUNED_DEFAULT',
    'definitionDigest',
    'promptDigest',
    'PCQG_E11_SUPERSEDED_NUMERIC_SUCCESSOR',
    '/retire',
    '$familyOffset'
)) {
    Assert-True ($profile.Contains($required)) `
        "Profile reconciliation is missing '$required'."
}

$templates = Read-Repo `
    'docs\plans\push-content-quality-gate\48zo-health-fact-required-evidence-template-successors.json' |
    ConvertFrom-Json
$matrix = Read-Repo `
    'docs\plans\push-content-quality-gate\48zp-health-fact-required-evidence-cases.json' |
    ConvertFrom-Json
Assert-True (@($templates).Count -eq 51) '48zo must contain 51 templates.'
Assert-True ([int]$matrix.evaluatorCount -eq 51 -and
    [int]$matrix.caseCount -eq 153) '48zp must contain 51/153 cases.'
$binary = @($templates | Where-Object {
    $_.runtimeConfiguration.output.scoreScale.mode -eq 'BINARY'
})
$continuous = @($templates | Where-Object {
    $_.runtimeConfiguration.output.scoreScale.mode -eq 'CONTINUOUS'
})
Assert-True ($binary.Count -eq 9 -and $continuous.Count -eq 42) `
    '48zo must contain 9 binary and 42 continuous templates.'

foreach ($template in $templates) {
    $procedure = @($template.content.numericRubric.procedure) -join ' '
    Assert-True ($procedure.Contains('[DIR]') -and
        $procedure -match 'score=1.*score=0') `
        "Score direction is missing for $($template.evaluatorCode)."
    Assert-True ([string]$template.compiledPrompt -notmatch
        'COMPLIANT|VIOLATION|ABSTAIN') `
        "Categorical vocabulary remains in $($template.evaluatorCode)."
    Assert-True (([string]$template.compiledPrompt).Length -le 4000) `
        "Prompt budget exceeded for $($template.evaluatorCode)."
    $row = @($matrix.rows | Where-Object {
        $_.evaluatorCode -eq $template.evaluatorCode
    })
    Assert-True ($row.Count -eq 1 -and @($row[0].cases).Count -eq 3) `
        "Calibration parity failed for $($template.evaluatorCode)."
    Assert-True ([string]$row[0].promptDigest -eq
        [string]$template.promptDigest) `
        "Prompt digest mismatch for $($template.evaluatorCode)."
}

$applicabilityCodes = @(
    'TOV_UNFAMILIAR_EXPLANATION',
    'TOV_NO_DECEPTION',
    'TOV_EMOJI_SEMANTIC_FIT',
    'TOV_CRM_NUMBER_EXCEPTION'
)
foreach ($evaluatorCode in $applicabilityCodes) {
    $template = @($templates | Where-Object evaluatorCode -eq $evaluatorCode)
    Assert-True ($template.Count -eq 1 -and
        ([string]$template[0].compiledPrompt).Contains(
            '[APPLICABILITY-NO-MATCH-SCORE-1]')) `
        "Applicability rule is missing for $evaluatorCode."
}

Write-Output (
    'PCQG-E11 reconciliation contracts PASS: ' +
    'AST=3, templates=51, binary=9, continuous=42, calibration=153.'
)
