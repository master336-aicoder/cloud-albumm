#!/usr/bin/env bash
# 下载中国区域 PMTiles 矢量底图到开发态包目录 data/maps（默认，可由 OUT 或 MAP_PACK_DIR 调整）。
# 依赖：curl、tar 与 pmtiles CLI；缺少 CLI 时自动下载 Linux x86_64 版本。
# 用法：BUILD=20261116 MAXZOOM=8 bash scripts/fetch-china-pmtiles.sh
set -euo pipefail

BUILD=${BUILD:-20261116}
BBOX=${BBOX:-73.5,3.8,135.1,53.6}
MAXZOOM=${MAXZOOM:-8}
OUT=${OUT:-data/maps/china.pmtiles}
EXE=${PMTILES:-data/pmtiles-bin/pmtiles}

if [ ! -x "$EXE" ]; then
  mkdir -p data/pmtiles-bin
  curl -L -o /tmp/go-pmtiles.tar.gz \
    "https://github.com/protomaps/go-pmtiles/releases/download/v1.31.2/go-pmtiles_1.31.2_Linux_x86_64.tar.gz"
  tar -xzf /tmp/go-pmtiles.tar.gz -C data/pmtiles-bin
  EXE="data/pmtiles-bin/pmtiles"
fi

mkdir -p "$(dirname "$OUT")"
"$EXE" extract "https://build.protomaps.com/${BUILD}.pmtiles" "$OUT" \
  --bbox="$BBOX" --maxzoom="$MAXZOOM" --download-threads=8
ls -lh "$OUT"
ABS_OUT="$(cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")"
echo "已写入: $ABS_OUT"
RUNTIME_DIR="${MAP_PACK_DIR:-${APP_DATA_DIR:-./data}/maps}"
case "$RUNTIME_DIR" in
  /*) ;;
  *) RUNTIME_DIR="$(pwd)/$RUNTIME_DIR" ;;
esac
RUNTIME_DIR="$(realpath -m "$RUNTIME_DIR" 2>/dev/null || printf '%s' "$RUNTIME_DIR")"
OUT_DIR="$(dirname "$ABS_OUT")"
if [ "$OUT_DIR" != "$RUNTIME_DIR" ]; then
  echo "WARN: 已写入目录与运行期扫描目录 $RUNTIME_DIR 不一致；请设置 MAP_PACK_DIR 或使用 OUT 对齐。" >&2
fi