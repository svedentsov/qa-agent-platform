[CmdletBinding()]
param(
    [string]$ComposeProject = 'qa-agent-platform',
    [string]$ParserContainer = 'rag-document-parser'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$network = "$ComposeProject`_parser-net"
$curlImage = 'curlimages/curl:8.16.0@sha256:463eaf6072688fe96ac64fa623fe73e1dbe25d8ad6c34404a669ad3ce1f104b6'
$xxeFixture = Join-Path $repoRoot 'src\test\resources\security\xxe-probe.xml'

if (-not (Test-Path -LiteralPath $xxeFixture -PathType Leaf)) {
    throw 'XXE fixture is missing.'
}

$xxeMount = $xxeFixture.Replace('\', '/')
$xxeResponse = docker run --rm --network $network `
    -v "${xxeMount}:/payload.xml:ro" `
    $curlImage -sS --max-time 15 -X PUT `
    -H 'Content-Type: application/xml' `
    -H 'Accept: text/html' `
    --data-binary '@/payload.xml' `
    http://document-parser:9998/tika
if ($LASTEXITCODE -ne 0) {
    throw 'The XXE parser probe did not complete.'
}
$xxeText = $xxeResponse -join "`n"
if ($xxeText -match 'root:x:|/bin/(ba)?sh') {
    throw 'The parser returned content from a local operating-system file.'
}

$tempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$probeRoot = Join-Path $tempBase ('qa-parser-probe-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $probeRoot | Out-Null
$resolvedProbeRoot = [IO.Path]::GetFullPath($probeRoot)
if (-not $resolvedProbeRoot.StartsWith($tempBase, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Refusing to use a probe directory outside the operating-system temp directory.'
}

$zipPath = Join-Path $resolvedProbeRoot 'high-ratio.zip'
$responsePath = Join-Path $resolvedProbeRoot 'response.txt'
try {
    $file = [IO.File]::Open($zipPath, [IO.FileMode]::CreateNew)
    try {
        $archive = New-Object IO.Compression.ZipArchive(
            $file,
            [IO.Compression.ZipArchiveMode]::Create,
            $false
        )
        try {
            $entry = $archive.CreateEntry(
                'payload.txt',
                [IO.Compression.CompressionLevel]::Optimal
            )
            $stream = $entry.Open()
            try {
                $block = [Text.Encoding]::ASCII.GetBytes(('A' * (1024 * 1024)))
                1..32 | ForEach-Object {
                    $stream.Write($block, 0, $block.Length)
                }
            }
            finally {
                $stream.Dispose()
            }
        }
        finally {
            $archive.Dispose()
        }
    }
    finally {
        $file.Dispose()
    }

    $workMount = $resolvedProbeRoot.Replace('\', '/')
    $archiveStatus = docker run --rm --network $network `
        -v "${workMount}:/work" `
        $curlImage -sS --max-time 30 -X PUT `
        -H 'Content-Type: application/zip' `
        -H 'Accept: text/html' `
        --data-binary '@/work/high-ratio.zip' `
        -o /work/response.txt `
        -w '%{http_code}' `
        http://document-parser:9998/tika
    if ($LASTEXITCODE -ne 0) {
        throw 'The high-compression-ratio parser probe did not complete.'
    }

    $previousErrorPreference = $ErrorActionPreference
    $ErrorActionPreference = 'SilentlyContinue'
    try {
        docker exec $ParserContainer `
            timeout 3 bash -c 'exec 3<>/dev/tcp/1.1.1.1/443' 2>$null | Out-Null
        $egressBlocked = $LASTEXITCODE -ne 0
        docker exec $ParserContainer getent hosts postgres 2>$null | Out-Null
        $dataNetworkHidden = $LASTEXITCODE -ne 0
    }
    finally {
        $ErrorActionPreference = $previousErrorPreference
    }
    $health = docker inspect -f '{{.State.Health.Status}}' $ParserContainer

    if (-not $egressBlocked) {
        throw 'The parser unexpectedly has an Internet route.'
    }
    if (-not $dataNetworkHidden) {
        throw 'The parser unexpectedly resolves a data-network service.'
    }
    if ($health -ne 'healthy') {
        throw "The parser is not healthy after adversarial probes: $health"
    }

    [pscustomobject]@{
        XxeLocalFileLeak       = $false
        XxeResponseBytes       = [Text.Encoding]::UTF8.GetByteCount($xxeText)
        ArchiveCompressedBytes = (Get-Item -LiteralPath $zipPath).Length
        ArchiveExpandedBytes   = 32MB
        ArchiveHttpStatus      = ($archiveStatus -join '')
        ArchiveResponseBytes   = (Get-Item -LiteralPath $responsePath).Length
        InternetEgressBlocked  = $egressBlocked
        DataNetworkHidden      = $dataNetworkHidden
        ParserHealth           = $health
    }
}
finally {
    if (Test-Path -LiteralPath $responsePath -PathType Leaf) {
        Remove-Item -LiteralPath $responsePath -Force
    }
    if (Test-Path -LiteralPath $zipPath -PathType Leaf) {
        Remove-Item -LiteralPath $zipPath -Force
    }
    if (Test-Path -LiteralPath $resolvedProbeRoot -PathType Container) {
        Remove-Item -LiteralPath $resolvedProbeRoot -Force
    }
}
