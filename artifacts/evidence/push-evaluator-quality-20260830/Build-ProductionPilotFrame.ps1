param(
    [string]$QueuePath = (
        Join-Path $PSScriptRoot '..\excel-sequential-audits-20260828\global-sequential-queue.json'
    ),
    [string]$OutputDirectory = $PSScriptRoot
)

$ErrorActionPreference = 'Stop'

$resolvedQueuePath = (Resolve-Path -LiteralPath $QueuePath).Path
$queueDirectory = Split-Path -Parent $resolvedQueuePath
$queue = Get-Content -LiteralPath $resolvedQueuePath -Raw -Encoding UTF8 |
    ConvertFrom-Json

$outputRows = [System.Collections.Generic.List[object]]::new()
$lineageRows = [System.Collections.Generic.List[object]]::new()
$seenContent = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::Ordinal
)
$duplicateRows = 0
$blankSourceIds = 0

foreach ($entry in @($queue.queue | Sort-Object ordinal)) {
    $candidatePaths = @(
        @(
            Join-Path $queueDirectory ('csv\' + $entry.auditName)
            Join-Path $queueDirectory ('remaining-csv\' + $entry.auditName)
        ) | Where-Object { Test-Path -LiteralPath $_ }
    )

    if ($candidatePaths.Count -ne 1) {
        throw "Expected exactly one source CSV for '$($entry.auditName)'; found $($candidatePaths.Count)."
    }

    $sourcePath = (Resolve-Path -LiteralPath $candidatePaths[0]).Path
    $sourceRows = @(Import-Csv -LiteralPath $sourcePath -Encoding UTF8)
    if ($sourceRows.Count -ne [int]$entry.expectedRows) {
        throw "Source row count mismatch for '$($entry.auditName)': expected $($entry.expectedRows), found $($sourceRows.Count)."
    }

    for ($sourceIndex = 0; $sourceIndex -lt $sourceRows.Count; $sourceIndex++) {
        $source = $sourceRows[$sourceIndex]
        if ([string]::IsNullOrWhiteSpace($source.push_title) -or
            [string]::IsNullOrWhiteSpace($source.push_text)) {
            throw "Push text is incomplete in '$($entry.auditName)' row $($sourceIndex + 1)."
        }
        if ([string]::IsNullOrWhiteSpace($source.id)) {
            $blankSourceIds++
        }

        $contentKey = [string]::Join(
            [char]0x1F,
            @(
                [string]$source.insight_title,
                [string]$source.insight_description,
                [string]$source.push_title,
                [string]$source.push_text
            )
        )
        if (-not $seenContent.Add($contentKey)) {
            $duplicateRows++
            continue
        }

        $pilotId = 'PCQG-PROD-{0:D6}' -f ($outputRows.Count + 1)
        $outputRows.Add([pscustomobject]@{
            id = $pilotId
            insight_title = [string]$source.insight_title
            insight_description = [string]$source.insight_description
            push_title = [string]$source.push_title
            push_text = [string]$source.push_text
        })
        $lineageRows.Add([pscustomobject]@{
            pilot_id = $pilotId
            source_ordinal = [int]$entry.ordinal
            source_sheet = [string]$entry.sheetName
            source_audit_name = [string]$entry.auditName
            source_row_number = $sourceIndex + 1
            source_original_id = [string]$source.id
            source_csv_sha256 = [string]$entry.sourceCsvSha256
        })
    }
}

if ($outputRows.Count -lt 1775) {
    throw "Production pilot frame is too small: $($outputRows.Count) unique rows."
}

New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$framePath = Join-Path $OutputDirectory 'production-pilot-frame-20260831.csv'
$lineagePath = Join-Path $OutputDirectory 'production-pilot-frame-20260831.lineage.csv'
$manifestPath = Join-Path $OutputDirectory 'production-pilot-frame-20260831.manifest.json'

$outputRows | Export-Csv -LiteralPath $framePath -NoTypeInformation -Encoding utf8
$lineageRows | Export-Csv -LiteralPath $lineagePath -NoTypeInformation -Encoding utf8

$manifest = [ordered]@{
    evidenceVersion = 'push-evaluator-quality-production-pilot-frame-v1'
    generatedAt = (Get-Date).ToUniversalTime().ToString('o')
    sourceQueue = $resolvedQueuePath.Replace('\', '/')
    sourceQueueSha256 = (Get-FileHash -LiteralPath $resolvedQueuePath -Algorithm SHA256).Hash.ToLowerInvariant()
    sourceAuditCount = @($queue.queue).Count
    sourceRowCount = [int]$queue.expectedRowCount
    uniqueContentRowCount = $outputRows.Count
    exactDuplicateRowsRemoved = $duplicateRows
    blankOriginalIdCount = $blankSourceIds
    deduplicationKey = @(
        'insight_title',
        'insight_description',
        'push_title',
        'push_text'
    )
    ordering = 'queue ordinal, then one-based source row number'
    frameFile = [System.IO.Path]::GetFileName($framePath)
    frameSha256 = (Get-FileHash -LiteralPath $framePath -Algorithm SHA256).Hash.ToLowerInvariant()
    lineageFile = [System.IO.Path]::GetFileName($lineagePath)
    lineageSha256 = (Get-FileHash -LiteralPath $lineagePath -Algorithm SHA256).Hash.ToLowerInvariant()
    minimumRequiredRows = 1775
    minimumReached = $outputRows.Count -ge 1775
    uploadStatus = 'NOT_UPLOADED'
    auditStatus = 'NOT_CREATED'
}

$manifest | ConvertTo-Json -Depth 5 |
    Set-Content -LiteralPath $manifestPath -Encoding utf8

$manifest | ConvertTo-Json -Depth 5
