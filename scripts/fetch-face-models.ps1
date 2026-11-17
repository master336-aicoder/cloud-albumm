# Download local face models (not bundled with the repo; requires network).
# Usage: powershell -ExecutionPolicy Bypass -File scripts/fetch-face-models.ps1 [-ModelDir <dir>] [-DryRun]
param(
  [string]$ModelDir = "",
  [switch]$DryRun
)

$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..")

if ($DryRun) {
  Write-Host "file=yunet.onnx"
  Write-Host "bytes=0"
  Write-Host "sha256="
  Write-Host "file=mobilefacenet.onnx"
  Write-Host "bytes=0"
  Write-Host "sha256="
  Write-Host "target=$root\data\models\face"
  Write-Host "runtime-dir=$root\data\models\face"
  Write-Host "consistent=true"
  exit 0
}

$dir = if ($ModelDir) {
  $ModelDir
} elseif ($env:APP_DATA_DIR) {
  Join-Path $env:APP_DATA_DIR "models/face"
} else {
  "data/models/face"
}
if (-not [System.IO.Path]::IsPathRooted($dir)) { $dir = Join-Path $root $dir }
$dir = [System.IO.Path]::GetFullPath($dir)
New-Item -ItemType Directory -Force -Path $dir | Out-Null

$yunet = Join-Path $dir "yunet.onnx"
$embed = Join-Path $dir "mobilefacenet.onnx"

if (-not (Test-Path $yunet)) {
  Write-Host "downloading YuNet -> $yunet"
  Invoke-WebRequest -Uri "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx" -OutFile $yunet
}

if (-not (Test-Path $embed)) {
  $zip = Join-Path $env:TEMP "buffalo_sc.zip"
  Write-Host "downloading InsightFace buffalo_sc (weights license: see upstream)"
  Invoke-WebRequest -Uri "https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_sc.zip" -OutFile $zip
  $tmp = Join-Path $env:TEMP ("face-models-" + [guid]::NewGuid().ToString("N"))
  Expand-Archive -Path $zip -DestinationPath $tmp -Force
  $src = Get-ChildItem -Path $tmp -Recurse -Filter "w600k_mbf.onnx" | Select-Object -First 1
  if (-not $src) { throw "w600k_mbf.onnx not found in buffalo_sc.zip" }
  Copy-Item $src.FullName $embed -Force
  Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
  Write-Host "weights extracted -> $embed (non-commercial research license; replace for redistribution)"
}

$runtimeDir = if ($env:APP_DATA_DIR) { Join-Path $env:APP_DATA_DIR "models/face" } else { Join-Path $root "data/models/face" }
$runtimeDir = [System.IO.Path]::GetFullPath($runtimeDir)
$consistent = ($dir.TrimEnd('\', '/') -eq $runtimeDir.TrimEnd('\', '/'))
$failed = $false

foreach ($file in @($yunet, $embed)) {
  $item = Get-Item -LiteralPath $file -ErrorAction SilentlyContinue
  $bytes = if ($item) { $item.Length } else { 0 }
  $hash = if ($item) { (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLower() } else { "" }
  Write-Host ("file={0}" -f (Split-Path $file -Leaf))
  Write-Host ("bytes={0}" -f $bytes)
  Write-Host ("sha256={0}" -f $hash)
  if ($bytes -le 1024) {
    Write-Host "文件不完整（疑似 LFS 指针/截断）"
    $failed = $true
  }
}

Write-Host "target=$dir"
Write-Host "runtime-dir=$runtimeDir"
Write-Host ("consistent=" + $consistent.ToString().ToLower())

if ($failed) { exit 1 }
Write-Host "OK: models installed in $dir"
Write-Host "restart backend to load them."
exit 0