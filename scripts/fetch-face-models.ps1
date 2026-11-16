# Download local face models (not bundled with the repo; requires network).
# Usage: powershell -ExecutionPolicy Bypass -File scripts/fetch-face-models.ps1 [-ModelDir server/data/models/face]
param(
  [string]$ModelDir = "server/data/models/face"
)

$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..")
$dir = Join-Path $root $ModelDir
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

Get-FileHash $yunet -Algorithm SHA256 | ForEach-Object { "yunet sha256=$($_.Hash)" }
Get-FileHash $embed -Algorithm SHA256 | ForEach-Object { "embed sha256=$($_.Hash)" }
Write-Host "OK: models installed in $dir"
Write-Host "restart backend to load them."