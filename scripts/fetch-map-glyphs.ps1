param(
    [string]$Out = "web/public/fonts/Noto Sans Regular",
    [string]$BaseUrl = "https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular",
    [string[]]$Ranges = @(),
    [switch]$All,
    [switch]$Force,
    [switch]$DryRun,
    [string]$FromJar,
    [string]$FromDir,
    [int]$TimeoutSec = 30
)

$ErrorActionPreference = "Stop"

$anchorSha256 = "62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397"
$baselineRanges = @("0-255", "256-511", "512-767", "768-1023", "1024-1279", "1280-1535", "8192-8447", "8448-8703")
$gapRanges = @("1536-1791", "6144-6399", "7680-7935")

$root = Split-Path $PSScriptRoot -Parent
$outDir = if ([System.IO.Path]::IsPathRooted($Out)) { $Out } else { Join-Path $root $Out }
$outDir = [System.IO.Path]::GetFullPath($outDir)
$tempDir = Join-Path $root "data/glyph-tmp"

if ($FromJar -and $FromDir) {
    Write-Host "参数错误：-FromJar 与 -FromDir 只能选一个"
    exit 2
}
if ($FromJar) {
    $FromJar = if ([System.IO.Path]::IsPathRooted($FromJar)) { $FromJar } else { Join-Path $root $FromJar }
    if (-not (Test-Path -LiteralPath $FromJar)) {
        Write-Host "参数错误：-FromJar 不存在 $FromJar"
        exit 2
    }
}
if ($FromDir) {
    $FromDir = if ([System.IO.Path]::IsPathRooted($FromDir)) { $FromDir } else { Join-Path $root $FromDir }
    if (-not (Test-Path -LiteralPath $FromDir)) {
        Write-Host "参数错误：-FromDir 不存在 $FromDir"
        exit 2
    }
}

if ($All) {
    Write-Host "提示：-All 覆盖 256 个分片，预估 20~30 MB；建议先加 -DryRun 核对计划。"
}

function Test-GlyphFile {
    param([string]$Path, [string]$Range)

    if (-not (Test-Path -LiteralPath $Path)) { return $false }
    if ($Range -notmatch '^(\d+)-(\d+)$') { return $false }
    $start = [int]$Matches[1]
    $end = [int]$Matches[2]
    if (($start % 256) -ne 0) { return $false }
    if ($end -ne [Math]::Min($start + 255, 65535)) { return $false }
    $item = Get-Item -LiteralPath $Path
    if ($item.Length -lt 1024) { return $false }
    $stream = [System.IO.File]::OpenRead($item.FullName)
    try { $firstByte = $stream.ReadByte() } finally { $stream.Dispose() }
    return (($firstByte -eq 0x0A) -or ($firstByte -eq 0x1A))
}

function Get-GlyphFromUpstream {
    param([string]$Range, [string]$Target)

    $uri = "$BaseUrl/$Range.pbf"
    $response = Invoke-WebRequest -Uri $uri -OutFile $Target -TimeoutSec $TimeoutSec -UseBasicParsing -PassThru
    if ($response.StatusCode -ne 200) { throw "HTTP $($response.StatusCode)" }
    $contentType = [string]($response.Headers['Content-Type'] | Select-Object -First 1)
    if ($contentType -like '*text/html*') { throw "响应类型为 text/html（疑似 SPA fallback）" }
}

function Get-GlyphFromJar {
    param([string]$Range, [string]$Target)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $entryName = "BOOT-INF/classes/static/fonts/Noto Sans Regular/$Range.pbf"
    $zip = [System.IO.Compression.ZipFile]::OpenRead($FromJar)
    try {
        $entry = $zip.GetEntry($entryName)
        if (-not $entry) { throw "jar 内缺少 $entryName" }
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $Target, $true)
    } finally {
        $zip.Dispose()
    }
}

$ranges = if ($All) {
    $list = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt 256; $i++) {
        $start = $i * 256
        $end = [Math]::Min($start + 255, 65535)
        $list.Add("$start-$end")
    }
    $list
} else {
    $set = New-Object System.Collections.Generic.List[string]
    foreach ($range in @($baselineRanges + $gapRanges + $Ranges)) {
        if ($range -and -not $set.Contains($range)) { $set.Add($range) }
    }
    $set
}

$source = if ($FromJar) { "jar" } elseif ($FromDir) { "dir" } else { "upstream" }
$planned = $ranges.Count
$added = 0
$skipped = 0
$failed = 0
$bytes = 0
$anchorFailed = $false
$failedRanges = New-Object System.Collections.Generic.List[string]

if (-not $DryRun) {
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    New-Item -ItemType Directory -Force -Path $tempDir | Out-Null
}

try {
    foreach ($range in $ranges) {
        $target = Join-Path $outDir "$range.pbf"
        if (-not $Force -and (Test-GlyphFile -Path $target -Range $range)) {
            $skipped++
            continue
        }
        if ($DryRun) { continue }

        $temp = Join-Path $tempDir (".{0}.pbf.{1}.part" -f $range, $PID)
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Force }
        try {
            switch ($source) {
                "jar" { Get-GlyphFromJar -Range $range -Target $temp }
                "dir" { Copy-Item -LiteralPath (Join-Path $FromDir "$range.pbf") -Destination $temp -Force }
                default { Get-GlyphFromUpstream -Range $range -Target $temp }
            }

            if (-not (Test-GlyphFile -Path $temp -Range $range)) {
                throw "内容校验失败（长度不足或首字节不合法）"
            }

            if ($range -eq "0-255") {
                $hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToLower()
                if ($hash -ne $anchorSha256) {
                    Remove-Item -LiteralPath $temp -Force -ErrorAction SilentlyContinue
                    Write-Host "锚点校验失败：0-255.pbf sha256=$hash"
                    $anchorFailed = $true
                    break
                }
            }

            $length = (Get-Item -LiteralPath $temp).Length
            Move-Item -LiteralPath $temp -Destination $target -Force
            $bytes += $length
            $added++
        } catch {
            $failed++
            $failedRanges.Add($range)
            Write-Host ("失败 {0}: {1}" -f $range, $_.Exception.Message)
            if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Force -ErrorAction SilentlyContinue }
        }
    }
} finally {
    if (Test-Path -LiteralPath $tempDir) {
        Get-ChildItem -LiteralPath $tempDir -Filter ("*.pbf.{0}.part" -f $PID) -Force -File -ErrorAction SilentlyContinue |
            ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force -ErrorAction SilentlyContinue }
    }
}

Write-Host "target=$outDir"
Write-Host "planned=$planned"
Write-Host "added=$added"
Write-Host "skipped=$skipped"
Write-Host "failed=$failed"
Write-Host "bytes=$bytes"
Write-Host "source=$source"
Write-Host "failedRanges=$($failedRanges -join ',')"

if ($anchorFailed) { exit 3 }
if ($failed -gt 0) { exit 1 }
exit 0