[CmdletBinding()]
param(
    [string]$SecretPath,
    [string]$IamBootstrapSecretPath
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if ([string]::IsNullOrWhiteSpace($SecretPath)) {
    $SecretPath = Join-Path $repoRoot 'build\local-secrets\pushquality-storage-encryption-key'
}
if ([string]::IsNullOrWhiteSpace($IamBootstrapSecretPath)) {
    $IamBootstrapSecretPath = Join-Path $repoRoot '.secrets\iam-bootstrap-password'
}

$resolvedRepo = [System.IO.Path]::GetFullPath($repoRoot)
$resolvedRepoPrefix = $resolvedRepo.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
foreach ($candidate in @($SecretPath, $IamBootstrapSecretPath)) {
    $resolvedParent = [System.IO.Path]::GetFullPath((Split-Path -Parent $candidate))
    if ($resolvedParent -ne $resolvedRepo -and
        -not $resolvedParent.StartsWith($resolvedRepoPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'Local Compose secrets must stay inside the repository.'
    }
}

if (Test-Path -LiteralPath $SecretPath -PathType Leaf) {
    Write-Host 'Push Quality local encryption secret already exists; leaving it unchanged.'
} else {
    [System.IO.Directory]::CreateDirectory((Split-Path -Parent $SecretPath)) | Out-Null
    $keyBytes = [byte[]]::new(32)
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($keyBytes)
    } finally {
        $generator.Dispose()
    }

    $encodedKey = [Convert]::ToBase64String($keyBytes)
    [System.IO.File]::WriteAllText(
        [System.IO.Path]::GetFullPath($SecretPath),
        $encodedKey,
        [System.Text.UTF8Encoding]::new($false)
    )
    Write-Host 'Created the dedicated Push Quality local encryption secret.'
}

if (Test-Path -LiteralPath $IamBootstrapSecretPath -PathType Leaf) {
    Write-Host 'IAM bootstrap secret file already exists; leaving it unchanged.'
} else {
    [System.IO.Directory]::CreateDirectory((Split-Path -Parent $IamBootstrapSecretPath)) | Out-Null
    [System.IO.File]::WriteAllText(
        [System.IO.Path]::GetFullPath($IamBootstrapSecretPath),
        '',
        [System.Text.UTF8Encoding]::new($false)
    )
    Write-Host 'Created an empty IAM bootstrap secret placeholder.'
}
