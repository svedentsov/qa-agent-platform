[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$BundlePath = '',
    [string]$EvidencePath = '',
    [switch]$Publish
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot `
        '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($BundlePath)) {
    $BundlePath = Join-Path $PSScriptRoot `
        'pcqg-e13-reference-bundle.json'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot `
        '.codex-tmp\pcqg-e13\reference-publication.json'
}

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$publicationRevision = 'utf8-v2'
$temporaryRoot = Join-Path $repoRoot '.codex-tmp\pcqg-e13\http'
$cookieJar = Join-Path $temporaryRoot 'cookies.txt'
$temporaryFiles = New-Object System.Collections.Generic.List[string]
$expectedEditors = @{
    LEGAL_REFERENCE = 'TWO_COLUMN_TABLE'
    PRODUCT_CATALOG = 'TWO_COLUMN_TABLE'
    BRAND_DICTIONARY = 'TWO_COLUMN_TABLE'
    EDITORIAL_LEXICON = 'CHIPS'
    EXCEPTIONS = 'CHIPS'
}
New-Item -ItemType Directory -Force -Path $temporaryRoot | Out-Null
Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue

function New-TemporaryFile([string]$Suffix) {
    $path = Join-Path $temporaryRoot (
        [Guid]::NewGuid().ToString('N') + $Suffix
    )
    $temporaryFiles.Add($path)
    return $path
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

function Get-ResponseEtag([string]$HeaderPath) {
    $raw = [IO.File]::ReadAllText($HeaderPath, [Text.Encoding]::UTF8)
    $matches = [regex]::Matches($raw, '(?im)^ETag:\s*(.+?)\s*$')
    if ($matches.Count -eq 0) {
        return $null
    }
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

    $responsePath = New-TemporaryFile '.response.json'
    $headerPath = New-TemporaryFile '.response.headers'
    $requestHeaderPath = New-TemporaryFile '.request.headers'
    $requestHeaderLines = New-Object System.Collections.Generic.List[string]
    $requestHeaderLines.Add('Accept: application/json')
    $arguments = @(
        '--silent', '--show-error',
        '--output', $responsePath,
        '--dump-header', $headerPath,
        '--write-out', '%{http_code}',
        '--cookie', $cookieJar,
        '--cookie-jar', $cookieJar,
        '--request', $Method.ToUpperInvariant()
    )
    if ($Method.ToUpperInvariant() -notin @('GET', 'HEAD')) {
        $requestHeaderLines.Add('X-XSRF-TOKEN: ' + (Read-CsrfToken))
    }
    if ($PSBoundParameters.ContainsKey('Payload')) {
        $requestPath = New-TemporaryFile '.request.json'
        $json = $Payload | ConvertTo-Json -Depth 30 -Compress
        [IO.File]::WriteAllText($requestPath, $json, $utf8NoBom)
        $requestHeaderLines.Add('Content-Type: application/json')
        $arguments += @('--data-binary', ('@' + $requestPath.Replace('\', '/')))
    }
    foreach ($header in $Headers.GetEnumerator()) {
        $requestHeaderLines.Add($header.Key + ': ' + $header.Value)
    }
    [IO.File]::WriteAllLines(
        $requestHeaderPath,
        $requestHeaderLines,
        $utf8NoBom
    )
    $arguments += @('--header', ('@' + $requestHeaderPath.Replace('\', '/')))
    $statusText = & curl.exe @arguments ($BaseUrl.TrimEnd('/') + $Path)
    if ($LASTEXITCODE -ne 0) {
        throw "curl failed for $Method $Path"
    }
    $status = [int]$statusText
    $rawBody = [IO.File]::ReadAllText(
        $responsePath,
        [Text.Encoding]::UTF8
    )
    if ($status -notin $ExpectedStatus) {
        throw "Unexpected HTTP $status for $Method $Path`: $rawBody"
    }
    $body = if ([string]::IsNullOrWhiteSpace($rawBody)) {
        $null
    } else {
        $rawBody | ConvertFrom-Json
    }
    return [pscustomobject]@{
        Status = $status
        Etag = Get-ResponseEtag $headerPath
        Body = $body
    }
}

function Get-ComparableEntries($Entries) {
    return @($Entries | ForEach-Object {
        [ordered]@{
            entryId = [string]$_.entryId
            term = [string]$_.term
            value = if ($null -eq $_.value) { $null } else {
                [string]$_.value
            }
            note = if ($null -eq $_.note) { $null } else {
                [string]$_.note
            }
        }
    }) | ConvertTo-Json -Depth 5 -Compress
}

try {
    $bundle = [IO.File]::ReadAllText(
        (Resolve-Path -LiteralPath $BundlePath),
        [Text.Encoding]::UTF8
    ) | ConvertFrom-Json
    $bundleDigest = (Get-FileHash -LiteralPath $BundlePath -Algorithm SHA256).
        Hash.ToLowerInvariant().Substring(0, 16)
    if ([string]$bundle.contractVersion -ne
        'pcqg-e13-reference-bundle-v1') {
        throw 'Unexpected E13 reference bundle contract.'
    }
    $bundles = @($bundle.bundles)
    if (($bundles.Count -ne 5) -or
        (@($bundles.type | Sort-Object -Unique).Count -ne 5)) {
        throw 'E13 reference bundle must contain five unique types.'
    }
    foreach ($item in $bundles) {
        if (@($item.entries).Count -lt 1) {
            throw "Reference type $($item.type) has no entries."
        }
        $ids = @($item.entries.entryId | Sort-Object -Unique)
        $terms = @($item.entries.term | ForEach-Object {
            ([string]$_).ToLowerInvariant()
        } | Sort-Object -Unique)
        if (($ids.Count -ne @($item.entries).Count) -or
            ($terms.Count -ne @($item.entries).Count)) {
            throw "Reference type $($item.type) has duplicate entries."
        }
    }

    if (-not $Publish) {
        [pscustomobject]@{
            contractVersion = [string]$bundle.contractVersion
            projectId = [string]$bundle.projectId
            types = $bundles.Count
            entries = [int](($bundles | ForEach-Object {
                @($_.entries).Count
            } | Measure-Object -Sum).Sum)
            mode = 'VALIDATION_ONLY'
        } | ConvertTo-Json -Depth 5
        exit 0
    }

    if (-not (Test-Path -LiteralPath $PasswordFile)) {
        throw "Password file does not exist: $PasswordFile"
    }
    $password = [IO.File]::ReadAllText(
        (Resolve-Path -LiteralPath $PasswordFile)
    )
    try {
        $null = & curl.exe --silent --show-error --output NUL `
            --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
        if ($LASTEXITCODE -ne 0) {
            throw 'Could not initialize the authenticated session.'
        }
        $login = Invoke-Api -Method POST -Path '/api/v1/auth/login' `
            -Payload ([ordered]@{
                username = $Username
                password = $password
            })
    } finally {
        $password = $null
    }
    if ([string]$login.Body.user.username -ne $Username) {
        throw 'Unexpected authenticated user.'
    }

    $projectId = [string]$bundle.projectId
    $stateResponse = Invoke-Api -Method GET -Path (
        "/api/v1/projects/$projectId/push-project-dictionaries"
    )
    $states = @($stateResponse.Body)
    foreach ($item in $bundles) {
        $type = [string]$item.type
        $state = @($states | Where-Object { [string]$_.type -eq $type })
        if ($state.Count -ne 1) {
            throw "Dictionary state is not unique for $type."
        }
        $actualEditor = [string]$state[0].editor
        $expectedEditor = [string]$expectedEditors[$type]
        if ($actualEditor -ne $expectedEditor) {
            throw (
                "Dictionary editor contract mismatch for $type`: " +
                "expected $expectedEditor, actual $actualEditor. " +
                'Rebuild the local application before publication.'
            )
        }
    }
    $result = New-Object System.Collections.Generic.List[object]
    foreach ($item in $bundles) {
        $type = [string]$item.type
        $state = @($states | Where-Object { [string]$_.type -eq $type })
        if ($state.Count -ne 1) {
            throw "Dictionary state is not unique for $type."
        }
        $state = $state[0]
        if (($null -ne $state.draft) -and
            ([string]$state.draft.status -eq 'DRAFT')) {
            throw "Existing user draft blocks E13 publication for $type."
        }
        $expected = Get-ComparableEntries $item.entries
        if (($null -ne $state.latestPublished) -and
            ((Get-ComparableEntries $state.latestPublished.entries) -eq
                $expected)) {
            $result.Add([ordered]@{
                type = $type
                versionId = [string]$state.latestPublished.id
                version = [int]$state.latestPublished.version
                contentDigest = [string]$state.latestPublished.contentDigest
                reused = $true
                sourceClauseIds = @($item.sourceClauseIds)
            })
            continue
        }
        $created = Invoke-Api -Method POST -Path (
            "/api/v1/projects/$projectId/" +
            'push-project-dictionary-drafts'
        ) -Payload ([ordered]@{
            type = $type
            baseVersionId = if ($null -eq $state.latestPublished) {
                $null
            } else {
                [string]$state.latestPublished.id
            }
            entries = @($item.entries)
        }) -Headers @{
            'Idempotency-Key' = 'pcqg-e13-reference-create-' +
                $type.ToLowerInvariant() + '-' + $bundleDigest + '-' +
                $publicationRevision
        } -ExpectedStatus @(201)
        $etag = if ($created.Etag) {
            $created.Etag
        } else {
            '"push-project-dictionary-draft-' +
                [string]$created.Body.revision + '"'
        }
        $published = Invoke-Api -Method POST -Path (
            "/api/v1/projects/$projectId/" +
            "push-project-dictionary-drafts/$($created.Body.id)/publish"
        ) -Headers @{
            'If-Match' = $etag
            'Idempotency-Key' = 'pcqg-e13-reference-publish-' +
                $type.ToLowerInvariant() + '-' + $bundleDigest + '-' +
                $publicationRevision
        } -ExpectedStatus @(201)
        if ((Get-ComparableEntries $published.Body.entries) -ne $expected) {
            throw "Published entries do not match E13 bundle for $type."
        }
        $result.Add([ordered]@{
            type = $type
            versionId = [string]$published.Body.id
            version = [int]$published.Body.version
            contentDigest = [string]$published.Body.contentDigest
            reused = $false
            sourceClauseIds = @($item.sourceClauseIds)
        })
    }

    $evidence = [ordered]@{
        contractVersion = [string]$bundle.contractVersion
        projectId = $projectId
        sourceDigests = @($bundle.sourceDigests)
        publishedAt = (Get-Date).ToString('o')
        references = $result.ToArray()
    }
    $evidenceDirectory = Split-Path -Parent $EvidencePath
    New-Item -ItemType Directory -Force -Path $evidenceDirectory |
        Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($evidence | ConvertTo-Json -Depth 10),
        $utf8NoBom
    )
    $evidence | ConvertTo-Json -Depth 10
} finally {
    foreach ($path in $temporaryFiles) {
        Remove-Item -LiteralPath $path -ErrorAction SilentlyContinue
    }
}
