#!/usr/bin/env bash
# Download local face models (not bundled with the repo; requires network).
# Usage: bash scripts/fetch-face-models.sh [server/data/models/face]
set -euo pipefail

MODEL_DIR="${1:-server/data/models/face}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DIR="$ROOT/$MODEL_DIR"
mkdir -p "$DIR"

if [ ! -f "$DIR/yunet.onnx" ]; then
  echo "downloading YuNet -> $DIR/yunet.onnx"
  curl -L --fail -o "$DIR/yunet.onnx" \
    "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx"
fi

if [ ! -f "$DIR/mobilefacenet.onnx" ]; then
  TMP="$(mktemp -d)"
  echo "downloading InsightFace buffalo_sc (weights license: see upstream)"
  curl -L --fail -o "$TMP/buffalo_sc.zip" \
    "https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_sc.zip"
  unzip -q "$TMP/buffalo_sc.zip" -d "$TMP/pkg"
  SRC="$(find "$TMP/pkg" -name 'w600k_mbf.onnx' | head -n 1)"
  [ -n "$SRC" ] || { echo "w600k_mbf.onnx not found"; exit 1; }
  cp "$SRC" "$DIR/mobilefacenet.onnx"
  rm -rf "$TMP"
  echo "weights extracted -> $DIR/mobilefacenet.onnx (non-commercial research license; replace for redistribution)"
fi

sha256sum "$DIR/yunet.onnx" "$DIR/mobilefacenet.onnx" 2>/dev/null || true
echo "OK: models installed in $DIR"
echo "restart backend to load them."