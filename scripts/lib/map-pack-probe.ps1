function Resolve-MapPackDir {
    param(
        [Parameter(Mandatory = $true)][string]$Root,
        [string]$PackDir
    )

    $dir = if ($PackDir) {
        $PackDir
    } elseif ($env:MAP_PACK_DIR) {
        $env:MAP_PACK_DIR
    } elseif ($env:APP_DATA_DIR) {
        Join-Path $env:APP_DATA_DIR "maps"
    } else {
        "data/maps"
    }

    if (-not [System.IO.Path]::IsPathRooted($dir)) {
        $dir = Join-Path $Root $dir
    }
    return [System.IO.Path]::GetFullPath($dir)
}

function Get-MapPackSummary {
    param(
        [string]$Root,
        [string]$PackDir
    )

    $PackDir = Resolve-MapPackDir -Root $Root -PackDir $PackDir

    $count = 0
    if (Test-Path -LiteralPath $PackDir) {
        $count = @(Get-ChildItem -LiteralPath $PackDir -Filter *.pmtiles -File -ErrorAction SilentlyContinue).Count
    }

    [pscustomobject]@{
        Dir = $PackDir
        Count = $count
    }
}

function Write-MapPackSummary {
    param(
        [Parameter(Mandatory = $true)]$Summary
    )

    Write-Host ("瓦片包目录: {0}（识别 {1} 个）" -f $Summary.Dir, $Summary.Count) -ForegroundColor DarkGray
    if ($Summary.Count -eq 0) {
        Write-Warning "未识别到瓦片包，地图将降级为内置中国国界底图（无地名）；可执行 scripts/fetch-china-pmtiles.ps1 下载。"
    }
}