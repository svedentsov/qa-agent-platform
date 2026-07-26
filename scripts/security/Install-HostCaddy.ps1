[CmdletBinding()]
param(
    [string]$PublicHost = 'qa.svedentsov.ru',
    [switch]$NoAutoStart
)

$ErrorActionPreference = 'Stop'

$version = '2.11.4'
$archiveName = "caddy_${version}_windows_amd64.zip"
$expectedSha512 = 'cd5ccfd86a4b40732cf715890d0dca5bf3f63adefec5a7914de85adf240c60ce7e5d2791631b88ef9758e46b23bb1730e020b9c5d696889740b284ffd4788e35'
$downloadUrl = "https://github.com/caddyserver/caddy/releases/download/v$version/$archiveName"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$caddyfile = Join-Path $repoRoot 'Caddyfile'
$installRoot = Join-Path $env:LOCALAPPDATA 'qa-agent-platform\caddy'
$logRoot = Join-Path $installRoot 'logs'
$dataRoot = Join-Path $installRoot 'data'
$configRoot = Join-Path $installRoot 'config'
$archivePath = Join-Path $installRoot $archiveName
$binaryPath = Join-Path $installRoot 'caddy.exe'
$runnerPath = Join-Path $installRoot 'Run-HostCaddy.ps1'

foreach ($directory in @($installRoot, $logRoot, $dataRoot, $configRoot)) {
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
}

if (-not (Test-Path -LiteralPath $binaryPath -PathType Leaf)) {
    curl.exe --fail --location --silent --show-error `
        --proto '=https' --tlsv1.2 `
        --output $archivePath $downloadUrl
    if ($LASTEXITCODE -ne 0) {
        throw 'Unable to download the pinned Caddy release.'
    }

    $actualSha512 = (Get-FileHash -LiteralPath $archivePath -Algorithm SHA512).Hash.ToLowerInvariant()
    if ($actualSha512 -ne $expectedSha512) {
        throw 'The downloaded Caddy archive did not match the pinned SHA-512 checksum.'
    }
    Expand-Archive -LiteralPath $archivePath -DestinationPath $installRoot -Force
    Remove-Item -LiteralPath $archivePath -Force
}

$reportedVersion = (& $binaryPath version).Trim()
if (-not $reportedVersion.StartsWith("v$version ", [StringComparison]::Ordinal)) {
    throw "Unexpected Caddy version: $reportedVersion"
}

$logPath = (Join-Path $logRoot 'access.log').Replace('\', '/')
$runtimeLogPath = (Join-Path $logRoot 'runtime.log').Replace('\', '/')
$env:QA_PUBLIC_HOST = $PublicHost
$env:QA_UPSTREAM = '127.0.0.1:8080'
$env:QA_CADDY_ACCESS_LOG = $logPath
$env:QA_CADDY_RUNTIME_LOG = $runtimeLogPath

& $binaryPath validate --config $caddyfile --adapter caddyfile
if ($LASTEXITCODE -ne 0) {
    throw 'Caddy rejected the host-edge configuration.'
}

$runner = @"
`$ErrorActionPreference = 'Stop'
`$env:QA_PUBLIC_HOST = '$PublicHost'
`$env:QA_UPSTREAM = '127.0.0.1:8080'
`$env:QA_CADDY_ACCESS_LOG = '$logPath'
`$env:QA_CADDY_RUNTIME_LOG = '$runtimeLogPath'
`$env:XDG_DATA_HOME = '$($dataRoot.Replace('\', '/'))'
`$env:XDG_CONFIG_HOME = '$($configRoot.Replace('\', '/'))'
& '$($binaryPath.Replace("'", "''"))' run --config '$($caddyfile.Replace("'", "''"))' --adapter caddyfile
"@
[IO.File]::WriteAllText(
    $runnerPath,
    $runner,
    (New-Object Text.UTF8Encoding($false))
)

$currentBinary = [IO.Path]::GetFullPath($binaryPath)
Get-Process -Name caddy -ErrorAction SilentlyContinue |
    Where-Object {
        try {
            [IO.Path]::GetFullPath($_.Path) -eq $currentBinary
        }
        catch {
            $false
        }
    } |
    Stop-Process -Force

$process = Start-Process powershell.exe -WindowStyle Hidden -PassThru `
    -WorkingDirectory $repoRoot `
    -ArgumentList @(
        '-NoProfile',
        '-ExecutionPolicy', 'Bypass',
        '-WindowStyle', 'Hidden',
        '-File', "`"$runnerPath`""
    )
Start-Sleep -Seconds 2
if ($process.HasExited) {
    throw "Host Caddy exited during startup with code $($process.ExitCode)."
}

if (-not $NoAutoStart) {
    $startupRoot = [Environment]::GetFolderPath('Startup')
    $shortcutPath = Join-Path $startupRoot 'QA Agent Platform Caddy.lnk'
    $shell = New-Object -ComObject WScript.Shell
    $shortcut = $shell.CreateShortcut($shortcutPath)
    $shortcut.TargetPath = (Get-Command powershell.exe).Source
    $shortcut.Arguments = "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$runnerPath`""
    $shortcut.WorkingDirectory = $repoRoot
    $shortcut.WindowStyle = 7
    $shortcut.Save()
}

[pscustomobject]@{
    Version       = $reportedVersion
    ProcessId     = $process.Id
    Configuration = $caddyfile
    AccessLog     = $logPath
    AutoStart     = -not $NoAutoStart
}
