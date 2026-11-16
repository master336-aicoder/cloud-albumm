#!/usr/bin/env pwsh
# 下载中国区域 PMTiles 矢量底图到 data/maps（默认路径），供地图页自动加载。
# 依赖：curl.exe（Windows 10+ 自带）与 pmtiles CLI；缺少 CLI 时自动下载。
# 用法：pwsh scripts/fetch-china-pmtiles.ps1 -Build 20261116 -MaxZoom 8
param(
    [string]$Build = "20261116",
    [string]$Bbox = "73.5,3.8,135.1,53.6",
    [int]$MaxZoom = 8,
    [string]$Out = "server/data/maps/china.pmtiles"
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