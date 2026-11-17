#!/usr/bin/env bash
# 安装 PMTiles 瓦片包（在线下载或离线导入）
# 用法：
#   bash scripts/install-map-pack.sh -n cn -u https://example.com/cn.pmtiles -s <sha256>
#   bash scripts/install-map-pack.sh -n cn -f /opt/pkg/cn.pmtiles
set -euo pipefail

NAME=""; URL=""; FILE=""; SHA=""; PACK_DIR="data/maps"
while getopts "n:u:f:s:d:" opt; do
  case "$opt" in
    n) NAME="$OPTARG" ;;
    u) URL="$OPTARG" ;;
    f) FILE="$OPTARG" ;;
    s) SHA="$OPTARG" ;;
    d) PACK_DIR="$OPTARG" ;;
    *) echo "usage: $0 -n name [-u url | -f file] [-s sha256] [-d pack-dir]"; exit 1 ;;
  esac
done
[ -n "$NAME" ] || { echo "missing -n name"; exit 1; }
[[ "$NAME" =~ ^[a-zA-Z0-9_-]{1,64}$ ]] || { echo "invalid name"; exit 1; }
[ -n "$URL" ] || [ -n "$FILE" ] || { echo "need -u or -f"; exit 1; }

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DIR="$ROOT/$PACK_DIR"
mkdir -p "$DIR"
TARGET="$DIR/$NAME.pmtiles"
TEMP="$DIR/$NAME.downloading"

cleanup() { rm -f "$TEMP"; }
trap cleanup EXIT

if [ -n "$URL" ]; then
  echo "downloading $URL"
  curl -L --fail -o "$TEMP" "$URL"
else
  cp "$FILE" "$TEMP"
fi

SIZE=$(wc -c < "$TEMP" | tr -d ' ')
[ "$SIZE" -ge 128 ] || { echo "file too small"; exit 1; }
MAGIC=$(head -c 7 "$TEMP")
[ "$MAGIC" = "PMTiles" ] || { echo "not a PMTiles file"; exit 1; }

if [ -n "$SHA" ]; then
  ACTUAL=$(sha256sum "$TEMP" | awk '{print $1}')
  [ "$ACTUAL" = "$(echo "$SHA" | tr 'A-Z' 'a-z')" ] || { echo "sha256 mismatch: $ACTUAL"; exit 1; }
fi

mv -f "$TEMP" "$TARGET"
HASH=$(sha256sum "$TARGET" | awk '{print $1}')
SOURCE="$URL"; [ -n "$SOURCE" ] || SOURCE="$FILE"
printf '{"name":"%s","source":"%s","sha256":"%s","installedAt":"%s"}\n' \
  "$NAME" "$SOURCE" "$HASH" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > "$DIR/$NAME.manifest.json"

echo "installed $TARGET"
echo "sha256=$HASH"
RUNTIME_DIR="${MAP_PACK_DIR:-${APP_DATA_DIR:-./data}/maps}"
case "$RUNTIME_DIR" in
  /*) ;;
  *) RUNTIME_DIR="$ROOT/$RUNTIME_DIR" ;;
esac
RUNTIME_DIR="$(realpath -m "$RUNTIME_DIR" 2>/dev/null || printf '%s' "$RUNTIME_DIR")"
DIR_NORM="$(realpath -m "$DIR" 2>/dev/null || printf '%s' "$DIR")"
if [ "$DIR_NORM" != "$RUNTIME_DIR" ]; then
  echo "WARN: 安装目录 $DIR_NORM 与运行期扫描目录 $RUNTIME_DIR 不一致；请用 -d 或 MAP_PACK_DIR 对齐。" >&2
fi