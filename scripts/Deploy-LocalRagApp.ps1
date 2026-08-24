[CmdletBinding()]
param(
    [switch]$SkipFrontendBuild,
    [switch]$SkipBuild,
    [switch]$EvaluatorQualityReadOnly,
    [string]$CandidateJar,
    [ValidateRange(30, 900)]
    [int]$HealthTimeoutSeconds = 240
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repoRoot 'docker-compose.yml'
$localComposeFile = Join-Path $repoRoot 'docker-compose.local-backend.yml'
$evaluatorQualityReadOnlyComposeFile = Join-Path $repoRoot `
    'docker-compose.evaluator-quality-readonly.yml'
$runtimeRoot = Join-Path $repoRoot '.local-runtime\rag-app'
$stableJar = Join-Path $runtimeRoot 'app.jar'
$previousJar = Join-Path $runtimeRoot 'app.jar.previous'
$mutex = [System.Threading.Mutex]::new(
        $false,
        'Local\qa-agent-platform-rag-app-deploy')
$lockTaken = $false
$isolatedBuildRoot = $null
$stagedJar = $null
$composeFileArguments = @('-f', $composeFile, '-f', $localComposeFile)
$expectedEvaluatorQualityReadOnlyEnvironment = [ordered]@{
    APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED = 'false'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED = 'false'
    APP_PUSHQUALITY_SHARED_CONFIGURABLE_EVALUATOR_CALLS_ENABLED = 'false'
}

if ($EvaluatorQualityReadOnly) {
    if (-not (Test-Path -LiteralPath $evaluatorQualityReadOnlyComposeFile `
            -PathType Leaf)) {
        throw "Evaluator-quality read-only compose overlay does not exist: " +
                $evaluatorQualityReadOnlyComposeFile
    }
    $composeFileArguments += @('-f', $evaluatorQualityReadOnlyComposeFile)
}

function Invoke-Compose {
    param([Parameter(Mandatory = $true)][string[]]$ComposeArguments)

    & docker compose @composeFileArguments @ComposeArguments
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose failed with exit code $LASTEXITCODE."
    }
}

function Assert-EvaluatorQualityReadOnlyRuntime {
    if (-not $EvaluatorQualityReadOnly) {
        return
    }

    $environmentOutput = & docker inspect `
        --format '{{range .Config.Env}}{{println .}}{{end}}' rag-app 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot inspect rag-app environment.'
    }

    $actualEnvironment = @{}
    foreach ($line in $environmentOutput) {
        $separator = $line.IndexOf('=')
        if ($separator -gt 0) {
            $name = $line.Substring(0, $separator)
            $value = $line.Substring($separator + 1)
            $actualEnvironment[$name] = $value
        }
    }

    foreach ($setting in $expectedEvaluatorQualityReadOnlyEnvironment.GetEnumerator()) {
        $actualValue = $actualEnvironment[$setting.Key]
        if ($actualValue -cne $setting.Value) {
            throw "rag-app evaluator-quality read-only flag mismatch: " +
                    "$($setting.Key) expected $($setting.Value), got " +
                    "$(if ($null -eq $actualValue) { '<missing>' } else { $actualValue })."
        }
    }
}

function Assert-BootJar {
    param([Parameter(Mandatory = $true)][string]$JarPath)

    if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) {
        throw "Candidate JAR does not exist: $JarPath"
    }

    $requiredEntries = @(
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/domain/PushEvaluatorPromptContracts$DeterministicEvaluatorAlgorithm.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushEvaluationWorkRepository.class',
        'BOOT-INF/classes/db/migration/V687__Add_emoji_placement_and_retire_question_mark.sql',
        'BOOT-INF/classes/db/migration/V713__Harden_government_grounding_and_retry.sql',
        'BOOT-INF/classes/db/migration/V714__Normalize_government_source_trace.sql'
    )
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        foreach ($entry in $requiredEntries) {
            if ($null -eq $archive.GetEntry($entry)) {
                throw "Candidate JAR is missing required entry: $entry"
            }
        }

        $algorithmEntry = $archive.GetEntry($requiredEntries[0])
        $algorithmStream = $algorithmEntry.Open()
        $algorithmBuffer = [System.IO.MemoryStream]::new()
        try {
            $algorithmStream.CopyTo($algorithmBuffer)
            $algorithmContract = [System.Text.Encoding]::UTF8.GetString(
                    $algorithmBuffer.ToArray())
        } finally {
            $algorithmBuffer.Dispose()
            $algorithmStream.Dispose()
        }
        if (-not $algorithmContract.Contains('EMOJI_PLACEMENT')) {
            throw 'Candidate JAR contains V687 but not EMOJI_PLACEMENT runtime support.'
        }
    } finally {
        $archive.Dispose()
    }
}

function Wait-RagAppHealthy {
    $deadline = [DateTime]::UtcNow.AddSeconds($HealthTimeoutSeconds)
    do {
        $stateOutput = (& docker inspect `
                --format '{{.State.Status}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' `
                rag-app 2>$null | Out-String).Trim()
        $stateParts = $stateOutput.Split('|', 2)
        $containerState = if ($stateParts.Count -gt 0) {
            $stateParts[0]
        } else {
            ''
        }
        $health = if ($stateParts.Count -gt 1) {
            $stateParts[1]
        } else {
            $containerState
        }
        if ($LASTEXITCODE -eq 0 -and
                $containerState -eq 'running' -and
                $health -eq 'healthy') {
            return
        }
        if ($containerState -in @('dead', 'exited')) {
            throw "rag-app entered terminal container state: $containerState"
        }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)

    throw "rag-app did not become healthy within $HealthTimeoutSeconds seconds."
}

function Assert-LiveJar {
    param([Parameter(Mandatory = $true)][string]$ExpectedHash)

    $mountsJson = (& docker inspect --format '{{json .Mounts}}' rag-app |
            Out-String).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot inspect rag-app mounts.'
    }
    $mounts = $mountsJson | ConvertFrom-Json
    $jarMount = $null
    foreach ($mount in $mounts) {
        if ($mount.Destination -eq '/app/app.jar') {
            $jarMount = $mount
            break
        }
    }
    $mountSource = if ($null -eq $jarMount) {
        ''
    } else {
        ([string]$jarMount.Source).Replace('\', '/').ToLowerInvariant()
    }
    if (
            -not $mountSource.EndsWith('/.local-runtime/rag-app/app.jar')) {
        throw "rag-app is not using the stable local JAR mount: $mountSource"
    }

    $containerHashOutput = (& docker exec rag-app sha256sum /app/app.jar 2>$null |
            Out-String).Trim()
    if ($LASTEXITCODE -eq 0 -and $containerHashOutput) {
        $containerHash = ($containerHashOutput -split '\s+')[0].ToUpperInvariant()
        if ($containerHash -ne $ExpectedHash.ToUpperInvariant()) {
            throw "Live JAR hash mismatch: expected $ExpectedHash, got $containerHash."
        }
    }
}

try {
    try {
        $lockTaken = $mutex.WaitOne([TimeSpan]::FromMinutes(15))
    } catch [System.Threading.AbandonedMutexException] {
        $lockTaken = $true
    }
    if (-not $lockTaken) {
        throw 'Timed out waiting for another rag-app deployment to finish.'
    }

    New-Item -ItemType Directory -Path $runtimeRoot -Force | Out-Null

    if (-not [string]::IsNullOrWhiteSpace($CandidateJar)) {
        $candidate = (Resolve-Path -LiteralPath $CandidateJar).Path
    } elseif ($SkipBuild) {
        $candidate = Join-Path $repoRoot 'build\libs\app.jar'
    } else {
        $buildId = [Guid]::NewGuid().ToString('N')
        $isolatedBuildRoot = Join-Path $repoRoot ".local-runtime\builds\$buildId"
        $gradleArguments = @(
            'bootJar',
            '--rerun-tasks',
            '--no-daemon',
            '--max-workers=1',
            "-PqaLocalDeployBuildDir=$isolatedBuildRoot"
        )
        if ($SkipFrontendBuild) {
            $gradleArguments += '-PskipFrontendBuild=true'
        }
        Push-Location $repoRoot
        try {
            & .\gradlew.bat @gradleArguments
            if ($LASTEXITCODE -ne 0) {
                throw "Gradle bootJar failed with exit code $LASTEXITCODE."
            }
        } finally {
            Pop-Location
        }
        $candidate = Join-Path $isolatedBuildRoot 'libs\app.jar'
    }

    Assert-BootJar -JarPath $candidate
    $stagedJar = Join-Path $runtimeRoot (
        'app.jar.next-' + [Guid]::NewGuid().ToString('N'))
    Copy-Item -LiteralPath $candidate -Destination $stagedJar
    Assert-BootJar -JarPath $stagedJar
    $expectedHash = (Get-FileHash -LiteralPath $stagedJar -Algorithm SHA256).Hash

    if (Test-Path -LiteralPath $stableJar -PathType Leaf) {
        Copy-Item -LiteralPath $stableJar -Destination $previousJar -Force
    }

    try {
        Invoke-Compose -ComposeArguments @('config', '--quiet')
        Invoke-Compose -ComposeArguments @('stop', 'rag-app')
        # Docker Desktop can retain the old inode when a bind-mounted file is
        # replaced with an atomic rename. The container is already stopped, so
        # publishing in place is race-free and guarantees a fresh bind mount.
        Copy-Item -LiteralPath $stagedJar -Destination $stableJar -Force
        Remove-Item -LiteralPath $stagedJar -Force
        $stagedJar = $null
        Invoke-Compose -ComposeArguments @(
            'up', '-d', '--no-deps', '--force-recreate', 'rag-app')
        Wait-RagAppHealthy
        Assert-LiveJar -ExpectedHash $expectedHash
        Assert-EvaluatorQualityReadOnlyRuntime
    } catch {
        $deploymentError = $_
        if (Test-Path -LiteralPath $previousJar -PathType Leaf) {
            Invoke-Compose -ComposeArguments @('stop', 'rag-app')
            Copy-Item -LiteralPath $previousJar -Destination $stableJar -Force
            Invoke-Compose -ComposeArguments @(
                'up', '-d', '--no-deps', '--force-recreate', 'rag-app')
            Wait-RagAppHealthy
            Assert-EvaluatorQualityReadOnlyRuntime
        }
        throw $deploymentError
    }

    Write-Output "rag-app deployed and healthy. SHA-256: $expectedHash"
} finally {
    if ($null -ne $stagedJar -and (Test-Path -LiteralPath $stagedJar)) {
        Remove-Item -LiteralPath $stagedJar -Force -ErrorAction SilentlyContinue
    }
    if ($null -ne $isolatedBuildRoot -and
            (Test-Path -LiteralPath $isolatedBuildRoot)) {
        Remove-Item -LiteralPath $isolatedBuildRoot -Recurse -Force `
            -ErrorAction SilentlyContinue
    }
    if ($lockTaken) {
        $mutex.ReleaseMutex()
    }
    $mutex.Dispose()
}
