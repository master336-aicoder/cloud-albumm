param(
    [string]$Jar = "server/target/cloudalbum-server-0.1.0.jar"
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
if (-not [System.IO.Path]::IsPathRooted($Jar)) { $Jar = Join-Path $root $Jar }
$Jar = [System.IO.Path]::GetFullPath($Jar)

if (-not (Test-Path $Jar)) {
    Write-Host "发布物不存在：$Jar" -ForegroundColor Red
    exit 2
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
try {
    $entries = @{}
    foreach ($entry in $zip.Entries) { $entries[$entry.FullName] = $entry.Length }

    $required = @(
        "BOOT-INF/classes/com/cloudalbum/geo/api/GeoController.class",
        "BOOT-INF/classes/com/cloudalbum/geo/service/MapPackService.class",
        "BOOT-INF/classes/static/index.html",
        "BOOT-INF/classes/static/geo/china.json"
    )

    $missing = @()
    foreach ($name in $required) {
        if (-not $entries.ContainsKey($name) -or $entries[$name] -le 0) { $missing += $name }
    }

    $fontEntries = @($zip.Entries | Where-Object { $_.FullName -like "BOOT-INF/classes/static/fonts/*/*.pbf" -and $_.Length -ge 1024 })
    $validGlyphs = 0
    foreach ($fontEntry in $fontEntries) {
        $fontStream = $fontEntry.Open()
        try { $firstByte = $fontStream.ReadByte() } finally { $fontStream.Dispose() }
        if ($firstByte -ne 0x3C) { $validGlyphs++ }
    }
    if ($validGlyphs -eq 0) { $missing += "BOOT-INF/classes/static/fonts/**/*.pbf（合法分片）" }

    if ($missing.Count -gt 0) {
        Write-Host "发布物校验失败：$Jar" -ForegroundColor Red
        foreach ($name in $missing) { Write-Host "  缺少发布条目：$name" -ForegroundColor Red }
        Write-Host "  处理建议：执行 scripts/build-single-jar.ps1（含 clean 构建与前端产物拷贝）后重试。" -ForegroundColor Yellow
        exit 1
    }

    $geoCount = @($entries.Keys | Where-Object { $_ -like "BOOT-INF/classes/com/cloudalbum/geo/*" }).Count
    Write-Host "发布物校验通过：$Jar" -ForegroundColor Green
    Write-Host ("  geo 模块条目 {0} 个；字体分片 {1} 个（合法 {2} 个）；static/index.html 与 static/geo/china.json 均存在" -f $geoCount, $fontEntries.Count, $validGlyphs) -ForegroundColor Green
}
finally {
    $zip.Dispose()
}
exit 0