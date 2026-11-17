#!/usr/bin/env pwsh
# 下载中国区域 PMTiles 矢量底图到开发态包目录 data/maps（默认，可由 -Out 或 MAP_PACK_DIR 调整）。
# 依赖：curl.exe（Windows 10+ 自带）与 pmtiles CLI；缺少 CLI 时自动下载。
# 用法：pwsh scripts/fetch-china-pmtiles.ps1 -Build 20261116 -MaxZoom 8
param(
    [string]$Build = "20261116",
    [string]$Bbox = "73.5,3.8,135.1,53.6",
    [int]$MaxZoom = 8,
    [string]$Out = "data/maps/china.pmtiles"
)
$ErrorActionPreference = "Stop"
$exe = "data/pmtiles-bin/pmtiles.exe"
if (-not (Test-Path $exe)) {
    New-Item -ItemType Directory -Force data/pmtiles-bin | Out-Null
    curl.exe --ssl-no-revoke -L -o data/go-pmtiles.zip "https://github.com/protomaps/go-pmtiles/releases/download/v1.31.2/go-pmtiles_1.31.2_Windows_x86_64.zip"
    Expand-Archive data/go-pmtiles.zip data/pmtiles-bin -Force
}
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
& $exe extract "https://build.protomaps.com/$Build.pmtiles" $Out --bbox=$Bbox --maxzoom=$MaxZoom --download-threads=8
Get-Item $Out | Select-Object FullName, Length
$absOut = (Get-Item $Out).FullName
Write-Host "已写入: $absOut"
. (Join-Path $PSScriptRoot "lib/map-pack-probe.ps1")
$runtimeDir = Resolve-MapPackDir -Root (Split-Path $PSScriptRoot -Parent)
if ([System.IO.Path]::GetDirectoryName($absOut) -ne $runtimeDir) {
    Write-Warning "已写入目录与运行期扫描目录 $runtimeDir 不一致；请设置 MAP_PACK_DIR 或使用 -Out 对齐。"
}