# 安装 PMTiles 瓦片包（在线下载或离线导入）
# 用法：
#   powershell -ExecutionPolicy Bypass -File scripts/install-map-pack.ps1 -Name cn -Url https://example.com/cn.pmtiles -Sha256 <hex>
#   powershell -ExecutionPolicy Bypass -File scripts/install-map-pack.ps1 -Name cn -File D:\pkg\cn.pmtiles
param(
  [Parameter(Mandatory = $true)][string]$Name,
  [string]$Url,
  [string]$File,
  [string]$Sha256,
  [string]$PackDir = "data/maps"
)

$ErrorActionPreference = "Stop"
if ($Name -notmatch '^[a-zA-Z0-9_-]{1,64}$') { throw "包名称仅允许字母、数字、-、_" }
if (-not $Url -and -not $File) { throw "需要 -Url（在线）或 -File（离线）" }

$root = Resolve-Path (Join-Path $PSScriptRoot "..")
$dir = Join-Path $root $PackDir
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$target = Join-Path $dir "$Name.pmtiles"
$temp = Join-Path $dir "$Name.downloading"

try {
  if ($Url) {
    Write-Host "downloading $Url"
    Invoke-WebRequest -Uri $Url -OutFile $temp
  } else {
    Copy-Item $File $temp -Force
  }
  if ((Get-Item $temp).Length -lt 128) { throw "文件过小，不是有效 PMTiles" }
  $magic = [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes($temp)[0..6])
  if ($magic -ne "PMTiles") { throw "文件头不是 PMTiles" }
  if ($Sha256) {
    $actual = (Get-FileHash $temp -Algorithm SHA256).Hash.ToLower()
    if ($actual -ne $Sha256.ToLower()) { throw "SHA-256 校验失败：$actual" }
  }
  Move-Item -Force $temp $target
  $hash = (Get-FileHash $target -Algorithm SHA256).Hash.ToLower()
  if ($Url) { $source = $Url } else { $source = $File }
  $manifest = @{
    name = $Name
    source = $source
    sha256 = $hash
    installedAt = (Get-Date).ToString("o")
  } | ConvertTo-Json -Compress
  [IO.File]::WriteAllText((Join-Path $dir "$Name.manifest.json"), $manifest, (New-Object Text.UTF8Encoding($false)))
  Write-Host "installed $target"
  Write-Host "sha256=$hash"
  . (Join-Path $PSScriptRoot "lib/map-pack-probe.ps1")
  $runtimeDir = Resolve-MapPackDir -Root "$root"
  if ([System.IO.Path]::GetFullPath($dir).TrimEnd('\', '/') -ne $runtimeDir.TrimEnd('\', '/')) {
    Write-Warning "安装目录与运行期扫描目录 $runtimeDir 不一致；请用 -PackDir 或 MAP_PACK_DIR 对齐。"
  }
} finally {
  if (Test-Path $temp) { Remove-Item $temp -Force -ErrorAction SilentlyContinue }
}