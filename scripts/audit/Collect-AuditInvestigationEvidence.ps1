[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'PRODUCTION')]
    [string]$Environment,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{40}([0-9a-f]{24})?$')]
    [string]$CommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._:-]{2,127}$')]
    [string]$BuildId,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$From,

    [datetimeoffset]$To = [datetimeoffset]::UtcNow,

    [string]$DatabaseHost = 'localhost',

    [ValidateRange(1, 65535)]
    [int]$DatabasePort = 5432,

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseName = 'ragdb',

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseUser = 'qa_audit_query',

    [string]$OutputPath = 'build/reports/audit-scripted-investigation-probe.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Assert-ExactProperties {
    param([object]$Value, [string[]]$Expected, [string]$Path)
    $actual = @($Value.PSObject.Properties.Name | Sort-Object)
    $wanted = @($Expected | Sort-Object)
    if (@(Compare-Object -ReferenceObject $wanted -DifferenceObject $actual).Count -ne 0) {
        throw "$Path properties must be exactly: $($wanted -join ', ')."
    }
}

$fromUtc = $From.ToUniversalTime()
$toUtc = $To.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Audit investigation window must be between 1 hour and 31 days.'
}

$psql = Get-Command psql -ErrorAction Stop
$sqlFile = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-investigations.sql'))
$querySha256 = (Get-FileHash -LiteralPath $sqlFile -Algorithm SHA256).Hash.ToLowerInvariant()
$validator = Join-Path $PSScriptRoot 'Test-AuditInvestigationProbeEvidence.ps1'
$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$temporaryOutput = Join-Path $outputDirectory (
    ".$([System.IO.Path]::GetFileName($absoluteOutput)).$([guid]::NewGuid().ToString('N')).tmp"
)

$previousPassword = $env:PGPASSWORD
try {
    if ([string]::IsNullOrWhiteSpace($env:PGPASSWORD)) {
        if ([string]::IsNullOrWhiteSpace($env:QA_DB_AUDIT_QUERY_PASSWORD)) {
            throw 'Set PGPASSWORD or QA_DB_AUDIT_QUERY_PASSWORD from the secret manager.'
        }
        $env:PGPASSWORD = $env:QA_DB_AUDIT_QUERY_PASSWORD
    }

    $arguments = @(
        '--no-psqlrc', '--quiet', '--tuples-only', '--no-align',
        '--host', $DatabaseHost, '--port', $DatabasePort,
        '--dbname', $DatabaseName, '--username', $DatabaseUser,
        '--set', "from_utc=$($fromUtc.ToString('O'))",
        '--set', "to_utc=$($toUtc.ToString('O'))",
        '--file', $sqlFile
    )
    $result = & $psql.Source @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Audit investigation query failed with exit code $LASTEXITCODE."
    }

    $json = ($result -join [Environment]::NewLine).Trim()
    if ([string]::IsNullOrWhiteSpace($json)) {
        throw 'Audit investigation query returned an empty result.'
    }
    $raw = $json | ConvertFrom-Json
    Assert-ExactProperties -Value $raw -Path '$rawProbe' -Expected @(
        'evidenceType', 'generatedAt', 'from', 'to', 'iam', 'agent', 'system',
        'containsIdentifiers'
    )
    Assert-ExactProperties -Value $raw.iam -Path '$rawProbe.iam' -Expected @(
        'event_count', 'missing_actor', 'missing_target', 'missing_correlation',
        'ambiguous_outcome'
    )
    Assert-ExactProperties -Value $raw.agent -Path '$rawProbe.agent' -Expected @(
        'event_count', 'non_agent_executor', 'missing_initiator', 'missing_target',
        'missing_correlation', 'missing_run', 'ambiguous_terminal'
    )
    Assert-ExactProperties -Value $raw.system -Path '$rawProbe.system' -Expected @(
        'event_count', 'unexpected_actor', 'missing_correlation', 'ambiguous_outcome',
        'source_count'
    )
    if ($raw.evidenceType -ne 'AUDIT_SCRIPTED_INVESTIGATION_RAW_PROBE') {
        throw 'Audit investigation query returned an unexpected evidence type.'
    }
    if ($raw.containsIdentifiers -isnot [bool] -or $raw.containsIdentifiers) {
        throw 'Audit investigation query must return containsIdentifiers=false.'
    }
    $rawFrom = [datetimeoffset]::Parse([string]$raw.from).ToUniversalTime()
    $rawTo = [datetimeoffset]::Parse([string]$raw.to).ToUniversalTime()
    if ($rawFrom -ne $fromUtc -or $rawTo -ne $toUtc) {
        throw 'Audit investigation query returned a different time window.'
    }

    $evidence = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_SCRIPTED_INVESTIGATION_PROBE'
        status = 'COMPLETE'
        environment = $Environment
        commitId = $CommitId
        buildId = $BuildId
        generatedAt = ([datetimeoffset]::Parse([string]$raw.generatedAt).ToUniversalTime().ToString('O'))
        from = $fromUtc.ToString('O')
        to = $toUtc.ToString('O')
        querySha256 = $querySha256
        containsIdentifiers = $false
        iam = [ordered]@{
            eventCount = [long]$raw.iam.event_count
            missingActor = [long]$raw.iam.missing_actor
            missingTarget = [long]$raw.iam.missing_target
            missingCorrelation = [long]$raw.iam.missing_correlation
            ambiguousOutcome = [long]$raw.iam.ambiguous_outcome
        }
        agent = [ordered]@{
            eventCount = [long]$raw.agent.event_count
            nonAgentExecutor = [long]$raw.agent.non_agent_executor
            missingInitiator = [long]$raw.agent.missing_initiator
            missingTarget = [long]$raw.agent.missing_target
            missingCorrelation = [long]$raw.agent.missing_correlation
            missingRun = [long]$raw.agent.missing_run
            ambiguousTerminal = [long]$raw.agent.ambiguous_terminal
        }
        system = [ordered]@{
            eventCount = [long]$raw.system.event_count
            unexpectedActor = [long]$raw.system.unexpected_actor
            missingCorrelation = [long]$raw.system.missing_correlation
            ambiguousOutcome = [long]$raw.system.ambiguous_outcome
            sourceCount = [long]$raw.system.source_count
        }
        limitations = @(
            'Aggregate structural probe only; it does not prove manual list/detail/related/deep-link journeys.',
            'Named Product/Security operators must complete and approve IAM, agent and system investigations.'
        )
    }
    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($evidence | ConvertTo-Json -Depth 8),
        [System.Text.UTF8Encoding]::new($false)
    )

    & $validator -EvidencePath $temporaryOutput -ExpectedEnvironment $Environment `
        -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
        -ExpectedFrom $fromUtc -ExpectedTo $toUtc -ExpectedQuerySha256 $querySha256

    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Write-Information "Audit scripted investigation probe written to $absoluteOutput" `
        -InformationAction Continue
} finally {
    if ($null -eq $previousPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPassword }
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
