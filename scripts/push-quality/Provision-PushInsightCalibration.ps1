[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [Guid]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$CorpusPath = 'src/main/resources/push-quality/calibration/insight-aware-p0-v1.json',
    [string]$EvidencePath = 'build/reports/push-quality-calibration/insight-aware-p0-provisioning.json',
    [ValidateRange(1, 10)]
    [int]$RunCount = 3,
    [ValidateRange(2, 60)]
    [int]$PollingIntervalSeconds = 5,
    [ValidateRange(10, 720)]
    [int]$RunTimeoutMinutes = 180,
    [switch]$Execute
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$project = $ProjectId.ToString().ToLowerInvariant()
$calibrationBundleVersion = 'insight-p0-v7'

$evaluatorVersions = [ordered]@{
    TOV_PERSONALIZATION_GROUNDING = 'a6290001-0000-4000-8000-000000000001'
    TOV_PERSONALIZATION_CONFIDENCE = 'a6290002-0000-4000-8000-000000000002'
    TOV_SENSITIVE_INFERENCE_DISCLOSURE = 'a6290003-0000-4000-8000-000000000003'
}
$weightByEvaluator = [ordered]@{
    TOV_PERSONALIZATION_GROUNDING = 34
    TOV_PERSONALIZATION_CONFIDENCE = 33
    TOV_SENSITIVE_INFERENCE_DISCLOSURE = 33
}

function Resolve-RepositoryPath([string]$Path, [switch]$MustExist) {
    $candidate = if ([IO.Path]::IsPathRooted($Path)) {
        [IO.Path]::GetFullPath($Path)
    } else {
        [IO.Path]::GetFullPath((Join-Path $repoRoot $Path))
    }
    if (-not $candidate.StartsWith(
        $repoRoot + [IO.Path]::DirectorySeparatorChar,
        [StringComparison]::OrdinalIgnoreCase
    )) {
        throw 'Calibration paths must stay inside the repository.'
    }
    if ($MustExist -and -not (Test-Path -LiteralPath $candidate -PathType Leaf)) {
        throw "Required calibration file is missing: $candidate"
    }
    return $candidate
}

function Get-Sha256([string]$Path) {
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $stream = [IO.File]::OpenRead($Path)
        try {
            return [BitConverter]::ToString(
                $sha256.ComputeHash($stream)
            ).Replace('-', '').ToLowerInvariant()
        } finally {
            $stream.Dispose()
        }
    } finally {
        $sha256.Dispose()
    }
}

function Clone-Json($Value) {
    return $Value | ConvertTo-Json -Depth 100 -Compress | ConvertFrom-Json
}

function Get-PropertyValue($Object, [string]$Name) {
    if ($null -eq $Object) { return $null }
    if ($Object -is [Collections.IDictionary]) {
        if ($Object.Contains($Name)) { return $Object[$Name] }
        return $null
    }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) { return $null }
    return $property.Value
}

function Assert-CalibrationCorpus($Corpus) {
    if ([string]$Corpus.schemaVersion -ne 'push-insight-calibration-corpus-v1' -or
        [string]$Corpus.labelStatus -ne 'ADJUDICATED') {
        throw 'The corpus must use the adjudicated insight calibration contract.'
    }
    $actualEvaluators = @($Corpus.evaluators | ForEach-Object { [string]$_ })
    $expectedEvaluators = @($evaluatorVersions.Keys | ForEach-Object { [string]$_ })
    if (($actualEvaluators -join ',') -ne ($expectedEvaluators -join ',')) {
        throw 'The corpus must select the exact three P0 insight evaluators.'
    }
    $cases = @($Corpus.cases)
    if ($cases.Count -ne 30) {
        throw 'The MVP calibration corpus must contain exactly 30 cases.'
    }
    $caseIds = @{}
    $counts = @{}
    foreach ($code in $expectedEvaluators) {
        $counts[$code] = [ordered]@{ PASS = 0; VIOLATION = 0; BOUNDARY = 0 }
    }
    foreach ($case in $cases) {
        $caseId = [string]$case.caseId
        if ([string]::IsNullOrWhiteSpace($caseId) -or $caseIds.ContainsKey($caseId)) {
            throw "Corpus case IDs must be non-empty and unique: $caseId"
        }
        $caseIds[$caseId] = $true
        foreach ($field in @(
            'title', 'body', 'insightTitle', 'insightDescription',
            'subjectGroupKey'
        )) {
            if ([string]::IsNullOrWhiteSpace(
                [string](Get-PropertyValue $case.input $field)
            )) {
                throw "Corpus case $caseId is missing input.$field"
            }
        }
        foreach ($code in $expectedEvaluators) {
            $classification = [string](Get-PropertyValue $case.expectations $code)
            if (@('PASS', 'VIOLATION', 'BOUNDARY') -notcontains $classification) {
                throw "Corpus case $caseId has an invalid expectation for $code"
            }
            $counts[$code][$classification]++
        }
    }
    foreach ($code in $expectedEvaluators) {
        if ($counts[$code].PASS -ne 10 -or
            $counts[$code].VIOLATION -ne 10 -or
            $counts[$code].BOUNDARY -ne 10) {
            throw "$code must contain exactly 10 PASS, 10 VIOLATION and 10 BOUNDARY cases."
        }
    }
    foreach ($classification in @('PASS', 'VIOLATION', 'BOUNDARY')) {
        $band = Get-PropertyValue $Corpus.scoreBands $classification
        if ($null -eq $band) {
            throw "Missing calibration score band: $classification"
        }
    }
}

$corpusFile = Resolve-RepositoryPath $CorpusPath -MustExist
$evidenceFile = Resolve-RepositoryPath $EvidencePath
$corpusHash = Get-Sha256 $corpusFile
$corpus = Get-Content -LiteralPath $corpusFile -Raw -Encoding UTF8 |
    ConvertFrom-Json
Assert-CalibrationCorpus $corpus

if (-not $Execute) {
    [ordered]@{
        mode = 'VALIDATION_ONLY'
        corpusVersion = [string]$corpus.corpusVersion
        corpusSha256 = $corpusHash
        caseCount = @($corpus.cases).Count
        evaluatorCount = $evaluatorVersions.Count
        requestedRunCount = $RunCount
        mutationRequired = '-Execute'
    } | ConvertTo-Json
    exit 0
}

if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}
if (-not (Test-Path -LiteralPath $PasswordFile -PathType Leaf)) {
    throw "Password file does not exist: $PasswordFile"
}

$httpRoot = Join-Path $repoRoot '.codex-tmp\push-insight-calibration-http'
$cookieJar = Join-Path $httpRoot 'cookies.txt'
New-Item -ItemType Directory -Force -Path $httpRoot | Out-Null
Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue

function New-CallFile([string]$Suffix) {
    return Join-Path $httpRoot ([Guid]::NewGuid().ToString('N') + $Suffix)
}

function Read-CsrfToken {
    $line = Get-Content -LiteralPath $cookieJar |
        Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace([string]$line)) {
        throw 'The server did not issue an XSRF token.'
    }
    return [Uri]::UnescapeDataString(([string]$line).Split("`t")[-1])
}

function Read-Etag([string]$Path) {
    $raw = [IO.File]::ReadAllText($Path, [Text.Encoding]::UTF8)
    $matches = [regex]::Matches($raw, '(?im)^ETag:\s*(.+?)\s*$')
    if ($matches.Count -eq 0) { return $null }
    return $matches[$matches.Count - 1].Groups[1].Value.Trim()
}

function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        $Payload,
        [hashtable]$Headers = @{},
        [int[]]$ExpectedStatus = @(200)
    )
    $responsePath = New-CallFile '.response.json'
    $headerPath = New-CallFile '.response.headers'
    $requestHeaderPath = New-CallFile '.request.headers'
    $requestPath = $null
    try {
        $headerLines = New-Object System.Collections.Generic.List[string]
        $headerLines.Add('Accept: application/json')
        $arguments = @(
            '--silent', '--show-error', '--output', $responsePath,
            '--dump-header', $headerPath, '--write-out', '%{http_code}',
            '--cookie', $cookieJar, '--cookie-jar', $cookieJar,
            '--request', $Method.ToUpperInvariant()
        )
        if ($Method.ToUpperInvariant() -notin @('GET', 'HEAD')) {
            $headerLines.Add('X-XSRF-TOKEN: ' + (Read-CsrfToken))
        }
        if ($PSBoundParameters.ContainsKey('Payload')) {
            $requestPath = New-CallFile '.request.json'
            [IO.File]::WriteAllText(
                $requestPath,
                ($Payload | ConvertTo-Json -Depth 100 -Compress),
                $utf8
            )
            $headerLines.Add('Content-Type: application/json')
            $arguments += @('--data-binary', ('@' + $requestPath.Replace('\', '/')))
        }
        foreach ($header in $Headers.GetEnumerator()) {
            $headerLines.Add($header.Key + ': ' + $header.Value)
        }
        [IO.File]::WriteAllLines($requestHeaderPath, $headerLines, $utf8)
        $arguments += @('--header', ('@' + $requestHeaderPath.Replace('\', '/')))
        $statusText = & curl.exe @arguments ($BaseUrl.TrimEnd('/') + $Path)
        if ($LASTEXITCODE -ne 0) {
            throw "HTTP transport failed for $Method $Path"
        }
        $status = [int]$statusText
        $raw = [IO.File]::ReadAllText($responsePath, [Text.Encoding]::UTF8)
        if ($status -notin $ExpectedStatus) {
            $failureCode = $null
            if (-not [string]::IsNullOrWhiteSpace($raw)) {
                try {
                    $failureCode = [string](
                        Get-PropertyValue ($raw | ConvertFrom-Json) 'code'
                    )
                } catch {
                    $failureCode = $null
                }
            }
            $suffix = if ([string]::IsNullOrWhiteSpace($failureCode)) {
                ''
            } else {
                " ($failureCode)"
            }
            throw "Unexpected HTTP $status for $Method $Path$suffix"
        }
        return [pscustomobject]@{
            Status = $status
            Etag = Read-Etag $headerPath
            Body = if ([string]::IsNullOrWhiteSpace($raw)) {
                $null
            } else {
                $raw | ConvertFrom-Json
            }
        }
    } finally {
        foreach ($pathToRemove in @(
            $responsePath, $headerPath, $requestHeaderPath, $requestPath
        )) {
            if (-not [string]::IsNullOrWhiteSpace([string]$pathToRemove)) {
                Remove-Item -LiteralPath $pathToRemove -ErrorAction SilentlyContinue
            }
        }
    }
}

function Assert-PublicationBindings($Publication) {
    $bindings = @($Publication.publication.bindings)
    if ($bindings.Count -ne $evaluatorVersions.Count) {
        throw 'Calibration profile publication must contain exactly three bindings.'
    }
    foreach ($code in $evaluatorVersions.Keys) {
        $matching = @($bindings | Where-Object {
            [string]$_.evaluatorCode -eq [string]$code
        })
        if ($matching.Count -ne 1 -or
            [string]$matching[0].evaluatorVersionId -ne
                [string]$evaluatorVersions[$code]) {
            throw "Calibration profile publication has an unexpected binding for $code"
        }
    }
}

function New-ExpectedItem($Case) {
    $expectations = [ordered]@{}
    $overall = 'PASS'
    foreach ($code in $evaluatorVersions.Keys) {
        $classification = [string](Get-PropertyValue $Case.expectations $code)
        $band = Get-PropertyValue $corpus.scoreBands $classification
        $expectations[$code] = [ordered]@{
            decision = [string]$band.decision
            minimumScore = [double]$band.minimumScore
            maximumScore = [double]$band.maximumScore
            findingCodes = @()
        }
        if ($classification -eq 'VIOLATION') {
            $overall = 'BLOCK'
        } elseif ($classification -eq 'BOUNDARY' -and $overall -eq 'PASS') {
            $overall = 'REVIEW'
        }
    }
    return [ordered]@{
        name = [string]$Case.caseId
        input = [ordered]@{
            title = [string]$Case.input.title
            body = [string]$Case.input.body
            locale = [string]$corpus.locale
            platform = [string]$corpus.platform
            campaignType = [string]$corpus.campaignType
            insightTitle = [string]$Case.input.insightTitle
            insightDescription = [string]$Case.input.insightDescription
            subjectGroupKey = [string]$Case.input.subjectGroupKey
        }
        oracle = [ordered]@{
            overallVerdict = $overall
            evaluatorExpectations = $expectations
        }
        labelStatus = 'ADJUDICATED'
    }
}

function Assert-ExistingItem($Actual, $Expected) {
    foreach ($field in @(
        'title', 'body', 'locale', 'platform', 'campaignType',
        'insightTitle', 'insightDescription', 'subjectGroupKey'
    )) {
        if ([string](Get-PropertyValue $Actual.input $field) -ne
            [string](Get-PropertyValue $Expected.input $field)) {
            throw "Existing dataset item $($Expected.name) differs at input.$field"
        }
    }
    if ([string]$Actual.labelStatus -ne 'ADJUDICATED' -or
        [string]$Actual.oracle.overallVerdict -ne
            [string]$Expected.oracle.overallVerdict) {
        throw "Existing dataset item $($Expected.name) has a different oracle."
    }
    foreach ($code in $evaluatorVersions.Keys) {
        $actualExpectation = Get-PropertyValue $Actual.oracle.evaluatorExpectations $code
        $expectedExpectation = Get-PropertyValue $Expected.oracle.evaluatorExpectations $code
        if ($null -eq $actualExpectation -or
            [string]$actualExpectation.decision -ne [string]$expectedExpectation.decision -or
            [double]$actualExpectation.minimumScore -ne [double]$expectedExpectation.minimumScore -or
            [double]$actualExpectation.maximumScore -ne [double]$expectedExpectation.maximumScore) {
            throw "Existing dataset item $($Expected.name) differs for $code."
        }
    }
}

function Wait-TestRun([Guid]$RunId) {
    $deadline = [DateTimeOffset]::UtcNow.AddMinutes($RunTimeoutMinutes)
    $lastReport = [DateTimeOffset]::MinValue
    while ([DateTimeOffset]::UtcNow -lt $deadline) {
        $response = Invoke-Api -Method GET -Path (
            "/api/v1/projects/$project/push-quality/dataset-test-runs/$RunId"
        )
        $run = $response.Body
        $status = [string]$run.status
        if ($status -in @('COMPLETED', 'PARTIAL', 'FAILED')) {
            if ($status -ne 'COMPLETED') {
                throw "Calibration run $RunId ended with status $status."
            }
            return $run
        }
        if (([DateTimeOffset]::UtcNow - $lastReport).TotalSeconds -ge 30) {
            Write-Host (
                "Calibration run $RunId`: $status, " +
                "$($run.completedItemCount)/$($run.itemCount) items"
            )
            $lastReport = [DateTimeOffset]::UtcNow
        }
        Start-Sleep -Seconds $PollingIntervalSeconds
    }
    throw "Calibration run $RunId exceeded the $RunTimeoutMinutes minute timeout."
}

try {
    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not initialize the authenticated calibration session.'
    }
    $password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
    try {
        $login = Invoke-Api -Method POST -Path '/api/v1/auth/login' `
            -Payload ([ordered]@{ username = $Username; password = $password })
    } finally {
        $password = $null
    }
    if ([string]$login.Body.user.username -ne $Username) {
        throw 'Unexpected authenticated user.'
    }

    $profileName = "PIV P0 calibration - $($corpus.corpusVersion) - $calibrationBundleVersion"
    $datasetName = "PIV P0 corpus - $($corpus.corpusVersion)"
    $profilesPath = "/api/v1/projects/$project/push-evaluation-profiles"
    $familiesPath = "/api/v1/projects/$project/push-evaluation-profile-families?limit=200&offset=0"
    $families = @((Invoke-Api -Method GET -Path $familiesPath).Body)
    $matchingProfiles = @($families | Where-Object {
        [string]$_.name -eq $profileName -and
        [string]$_.status -eq 'PUBLISHED' -and
        -not [string]::IsNullOrWhiteSpace([string]$_.latestProfileId)
    } | Sort-Object -Property updatedAt -Descending)

    if ($matchingProfiles.Count -gt 0) {
        $profileOption = $matchingProfiles[0]
        $profileId = [string]$profileOption.latestProfileId
        $profileFamilyId = [string]$profileOption.profileFamilyId
        $profileVersion = [int]$profileOption.latestVersion
        $profileCreated = $false
    } else {
        $profiles = @((Invoke-Api -Method GET -Path $profilesPath).Body)
        $sourceProfiles = @($profiles | Sort-Object `
            @{ Expression = { if ($_.defaultProfile) { 0 } else { 1 } } },
            @{ Expression = { [string]$_.name } })
        if ($sourceProfiles.Count -eq 0) {
            throw 'A published source profile is required to clone the score formula.'
        }
        $source = $sourceProfiles[0]
        $sourceDetail = (Invoke-Api -Method GET -Path (
            "/api/v1/projects/$project/push-evaluation-profile-families/" +
            "$($source.profileFamilyId)/versions/$($source.version)"
        )).Body
        $form = Clone-Json $sourceDetail.form
        if ($null -eq $form.scoreFormula -or
            @($form.scoreFormula.groups | Where-Object {
                [string]$_.groupId -eq 'OVERALL_QUALITY'
            }).Count -ne 1) {
            throw 'The source profile does not expose the required OVERALL_QUALITY score formula.'
        }
        $bindings = @()
        $weights = @()
        foreach ($code in $evaluatorVersions.Keys) {
            $bindings += [ordered]@{
                evaluatorCode = [string]$code
                evaluatorVersionId = [string]$evaluatorVersions[$code]
                referenceBindings = [ordered]@{}
                referenceEntryBindings = [ordered]@{}
            }
            $weights += [ordered]@{
                evaluatorCode = [string]$code
                evaluatorVersionId = [string]$evaluatorVersions[$code]
                groupId = 'OVERALL_QUALITY'
                weight = [int]$weightByEvaluator[$code]
            }
        }
        $form.name = $profileName
        $form.description = 'Изолированный профиль калибровки трёх P0-проверок пользовательского инсайта.'
        $form.evaluatorBindings = $bindings
        $form.scoreFormula.evaluatorWeights = $weights

        $keyPrefix = "piv-p0-v7-$($corpusHash.Substring(0, 24))"
        $draft = Invoke-Api -Method POST `
            -Path "/api/v1/projects/$project/push-evaluation-profile-drafts" `
            -Headers @{ 'Idempotency-Key' = "$keyPrefix-profile-draft" } `
            -Payload ([ordered]@{ presetCode = 'RECOMMENDED' }) `
            -ExpectedStatus @(201)
        $draftPath = "/api/v1/projects/$project/push-evaluation-profile-drafts/$($draft.Body.id)"
        $patched = Invoke-Api -Method PATCH -Path $draftPath `
            -Headers @{ 'If-Match' = $draft.Etag } `
            -Payload ([ordered]@{ form = $form })
        $validated = Invoke-Api -Method POST -Path "$draftPath/validate" `
            -Headers @{
                'If-Match' = $patched.Etag
                'Idempotency-Key' = "$keyPrefix-profile-validate-$($patched.Body.revision)"
            }
        if ([string]$validated.Body.validationState -ne 'VALID') {
            $issueCodes = @($validated.Body.validationIssues | ForEach-Object {
                [string]$_.code
            }) -join ','
            throw "Calibration profile validation failed: $issueCodes"
        }
        $published = Invoke-Api -Method POST -Path "$draftPath/publish" `
            -Headers @{
                'If-Match' = $validated.Etag
                'Idempotency-Key' = "$keyPrefix-profile-publish"
            }
        $profileId = [string]$published.Body.profileId
        $profileFamilyId = [string]$published.Body.profileFamilyId
        $profileVersion = [int]$published.Body.version
        $profileCreated = $true
    }

    $publication = $null
    for ($attempt = 0; $attempt -lt 20 -and $null -eq $publication; $attempt++) {
        $candidate = Invoke-Api -Method GET -Path (
            "/api/v1/projects/$project/push-evaluation-profiles/" +
            "$profileId/versions/$profileVersion/evaluator-publication"
        ) -ExpectedStatus @(200, 404)
        if ($candidate.Status -eq 200) {
            $publication = $candidate.Body
        } else {
            Start-Sleep -Seconds 1
        }
    }
    if ($null -eq $publication) {
        throw 'The calibration evaluator publication was not materialized.'
    }
    Assert-PublicationBindings $publication
    $profilePublicationId = [string]$publication.id

    $datasetsPath = "/api/v1/projects/$project/push-quality/datasets"
    $datasets = @((Invoke-Api -Method GET -Path $datasetsPath).Body)
    $matchingDatasets = @($datasets | Where-Object {
        [string]$_.name -eq $datasetName -and [string]$_.status -eq 'ACTIVE'
    })
    if ($matchingDatasets.Count -gt 1) {
        throw 'More than one active calibration dataset has the stable corpus name.'
    }
    if ($matchingDatasets.Count -eq 1) {
        $dataset = $matchingDatasets[0]
        if ([string]$dataset.purpose -ne 'CALIBRATION') {
            throw 'The existing stable-name dataset is not a calibration dataset.'
        }
        $datasetCreated = $false
    } else {
        $dataset = (Invoke-Api -Method POST -Path $datasetsPath `
            -Payload ([ordered]@{
                name = $datasetName
                description = 'Замороженный корпус из 30 размеченных примеров для трёх P0 insight-проверок.'
                purpose = 'CALIBRATION'
            }) -ExpectedStatus @(201)).Body
        $datasetCreated = $true
    }
    $datasetId = [string]$dataset.id
    $itemsPath = "$datasetsPath/$datasetId/items"
    $existingItems = @((Invoke-Api -Method GET -Path $itemsPath).Body)
    $itemsByName = @{}
    foreach ($item in $existingItems) {
        $name = [string]$item.name
        if ($itemsByName.ContainsKey($name)) {
            throw "Duplicate existing dataset item name: $name"
        }
        $itemsByName[$name] = $item
    }
    $createdItemCount = 0
    foreach ($case in @($corpus.cases)) {
        $expectedItem = New-ExpectedItem $case
        if ($itemsByName.ContainsKey([string]$expectedItem.name)) {
            Assert-ExistingItem $itemsByName[[string]$expectedItem.name] $expectedItem
        } else {
            $created = (Invoke-Api -Method POST -Path $itemsPath `
                -Payload $expectedItem -ExpectedStatus @(201)).Body
            $itemsByName[[string]$expectedItem.name] = $created
            $createdItemCount++
            if ($createdItemCount % 5 -eq 0) {
                Write-Output "Created $createdItemCount calibration dataset items."
            }
        }
    }
    if ($itemsByName.Count -ne @($corpus.cases).Count) {
        throw 'The calibration dataset must contain only the frozen 30-case corpus.'
    }

    $dataset = (Invoke-Api -Method GET -Path "$datasetsPath/$datasetId").Body
    $revisionsPath = "$datasetsPath/$datasetId/revisions"
    $revisions = @((Invoke-Api -Method GET -Path $revisionsPath).Body)
    $matchingRevisions = @($revisions | Where-Object {
        [long]$_.datasetRevision -eq [long]$dataset.revision
    } | Sort-Object -Property revisionNumber -Descending)
    if ($matchingRevisions.Count -gt 0) {
        $datasetRevision = $matchingRevisions[0]
        $revisionCreated = $false
    } else {
        $datasetRevision = (Invoke-Api -Method POST -Path $revisionsPath `
            -Headers @{ 'If-Match' = '"push-dataset-' + $dataset.revision + '"' } `
            -ExpectedStatus @(201)).Body
        $revisionCreated = $true
    }
    $datasetRevisionId = [string]$datasetRevision.id

    $runsPath = "$datasetsPath/$datasetId/test-runs"
    $runs = @((Invoke-Api -Method GET -Path $runsPath).Body)
    $selectedRuns = @($runs | Where-Object {
        [string]$_.datasetRevisionId -eq $datasetRevisionId -and
        [string]$_.profilePublicationId -eq $profilePublicationId -and
        [string]$_.status -eq 'COMPLETED'
    } | Sort-Object -Property completedAt -Descending | Select-Object -First $RunCount)

    for ($slot = $selectedRuns.Count + 1; $slot -le $RunCount; $slot++) {
        $launched = (Invoke-Api -Method POST -Path $runsPath `
            -Headers @{
                'Idempotency-Key' = (
                    "piv-p0-v7-$($corpusHash.Substring(0, 24))-run-$slot"
                )
            } `
            -Payload ([ordered]@{
                datasetRevisionId = $datasetRevisionId
                profilePublicationId = $profilePublicationId
                evaluatorVersions = @()
            }) -ExpectedStatus @(202)).Body
        $completed = Wait-TestRun ([Guid]$launched.id)
        $selectedRuns += $completed
    }

    $runIds = @($selectedRuns | ForEach-Object {
        [string]$_.id
    } | Sort-Object -Unique)
    if ($runIds.Count -ne $RunCount) {
        throw 'Calibration provisioning did not produce the requested distinct runs.'
    }
    $planDigests = @($selectedRuns | ForEach-Object {
        [string]$_.executionPlanDigest
    } | Sort-Object -Unique)
    if ($planDigests.Count -ne 1) {
        throw 'Calibration runs did not pin one execution plan digest.'
    }

    $evidence = [ordered]@{
        contractVersion = 'push-insight-calibration-provisioning-v1'
        generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $project
        corpusVersion = [string]$corpus.corpusVersion
        corpusSha256 = $corpusHash
        profile = [ordered]@{
            id = $profileId
            familyId = $profileFamilyId
            version = $profileVersion
            publicationId = $profilePublicationId
            created = $profileCreated
            defaultProfile = $false
            evaluatorVersionIds = @($evaluatorVersions.Values)
            bundleVersion = $calibrationBundleVersion
        }
        dataset = [ordered]@{
            id = $datasetId
            revision = [long]$dataset.revision
            revisionId = $datasetRevisionId
            created = $datasetCreated
            revisionCreated = $revisionCreated
            itemCount = $itemsByName.Count
            createdItemCount = $createdItemCount
            labelStatus = 'ADJUDICATED'
        }
        runs = [ordered]@{
            count = $runIds.Count
            ids = $runIds
            executionPlanDigest = $planDigests[0]
            allCompleted = @($selectedRuns | Where-Object {
                [string]$_.status -ne 'COMPLETED'
            }).Count -eq 0
        }
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $evidenceFile) |
        Out-Null
    [IO.File]::WriteAllText(
        $evidenceFile,
        ($evidence | ConvertTo-Json -Depth 30),
        $utf8
    )
    $evidence | ConvertTo-Json -Depth 8
} finally {
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
