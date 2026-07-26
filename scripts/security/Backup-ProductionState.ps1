[CmdletBinding()]
param(
    [string]$BackupRoot = (Join-Path $env:USERPROFILE '.qa-agent-platform-backup\state'),
    [string]$ProjectName = 'qa-agent-platform'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.Security

$alpineImage = 'alpine:3.22.2@sha256:4bcff63911fcb4448bd4fdacec207030997caf25e9bea4045fa6c8c44de311d1'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$secretRoot = Join-Path $repoRoot '.secrets'
$backupId = (Get-Date).ToUniversalTime().ToString('yyyyMMddTHHmmssZ')
$backupDirectory = Join-Path ([IO.Path]::GetFullPath($BackupRoot)) $backupId
$databaseDirectory = Join-Path $backupDirectory 'database'
$volumeDirectory = Join-Path $backupDirectory 'volumes'
$secretDirectory = Join-Path $backupDirectory 'secrets-dpapi-current-user'
$artifacts = [Collections.Generic.List[object]]::new()
$volumeRecords = [Collections.Generic.List[object]]::new()
$stoppedContainers = [Collections.Generic.List[string]]::new()
$entropy = [Text.Encoding]::UTF8.GetBytes('qa-agent-platform-secrets-v1')

function Invoke-Docker {
    param([Parameter(Mandatory)][string[]]$Arguments)
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Docker command failed with exit code $LASTEXITCODE."
    }
}

function Get-BackupRelativePath {
    param([Parameter(Mandatory)][string]$Path)
    $base = [IO.Path]::GetFullPath($backupDirectory).TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    $full = [IO.Path]::GetFullPath($Path)
    if (-not $full.StartsWith($base, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Backup artifact escaped the backup directory.'
    }
    return $full.Substring($base.Length).Replace('\', '/')
}

function Add-Artifact {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][string]$Type
    )
    $relative = Get-BackupRelativePath -Path $Path
    $artifacts.Add([pscustomobject]@{
        path = $relative
        type = $Type
        sha256 = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
        bytes = (Get-Item -LiteralPath $Path).Length
    })
}

function Stop-ContainerForSnapshot {
    param([Parameter(Mandatory)][string]$Name)
    $running = (& docker inspect --format '{{.State.Running}}' $Name 2>$null)
    if ($LASTEXITCODE -eq 0 -and "$running".Trim() -eq 'true') {
        Invoke-Docker @('stop', '--timeout', '45', $Name)
        $stoppedContainers.Add($Name)
    }
}

function Backup-Volume {
    param([Parameter(Mandatory)][string]$VolumeName)
    $safeName = $VolumeName -replace '[^A-Za-z0-9_.-]', '_'
    $archivePath = Join-Path $volumeDirectory "$safeName.tar.gz"
    $checksumPath = Join-Path $volumeDirectory "$safeName.sha256"
    $dockerBackupPath = $volumeDirectory.Replace('\', '/')

    Invoke-Docker @(
        'run', '--rm',
        '-v', "${VolumeName}:/data:ro",
        '-v', "${dockerBackupPath}:/backup",
        $alpineImage,
        'sh', '-ec',
        "cd /data && find . -type f -exec sha256sum '{}' + | sort > /backup/$safeName.sha256 && tar -czf /backup/$safeName.tar.gz ."
    )

    Add-Artifact -Path $archivePath -Type 'docker-volume-archive'
    Add-Artifact -Path $checksumPath -Type 'docker-volume-checksums'
    $volumeRecords.Add([pscustomobject]@{
        sourceVolume = $VolumeName
        archive = Get-BackupRelativePath -Path $archivePath
        checksums = Get-BackupRelativePath -Path $checksumPath
    })
}

New-Item -ItemType Directory -Force -Path $databaseDirectory, $volumeDirectory, $secretDirectory | Out-Null

$containerDump = "/tmp/qa-security-backup-$backupId.dump"
$databaseDump = Join-Path $databaseDirectory 'ragdb.dump'
try {
    Invoke-Docker @(
        'exec', 'rag-postgres',
        'pg_dump', '-U', 'user', '-d', 'ragdb',
        '--format=custom', '--compress=9', '--no-owner', '--no-acl',
        '--file', $containerDump
    )
    Invoke-Docker @('cp', "rag-postgres:${containerDump}", $databaseDump)
}
finally {
    & docker exec rag-postgres rm -f $containerDump 2>$null
}
Add-Artifact -Path $databaseDump -Type 'postgresql-custom-dump'

try {
    Stop-ContainerForSnapshot -Name 'rag-app'
    Stop-ContainerForSnapshot -Name 'rag-neo4j'

    Backup-Volume -VolumeName "${ProjectName}_app-data"
    Backup-Volume -VolumeName "${ProjectName}_neo4j-data"
    Backup-Volume -VolumeName "${ProjectName}_caddy-data"
}
finally {
    [object[]]$containersToRestart = $stoppedContainers.ToArray()
    [Array]::Reverse($containersToRestart)
    foreach ($container in $containersToRestart) {
        Invoke-Docker @('start', $container)
    }
}

$secretFiles = Get-ChildItem -LiteralPath $secretRoot -File |
    Where-Object { $_.Name -notlike '*.dpapi' } |
    Sort-Object Name
foreach ($secretFile in $secretFiles) {
    [byte[]]$plain = [IO.File]::ReadAllBytes($secretFile.FullName)
    try {
        [byte[]]$protected = [Security.Cryptography.ProtectedData]::Protect(
            $plain,
            $entropy,
            [Security.Cryptography.DataProtectionScope]::CurrentUser
        )
        $protectedPath = Join-Path $secretDirectory "$($secretFile.Name).dpapi"
        [IO.File]::WriteAllText(
            $protectedPath,
            [Convert]::ToBase64String($protected),
            [Text.UTF8Encoding]::new($false)
        )
        Add-Artifact -Path $protectedPath -Type 'dpapi-current-user-secret'
        [Array]::Clear($protected, 0, $protected.Length)
    }
    finally {
        [Array]::Clear($plain, 0, $plain.Length)
    }
}

$manifest = [ordered]@{
    schemaVersion = 1
    backupId = $backupId
    createdAtUtc = (Get-Date).ToUniversalTime().ToString('o')
    project = $ProjectName
    consistency = [ordered]@{
        postgresql = 'logical custom-format dump'
        appVolume = 'application stopped during snapshot'
        neo4jVolume = 'database container stopped during snapshot'
        caddyVolume = 'legacy Docker edge state; host Caddy obtains certificates independently'
        ollamaVolume = 'excluded: model weights are reproducible cache, not application source data'
        encryptionKey = 'DPAPI CurrentUser; stored separately from the database dump'
    }
    artifacts = $artifacts
    volumes = $volumeRecords
}
$manifestPath = Join-Path $backupDirectory 'manifest.json'
[IO.File]::WriteAllText(
    $manifestPath,
    ($manifest | ConvertTo-Json -Depth 8),
    [Text.UTF8Encoding]::new($false)
)

if ($env:OS -eq 'Windows_NT') {
    & icacls.exe $backupDirectory /inheritance:r /grant:r `
        "${env:USERNAME}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' /Q | Out-Null
    if ($LASTEXITCODE -eq 0) {
        & icacls.exe (Join-Path $backupDirectory '*') /inheritance:r /grant:r `
            "${env:USERNAME}:F" 'SYSTEM:F' /T /Q | Out-Null
    }
    if ($LASTEXITCODE -ne 0) {
        throw 'Unable to restrict backup ACLs.'
    }
}

[pscustomobject]@{
    BackupId = $backupId
    Directory = $backupDirectory
    ArtifactCount = $artifacts.Count
    VolumeCount = $volumeRecords.Count
    SecretsProtectedWithDpapi = $secretFiles.Count
}
