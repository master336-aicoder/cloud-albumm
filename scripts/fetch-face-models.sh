#!/usr/bin/env bash
# Download local face models (not bundled with the repo; requires network).
# Usage: bash scripts/fetch-face-models.sh [<dir>]   (DRY_RUN=1 仅打印字段)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MODEL_DIR="${1:-}"

if [ -n "$MODEL_DIR" ]; then
  DIR="$MODEL_DIR"
elif [ -n "${APP_DATA_DIR:-}" ]; then
  DIR="$APP_DATA_DIR/models/face"
else
  DIR="data/models/face"
fi
case "$DIR" in
  /*) ;;
  *) DIR="$ROOT/$DIR" ;;
esac
DIR="$(realpath -m "$DIR" 2>/dev/null || printf '%s' "$DIR")"

RUNTIME_DIR="${APP_DATA_DIR:+$APP_DATA_DIR/models/face}"
if [ -z "$RUNTIME_DIR" ]; then
  RUNTIME_DIR="$ROOT/data/models/face"
fi
case "$RUNTIME_DIR" in
  /*) ;;
  *) RUNTIME_DIR="$ROOT/$RUNTIME_DIR" ;;
esac
RUNTIME_DIR="$(realpath -m "$RUNTIME_DIR" 2>/dev/null || printf '%s' "$RUNTIME_DIR")"

if [ "${DRY_RUN:-0}" = "1" ]; then
  echo "file=yunet.onnx"
  echo "bytes=0"
  echo "sha256="
  echo "file=mobilefacenet.onnx"
  echo "bytes=0"
  echo "sha256="
  echo "target=$DIR"
  echo "runtime-dir=$RUNTIME_DIR"
  echo "consistent=true"
  exit 0
fi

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

FAILED=0
for FILE in "$DIR/yunet.onnx" "$DIR/mobilefacenet.onnx"; do
  NAME="$(basename "$FILE")"
  if [ -f "$FILE" ]; then
    BYTES=$(wc -c < "$FILE" | tr -d ' ')
    HASH=$(sha256sum "$FILE" | awk '{print $1}')
  else
    BYTES=0
    HASH=""
  fi
  echo "file=$NAME"
  echo "bytes=$BYTES"
  echo "sha256=$HASH"
  if [ "$BYTES" -le 1024 ]; then
    echo "文件不完整（疑似 LFS 指针/截断）"
    FAILED=1
  fi
done

echo "target=$DIR"
echo "runtime-dir=$RUNTIME_DIR"
if [ "$DIR" = "$RUNTIME_DIR" ]; then
  echo "consistent=true"
else
  echo "consistent=false"
fi

if [ "$FAILED" = "1" ]; then
  exit 1
fi
echo "OK: models installed in $DIR"
echo "restart backend to load them."