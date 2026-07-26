[CmdletBinding()]
param(
    [switch]$RemoveAutoStart
)

$ErrorActionPreference = 'Stop'
$binaryPath = [IO.Path]::GetFullPath(
    (Join-Path $env:LOCALAPPDATA 'qa-agent-platform\caddy\caddy.exe')
)

Get-Process -Name caddy -ErrorAction SilentlyContinue |
    Where-Object {
        try {
            [IO.Path]::GetFullPath($_.Path) -eq $binaryPath
        }
        catch {
            $false
        }
    } |
    Stop-Process -Force

if ($RemoveAutoStart) {
    $shortcutPath = Join-Path ([Environment]::GetFolderPath('Startup')) 'QA Agent Platform Caddy.lnk'
    if (Test-Path -LiteralPath $shortcutPath -PathType Leaf) {
        Remove-Item -LiteralPath $shortcutPath -Force
    }
}

[pscustomobject]@{
    Running         = $false
    AutoStartRemoved = [bool]$RemoveAutoStart
}
