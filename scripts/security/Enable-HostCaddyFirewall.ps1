[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'Run this script from an elevated PowerShell window (Run as administrator).'
}

$caddyPath = [IO.Path]::GetFullPath(
    (Join-Path $env:LOCALAPPDATA 'qa-agent-platform\caddy\caddy.exe')
)
if (-not (Test-Path -LiteralPath $caddyPath -PathType Leaf)) {
    throw 'The pinned host Caddy executable is not installed.'
}

$automaticBlockRules = @(
    Get-NetFirewallRule -DisplayName 'caddy.exe' -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Direction -eq 'Inbound' -and
            $_.Action -eq 'Block' -and
            @(
                $_ | Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue |
                    Where-Object {
                        $_.Program -and
                        [IO.Path]::GetFullPath($_.Program) -eq $caddyPath
                    }
            ).Count -gt 0
        }
)

foreach ($rule in $automaticBlockRules) {
    Remove-NetFirewallRule -InputObject $rule
}

Get-NetFirewallRule -DisplayName 'QA Agent Platform Caddy HTTPS' -ErrorAction SilentlyContinue |
    Remove-NetFirewallRule

New-NetFirewallRule `
    -DisplayName 'QA Agent Platform Caddy HTTPS' `
    -Description 'Inbound HTTP/HTTPS only for the pinned QA Agent Platform host Caddy executable.' `
    -Direction Inbound `
    -Action Allow `
    -Protocol TCP `
    -LocalPort 80, 443 `
    -Program $caddyPath `
    -Profile Private, Public | Out-Null

$allowRule = Get-NetFirewallRule -DisplayName 'QA Agent Platform Caddy HTTPS'
$portFilter = $allowRule | Get-NetFirewallPortFilter
$applicationFilter = $allowRule | Get-NetFirewallApplicationFilter

[pscustomobject]@{
    RemovedAutomaticCaddyBlockRules = $automaticBlockRules.Count
    AddedRules = 1
    Direction = $allowRule.Direction
    Action = $allowRule.Action
    Protocol = $portFilter.Protocol
    LocalPort = $portFilter.LocalPort -join ','
    ProgramMatchesPinnedCaddy = (
        [IO.Path]::GetFullPath($applicationFilter.Program) -eq $caddyPath
    )
    OtherProgramsOrDevicesChanged = $false
}
