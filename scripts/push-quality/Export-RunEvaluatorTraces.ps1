[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^[0-9a-fA-F-]{36}$')]
    [string]$RunId,

    [Parameter(Mandatory)]
    [string]$OutputDirectory,

    [ValidateRange(-1, 500)]
    [int]$ExpectedEvaluatorCount = -1,

    [ValidateRange(-1, 1000000)]
    [int]$ExpectedTerminalResultCount = -1,

    [ValidateRange(-1, 1000000)]
    [int]$ExpectedLlmExchangeCount = -1,

    [ValidatePattern('^[a-zA-Z0-9_.-]+$')]
    [string]$PostgresContainer = 'rag-postgres',

    [ValidatePattern('^[a-zA-Z0-9_.-]+$')]
    [string]$DatabaseUser = 'user',

    [ValidatePattern('^[a-zA-Z0-9_.-]+$')]
    [string]$DatabaseName = 'ragdb'
)

$ErrorActionPreference = 'Stop'
$utf8 = [Text.UTF8Encoding]::new($false)
$scriptDirectory = Split-Path -Parent $PSCommandPath
$sqlPath = Join-Path $scriptDirectory 'sql/export-run-evaluator-traces.sql'

function ConvertTo-CanonicalValue {
    param([AllowNull()][object]$Value)

    if ($null -eq $Value) {
        return $null
    }
    if ($Value -is [string] -or $Value -is [ValueType]) {
        return $Value
    }
    if ($Value -is [Collections.IDictionary]) {
        $ordered = [ordered]@{}
        foreach ($key in @($Value.Keys | Sort-Object)) {
            $ordered[$key] = ConvertTo-CanonicalValue $Value[$key]
        }
        return [pscustomobject]$ordered
    }
    if ($Value -is [Collections.IEnumerable]) {
        return @($Value | ForEach-Object { ConvertTo-CanonicalValue $_ })
    }

    $properties = @($Value.PSObject.Properties | Sort-Object Name)
    $canonical = [ordered]@{}
    foreach ($property in $properties) {
        $canonical[$property.Name] = ConvertTo-CanonicalValue $property.Value
    }
    return [pscustomobject]$canonical
}

function Test-EquivalentJsonValue {
    param(
        [AllowNull()][object]$Left,
        [AllowNull()][object]$Right
    )

    $numericTypes = @(
        [byte], [sbyte], [int16], [uint16], [int32], [uint32],
        [int64], [uint64], [single], [double], [decimal]
    )
    if ($null -ne $Left -and $null -ne $Right -and
        $numericTypes -contains $Left.GetType() -and
        $numericTypes -contains $Right.GetType()) {
        return [decimal]$Left -eq [decimal]$Right
    }

    $leftJson = ConvertTo-CanonicalValue $Left |
        ConvertTo-Json -Depth 100 -Compress
    $rightJson = ConvertTo-CanonicalValue $Right |
        ConvertTo-Json -Depth 100 -Compress
    return $leftJson -ceq $rightJson
}

function Get-NormalizationDiff {
    param([Parameter(Mandatory)][pscustomobject]$Record)

    if ($null -eq $Record.rawResponse) {
        return [ordered]@{
            availability = 'NOT_AVAILABLE'
            reason = 'RAW_RESPONSE_NOT_STORED'
            normalizationApplied = $null
            changedFields = @()
            rawEnvelope = $null
            normalizationCode = $null
            normalizationCodeAvailability = 'NOT_PERSISTED'
        }
    }
    if ($null -eq $Record.finalEnvelope) {
        return [ordered]@{
            availability = 'NOT_AVAILABLE'
            reason = 'FINAL_ENVELOPE_NOT_STORED'
            normalizationApplied = $null
            changedFields = @()
            rawEnvelope = $null
            normalizationCode = $null
            normalizationCodeAvailability = 'NOT_PERSISTED'
        }
    }

    try {
        $rawDocument = $Record.rawResponse | ConvertFrom-Json -Depth 100
    } catch {
        return [ordered]@{
            availability = 'RAW_RESPONSE_INVALID_JSON'
            reason = 'RAW_RESPONSE_CANNOT_BE_PARSED'
            normalizationApplied = $null
            changedFields = @()
            rawEnvelope = $null
            normalizationCode = $null
            normalizationCodeAvailability = 'NOT_PERSISTED'
        }
    }

    $rawResults = @($rawDocument.results)
    if ($rawResults.Count -ne 1 -or $null -eq $rawResults[0]) {
        return [ordered]@{
            availability = 'RAW_RESULT_AMBIGUOUS'
            reason = "EXPECTED_ONE_RAW_RESULT_GOT_$($rawResults.Count)"
            normalizationApplied = $null
            changedFields = @()
            rawEnvelope = $null
            normalizationCode = $null
            normalizationCodeAvailability = 'NOT_PERSISTED'
        }
    }

    $rawEnvelope = $rawResults[0]
    $finalEnvelope = $Record.finalEnvelope
    $rawScore = $rawEnvelope.score
    $finalScore = $finalEnvelope.rawScore
    $scoreChanged = -not (Test-EquivalentJsonValue $rawScore $finalScore)
    $reasonChanged = -not (
        Test-EquivalentJsonValue $rawEnvelope.reason $finalEnvelope.reason
    )
    $evidenceChanged = -not (
        Test-EquivalentJsonValue $rawEnvelope.evidence $finalEnvelope.evidence
    )
    $changedFields = @()
    if ($scoreChanged) { $changedFields += 'score' }
    if ($reasonChanged) { $changedFields += 'reason' }
    if ($evidenceChanged) { $changedFields += 'evidence' }

    return [ordered]@{
        availability = 'COMPUTED'
        reason = $null
        normalizationApplied = $changedFields.Count -gt 0
        changedFields = $changedFields
        rawEnvelope = $rawEnvelope
        comparisonMethod = 'RAW_SINGLE_RESULT_VS_FINAL_ENVELOPE_FIELDS_V1'
        normalizationCode = $null
        normalizationCodeAvailability = 'NOT_PERSISTED'
        score = [ordered]@{
            raw = $rawScore
            final = $finalScore
            changed = $scoreChanged
        }
        reasonField = [ordered]@{
            raw = $rawEnvelope.reason
            final = $finalEnvelope.reason
            changed = $reasonChanged
        }
        evidence = [ordered]@{
            raw = $rawEnvelope.evidence
            final = $finalEnvelope.evidence
            changed = $evidenceChanged
        }
    }
}

function Assert-ExpectedCount {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][int]$Actual,
        [Parameter(Mandatory)][int]$Expected
    )

    if ($Expected -ge 0 -and $Actual -ne $Expected) {
        throw "Expected exactly $Expected $Name records, got $Actual."
    }
}

function Write-JsonLines {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][object[]]$Records
    )

    $lines = @($Records | ForEach-Object {
        $_ | ConvertTo-Json -Depth 100 -Compress
    })
    $content = if ($lines.Count -eq 0) { '' } else {
        ($lines -join "`n") + "`n"
    }
    [IO.File]::WriteAllText($Path, $content, $utf8)
}

if (-not (Test-Path -LiteralPath $sqlPath -PathType Leaf)) {
    throw "Trace export SQL helper is missing: $sqlPath"
}

$sql = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $sqlPath))
$raw = $sql | docker exec -i $PostgresContainer psql -qAt -X `
    -U $DatabaseUser -d $DatabaseName -v ON_ERROR_STOP=1 `
    -v "run_id=$RunId" 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Read-only evaluator trace export failed:`n$($raw | Out-String)"
}

$wrappedRecords = @($raw |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
    ForEach-Object { $_ | ConvertFrom-Json -Depth 100 })

$summaries = @($wrappedRecords |
    Where-Object { $_.recordType -eq 'EVALUATOR_SUMMARY' } |
    ForEach-Object { $_.record })
$terminalResults = @($wrappedRecords |
    Where-Object { $_.recordType -eq 'TERMINAL_RESULT_ENVELOPE' } |
    ForEach-Object { $_.record })
$llmExchanges = @($wrappedRecords |
    Where-Object { $_.recordType -eq 'LLM_ATTEMPT_EXCHANGE' } |
    ForEach-Object { $_.record })
$recognizedCount = $summaries.Count + $terminalResults.Count +
    $llmExchanges.Count
if ($recognizedCount -ne $wrappedRecords.Count) {
    throw "Exporter returned unrecognized record types."
}

Assert-ExpectedCount 'evaluator summary' $summaries.Count `
    $ExpectedEvaluatorCount
Assert-ExpectedCount 'terminal result envelope' $terminalResults.Count `
    $ExpectedTerminalResultCount
Assert-ExpectedCount 'LLM attempt exchange' $llmExchanges.Count `
    $ExpectedLlmExchangeCount

foreach ($record in @($terminalResults) + @($llmExchanges)) {
    $diff = Get-NormalizationDiff $record
    $record | Add-Member -NotePropertyName normalizationDiff `
        -NotePropertyValue $diff -Force
}

$resolvedOutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
[IO.Directory]::CreateDirectory($resolvedOutputDirectory) | Out-Null
$summaryPath = Join-Path $resolvedOutputDirectory 'evaluator-summary.jsonl'
$terminalPath = Join-Path $resolvedOutputDirectory `
    'terminal-result-envelopes.jsonl'
$exchangePath = Join-Path $resolvedOutputDirectory `
    'llm-attempt-exchanges.jsonl'
$manifestPath = Join-Path $resolvedOutputDirectory 'trace-export-manifest.json'

Write-JsonLines $summaryPath $summaries
Write-JsonLines $terminalPath $terminalResults
Write-JsonLines $exchangePath $llmExchanges

$files = @($summaryPath, $terminalPath, $exchangePath) | ForEach-Object {
    [ordered]@{
        name = Split-Path -Leaf $_
        sha256 = (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash.ToLower()
        bytes = (Get-Item -LiteralPath $_).Length
    }
}
$manifest = [ordered]@{
    evidenceVersion = 'push-evaluator-trace-export-v2'
    runId = $RunId.ToLowerInvariant()
    transactionMode = 'READ_ONLY'
    recordCounts = [ordered]@{
        evaluatorSummaries = $summaries.Count
        terminalResultEnvelopes = $terminalResults.Count
        llmAttemptExchanges = $llmExchanges.Count
    }
    files = $files
}
[IO.File]::WriteAllText(
    $manifestPath,
    ($manifest | ConvertTo-Json -Depth 20) + "`n",
    $utf8
)

Write-Output (
    "Wrote {0} summaries, {1} terminal envelopes and {2} LLM exchanges to {3}" `
        -f $summaries.Count, $terminalResults.Count, $llmExchanges.Count,
           $resolvedOutputDirectory
)
