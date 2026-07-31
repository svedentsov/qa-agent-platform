[CmdletBinding()]
param(
    [string]$OllamaContainer = "rag-ollama",
    [string]$TemporaryEgressNetwork = "bridge",
    [int]$HealthTimeoutSeconds = 180
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$composeFile = Join-Path $repoRoot "docker-compose.yml"

function Invoke-Docker {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "docker $($Arguments -join ' ') failed with exit code $LASTEXITCODE"
    }
}

function Invoke-Compose {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    Invoke-Docker -Arguments (@(
        "compose",
        "--project-directory",
        $repoRoot,
        "--file",
        $composeFile
    ) + $Arguments)
}

function Test-NetworkAttached {
    $networks = (& docker inspect `
        $OllamaContainer `
        --format "{{range `$name,`$network := .NetworkSettings.Networks}}{{`$name}} {{end}}" 2>$null).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to inspect networks for '$OllamaContainer'."
    }
    return ($networks -split "\s+") -contains $TemporaryEgressNetwork
}

function Wait-OllamaApi {
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds($HealthTimeoutSeconds)
    do {
        $running = (& docker inspect `
            --format "{{.State.Running}}" `
            $OllamaContainer 2>$null).Trim()
        if ($LASTEXITCODE -eq 0 -and $running -eq "true") {
            & docker exec $OllamaContainer ollama list *> $null
            if ($LASTEXITCODE -eq 0) {
                return
            }
        }
        if ([DateTimeOffset]::UtcNow -ge $deadline) {
            throw "Ollama API did not become ready within $HealthTimeoutSeconds seconds."
        }
        Start-Sleep -Seconds 2
    } while ($true)
}

function Wait-OllamaHealthy {
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds($HealthTimeoutSeconds)
    do {
        $health = (& docker inspect `
            --format "{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}" `
            $OllamaContainer 2>$null).Trim()
        if ($LASTEXITCODE -eq 0 -and $health -eq "healthy") {
            return
        }
        if ([DateTimeOffset]::UtcNow -ge $deadline) {
            throw "Ollama model digest healthcheck did not pass within $HealthTimeoutSeconds seconds."
        }
        Start-Sleep -Seconds 2
    } while ($true)
}

Invoke-Compose -Arguments @("up", "-d", "ollama")
Wait-OllamaApi

$egressIsInternal = (& docker network inspect `
    $TemporaryEgressNetwork `
    --format "{{.Internal}}").Trim()
if ($LASTEXITCODE -ne 0) {
    throw "Unable to inspect Docker network '$TemporaryEgressNetwork'."
}
if ($egressIsInternal -ne "false") {
    throw "Docker network '$TemporaryEgressNetwork' is internal and cannot provide model-registry egress."
}

$primaryFailure = $null
try {
    if (-not (Test-NetworkAttached)) {
        Invoke-Docker -Arguments @(
            "network",
            "connect",
            $TemporaryEgressNetwork,
            $OllamaContainer
        )
    }

    Invoke-Compose -Arguments @(
        "--profile",
        "bootstrap",
        "build",
        "ollama-init"
    )
    Invoke-Compose -Arguments @(
        "--profile",
        "bootstrap",
        "run",
        "--rm",
        "--no-deps",
        "ollama-init"
    )
    Invoke-Docker -Arguments @("exec", $OllamaContainer, "ollama", "list")
}
catch {
    $primaryFailure = $_
}

$cleanupFailure = $null
try {
    if (Test-NetworkAttached) {
        Invoke-Docker -Arguments @(
            "network",
            "disconnect",
            "--force",
            $TemporaryEgressNetwork,
            $OllamaContainer
        )
    }
}
catch {
    $cleanupFailure = $_
}

if ($null -ne $primaryFailure) {
    if ($null -ne $cleanupFailure) {
        throw "Ollama bootstrap failed and temporary egress cleanup also failed. Bootstrap: $($primaryFailure.Exception.Message) Cleanup: $($cleanupFailure.Exception.Message)"
    }
    throw $primaryFailure
}
if ($null -ne $cleanupFailure) {
    throw $cleanupFailure
}

Wait-OllamaHealthy
Write-Host "Ollama models match the pinned digests; temporary egress is disconnected."
