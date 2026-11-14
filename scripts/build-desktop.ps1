<#
.SYNOPSIS
  Windows 桌面端一键构建：Web 产物 + sidecar + Tauri 安装包（NSIS/MSI）。
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File .\scripts\build-desktop.ps1
  powershell -ExecutionPolicy Bypass -File .\scripts\build-desktop.ps1 -NoBundles
#>
param(
    [switch]$NoBundles,
    [switch]$SkipSidecar,
    [string]$Bundle = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    $env:PATH = 'D:\Programs\cargo\bin;' + $env:PATH
}

Write-Host '[1/5] 前端类型检查与生产构建…' -ForegroundColor Cyan
npm --prefix web ci --no-audit --no-fund
if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败' }
npm --prefix web run build
if ($LASTEXITCODE -ne 0) { throw '前端构建失败' }

if (-not $SkipSidecar) {
    Write-Host '[2/5] 构建单机模式 sidecar…' -ForegroundColor Cyan
    & "$root\scripts\build-sidecar.ps1"
}

Write-Host '[3/5] 安装桌面端依赖…' -ForegroundColor Cyan
npm --prefix desktop install --no-audit --no-fund

Write-Host '[4/5] 代码签名环境（可选）…' -ForegroundColor Cyan
if (-not $env:TAURI_SIGNING_PRIVATE_KEY) {
    Write-Host '      未设置 TAURI_SIGNING_PRIVATE_KEY：将生成未签名安装包（内测通道）' -ForegroundColor Yellow
}
if (-not $env:CLOUDALBUM_CERT_THUMBPRINT) {
    Write-Host '      未设置代码签名证书：SmartScreen 可能提示未知发布者' -ForegroundColor Yellow
}

Write-Host '[5/5] Tauri 打包…' -ForegroundColor Cyan
$args = @('--prefix', 'desktop', 'run', 'build', '--')
if ($NoBundles) { $args += @('--no-bundle') }
elseif ($Bundle) { $args += @('--bundles', $Bundle) }

npm @args
if ($LASTEXITCODE -ne 0) { throw 'Tauri 打包失败' }

$bundleDir = Join-Path $root 'desktop\src-tauri\target\release\bundle'
if (Test-Path $bundleDir) {
    Write-Host '安装包产物：' -ForegroundColor Green
    Get-ChildItem $bundleDir -Recurse -File -Include *.exe,*.msi,*.sig |
        Select-Object @{n = 'File'; e = { $_.FullName } }, @{n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } }
}