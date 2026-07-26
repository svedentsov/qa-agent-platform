[CmdletBinding()]
param(
    [string]$BackupRoot = (Join-Path $env:USERPROFILE '.qa-agent-platform-backup\state'),
    [string]$BackupId
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.Security

$postgresImage = 'pgvector/pgvector:pg16@sha256:1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb'
$alpineImage = 'alpine:3.22.2@sha256:4bcff63911fcb4448bd4fdacec207030997caf25e9bea4045fa6c8c44de311d1'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$secretRoot = Join-Path $repoRoot '.secrets'
$resolvedRoot = [IO.Path]::GetFullPath($BackupRoot)
$entropy = [Text.Encoding]::UTF8.GetBytes('qa-agent-platform-secrets-v1')
$suffix = [Guid]::NewGuid().ToString('N').Substring(0, 12)
$databaseContainer = "qa_restore_db_$suffix"
$databaseVolume = "qa_restore_db_$suffix"
$temporaryVolumes = [Collections.Generic.List[string]]::new()

function Invoke-Docker {
    param([Parameter(Mandatory)][string[]]$Arguments)
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Docker command failed with exit code $LASTEXITCODE."
    }
}

function Get-Sha256Bytes {
    param([Parameter(Mandatory)][byte[]]$Value)
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try {
        return $algorithm.ComputeHash($Value)
    }
    finally {
        $algorithm.Dispose()
    }
}

function Test-FixedTimeEqual {
    param(
        [Parameter(Mandatory)][byte[]]$Left,
        [Parameter(Mandatory)][byte[]]$Right
    )
    if ($Left.Length -ne $Right.Length) {
        return $false
    }
    $difference = 0
    for ($index = 0; $index -lt $Left.Length; $index++) {
        $difference = $difference -bor ($Left[$index] -bxor $Right[$index])
    }
    return $difference -eq 0
}

if ($BackupId) {
    $backupDirectory = Join-Path $resolvedRoot $BackupId
}
else {
    $latest = Get-ChildItem -LiteralPath $resolvedRoot -Directory |
        Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'manifest.json') } |
        Sort-Object Name -Descending |
        Select-Object -First 1
    if (-not $latest) {
        throw 'No backup manifest was found.'
    }
    $backupDirectory = $latest.FullName
}

$manifestPath = Join-Path $backupDirectory 'manifest.json'
if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw 'Backup manifest is missing.'
}
$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding utf8 | ConvertFrom-Json
if ($manifest.schemaVersion -ne 1) {
    throw 'Unsupported backup manifest schema.'
}

foreach ($artifact in $manifest.artifacts) {
    $path = Join-Path $backupDirectory ([string]$artifact.path)
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Backup artifact is missing: $($artifact.path)"
    }
    $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne [string]$artifact.sha256) {
        throw "Backup artifact checksum mismatch: $($artifact.path)"
    }
}

try {
    Invoke-Docker @('volume', 'create', $databaseVolume)
    $temporaryVolumes.Add($databaseVolume)
    Invoke-Docker @(
        'run', '--detach', '--name', $databaseContainer,
        '--env', 'POSTGRES_HOST_AUTH_METHOD=trust',
        '--volume', "${databaseVolume}:/var/lib/postgresql/data",
        $postgresImage
    )

    $ready = $false
    for ($attempt = 0; $attempt -lt 45; $attempt++) {
        & docker exec $databaseContainer pg_isready -U postgres -d postgres *> $null
        if ($LASTEXITCODE -eq 0) {
            $ready = $true
            break
        }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) {
        throw 'Temporary PostgreSQL did not become ready.'
    }

    Invoke-Docker @('exec', $databaseContainer, 'createdb', '-U', 'postgres', 'restore_test')
    $databaseDump = Join-Path $backupDirectory 'database\ragdb.dump'
    Invoke-Docker @('cp', $databaseDump, "${databaseContainer}:/tmp/ragdb.dump")
    Invoke-Docker @(
        'exec', $databaseContainer,
        'pg_restore', '-U', 'postgres', '-d', 'restore_test',
        '--no-owner', '--no-privileges', '--exit-on-error',
        '/tmp/ragdb.dump'
    )
    $relationCount = & docker exec $databaseContainer psql -U postgres -d restore_test -Atqc `
        "select count(*) from pg_catalog.pg_class where relkind in ('r','p') and relnamespace not in (select oid from pg_catalog.pg_namespace where nspname like 'pg_%' or nspname='information_schema');"
    if ($LASTEXITCODE -ne 0 -or [int]"$relationCount".Trim() -le 0) {
        throw 'Restored PostgreSQL database contains no application relations.'
    }

    $dockerBackupPath = $backupDirectory.Replace('\', '/')
    foreach ($volume in $manifest.volumes) {
        $temporaryVolume = "qa_restore_volume_$suffix`_$($temporaryVolumes.Count)"
        if (-not $temporaryVolume.StartsWith('qa_restore_volume_', [StringComparison]::Ordinal)) {
            throw 'Unsafe temporary volume name.'
        }
        Invoke-Docker @('volume', 'create', $temporaryVolume)
        $temporaryVolumes.Add($temporaryVolume)
        $archiveName = [IO.Path]::GetFileName([string]$volume.archive)
        $checksumName = [IO.Path]::GetFileName([string]$volume.checksums)
        Invoke-Docker @(
            'run', '--rm',
            '-v', "${temporaryVolume}:/data",
            '-v', "${dockerBackupPath}:/backup:ro",
            $alpineImage,
            'sh', '-ec',
            "tar -xzf /backup/volumes/$archiveName -C /data && cd /data && find . -type f -exec sha256sum '{}' + | sort > /tmp/current.sha256 && diff -u /backup/volumes/$checksumName /tmp/current.sha256"
        )
    }

    $dpapiArtifacts = @($manifest.artifacts | Where-Object { $_.type -eq 'dpapi-current-user-secret' })
    if ($dpapiArtifacts.Count -eq 0) {
        throw 'No DPAPI-protected secret artifacts were found.'
    }
    $encryptionKeyVerified = $false
    foreach ($artifact in $dpapiArtifacts) {
        $protectedPath = Join-Path $backupDirectory ([string]$artifact.path)
        [byte[]]$protected = [Convert]::FromBase64String(
            [IO.File]::ReadAllText($protectedPath, [Text.Encoding]::UTF8).Trim()
        )
        [byte[]]$plain = [Security.Cryptography.ProtectedData]::Unprotect(
            $protected,
            $entropy,
            [Security.Cryptography.DataProtectionScope]::CurrentUser
        )
        try {
            if ($plain.Length -lt 16) {
                throw "Decrypted secret backup is unexpectedly short: $($artifact.path)"
            }
            $sourceName = [IO.Path]::GetFileNameWithoutExtension([string]$artifact.path)
            $currentPath = Join-Path $secretRoot $sourceName
            if (Test-Path -LiteralPath $currentPath -PathType Leaf) {
                [byte[]]$current = [IO.File]::ReadAllBytes($currentPath)
                try {
                    [byte[]]$left = Get-Sha256Bytes -Value $plain
                    [byte[]]$right = Get-Sha256Bytes -Value $current
                    if (-not (Test-FixedTimeEqual -Left $left -Right $right)) {
                        throw "DPAPI restore does not match the current secret: $sourceName"
                    }
                }
                finally {
                    [Array]::Clear($current, 0, $current.Length)
                }
            }
            if ($sourceName -eq 'integration-encryption-key') {
                $encryptionKeyVerified = $true
            }
        }
        finally {
            [Array]::Clear($plain, 0, $plain.Length)
            [Array]::Clear($protected, 0, $protected.Length)
        }
    }
    if (-not $encryptionKeyVerified) {
        throw 'The integration encryption key was not verified.'
    }

    [pscustomobject]@{
        BackupId = $manifest.backupId
        ChecksumsVerified = $manifest.artifacts.Count
        PostgreSqlRelationsRestored = [int]"$relationCount".Trim()
        DockerVolumesRestored = $manifest.volumes.Count
        DpapiSecretsRestored = $dpapiArtifacts.Count
        ProductionVolumesModified = $false
    }
}
finally {
    if ($databaseContainer.StartsWith('qa_restore_db_', [StringComparison]::Ordinal)) {
        & docker rm --force $databaseContainer *> $null
    }
    foreach ($volume in $temporaryVolumes) {
        if ($volume.StartsWith('qa_restore_', [StringComparison]::Ordinal)) {
            & docker volume rm --force $volume *> $null
        }
    }
}
