#!/usr/bin/env bash
# 幂等补齐地图字形分片（PMTiles 矢量底图 glyphs），默认写入 web/public/fonts/Noto Sans Regular。
# 用法：bash scripts/fetch-map-glyphs.sh [-DryRun 通过环境变量 DRY_RUN=1]
set -euo pipefail

OUT=${OUT:-web/public/fonts/Noto Sans Regular}
BASE_URL=${BASE_URL:-https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular}
RANGES=${RANGES:-}
ALL=${ALL:-0}
FORCE=${FORCE:-0}
DRY_RUN=${DRY_RUN:-0}
FROM_JAR=${FROM_JAR:-}
FROM_DIR=${FROM_DIR:-}
TIMEOUT_SEC=${TIMEOUT_SEC:-30}

ANCHOR_SHA="62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397"
BASELINE="0-255 256-511 512-767 768-1023 1024-1279 1280-1535 8192-8447 8448-8703"
GAPS="1536-1791 6144-6399 7680-7935"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
case "$OUT" in
  /*) ;;
  *) OUT="$ROOT/$OUT" ;;
esac
OUT="$(realpath -m "$OUT" 2>/dev/null || printf '%s' "$OUT")"
TMP_DIR="$ROOT/data/glyph-tmp"

if [ -n "$FROM_JAR" ] && [ -n "$FROM_DIR" ]; then
  echo "参数错误：FROM_JAR 与 FROM_DIR 只能选一个"
  exit 2
fi
if [ -n "$FROM_JAR" ]; then
  case "$FROM_JAR" in
    /*) ;;
    *) FROM_JAR="$ROOT/$FROM_JAR" ;;
  esac
  [ -f "$FROM_JAR" ] || { echo "参数错误：FROM_JAR 不存在 $FROM_JAR"; exit 2; }
fi
if [ -n "$FROM_DIR" ]; then
  case "$FROM_DIR" in
    /*) ;;
    *) FROM_DIR="$ROOT/$FROM_DIR" ;;
  esac
  [ -d "$FROM_DIR" ] || { echo "参数错误：FROM_DIR 不存在 $FROM_DIR"; exit 2; }
fi

if [ "$ALL" = "1" ]; then
  echo "提示：ALL=1 覆盖 256 个分片，预估 20~30 MB；建议先 DRY_RUN=1 核对计划。"
fi

is_glyph() {
  local p="$1" r="$2"
  [ -f "$p" ] || return 1
  [[ "$r" =~ ^([0-9]+)-([0-9]+)$ ]] || return 1
  local start=${BASH_REMATCH[1]} end=${BASH_REMATCH[2]} max size first
  [ $((start % 256)) -eq 0 ] || return 1
  max=$((start + 255))
  if [ "$max" -gt 65535 ]; then max=65535; fi
  [ "$end" -eq "$max" ] || return 1
  size=$(wc -c < "$p" | tr -d ' ')
  [ "$size" -ge 1024 ] || return 1
  first=$(head -c 1 "$p" | od -An -tx1 | tr -d ' \n')
  [ "$first" = "0a" ] || [ "$first" = "1a" ]
}

fetch_upstream() {
  local r="$1" t="$2" hdr="$2.hdr" code ctype
  code=$(curl -sS -L --max-time "$TIMEOUT_SEC" -D "$hdr" -o "$t" -w "%{http_code}" "$BASE_URL/$r.pbf" 2>/dev/null || true)
  if [ "$code" != "200" ]; then
    rm -f "$t" "$hdr"
    echo "HTTP $code"
    return 1
  fi
  ctype=$(grep -i '^content-type:' "$hdr" | tail -1 | tr -d '\r' | sed 's/^[^:]*: *//')
  rm -f "$hdr"
  case "$ctype" in
    *text/html*)
      rm -f "$t"
      echo "响应类型为 text/html（疑似 SPA fallback）"
      return 1
      ;;
  esac
  return 0
}

if [ "$ALL" = "1" ]; then
  RANGE_LIST=""
  for i in $(seq 0 255); do
    s=$((i * 256))
    e=$((s + 255))
    if [ "$e" -gt 65535 ]; then e=65535; fi
    RANGE_LIST="$RANGE_LIST $s-$e"
  done
else
  RANGE_LIST="$BASELINE $GAPS $RANGES"
fi
RANGE_LIST=$(printf '%s\n' $RANGE_LIST | awk 'NF && !seen[$0]++')

SOURCE="upstream"
if [ -n "$FROM_JAR" ]; then SOURCE="jar"; elif [ -n "$FROM_DIR" ]; then SOURCE="dir"; fi

PLANNED=$(printf '%s\n' $RANGE_LIST | grep -c . || true)
ADDED=0
SKIPPED=0
FAILED=0
BYTES=0
ANCHOR_FAILED=0
FAILED_RANGES=""

cleanup() {
  find "$TMP_DIR" -maxdepth 1 -name ".*.pbf.$$.part*" -type f -delete 2>/dev/null || true
}
trap cleanup EXIT

if [ "$DRY_RUN" != "1" ]; then
  mkdir -p "$OUT"
  mkdir -p "$TMP_DIR"
fi

for r in $RANGE_LIST; do
  target="$OUT/$r.pbf"
  if [ "$FORCE" != "1" ] && is_glyph "$target" "$r"; then
    SKIPPED=$((SKIPPED + 1))
    continue
  fi
  if [ "$DRY_RUN" = "1" ]; then
    continue
  fi

  tmp="$TMP_DIR/.$r.pbf.$$.part"
  rm -f "$tmp"
  ok=1
  err=""
  if [ "$SOURCE" = "jar" ]; then
    if ! unzip -p "$FROM_JAR" "BOOT-INF/classes/static/fonts/Noto Sans Regular/$r.pbf" > "$tmp" 2>/dev/null || [ ! -s "$tmp" ]; then
      ok=0
      err="jar 内缺少该分片"
    fi
  elif [ "$SOURCE" = "dir" ]; then
    if ! cp "$FROM_DIR/$r.pbf" "$tmp" 2>/dev/null; then
      ok=0
      err="源目录缺少该分片"
    fi
  else
    err=$(fetch_upstream "$r" "$tmp") || ok=0
    if [ -n "$err" ]; then ok=0; fi
  fi

  if [ $ok -eq 1 ] && ! is_glyph "$tmp" "$r"; then
    ok=0
    err="内容校验失败（长度不足或首字节不合法）"
  fi

  if [ $ok -eq 1 ] && [ "$r" = "0-255" ]; then
    h=$(sha256sum "$tmp" | awk '{print $1}')
    if [ "$h" != "$ANCHOR_SHA" ]; then
      echo "锚点校验失败：0-255.pbf sha256=$h"
      rm -f "$tmp"
      ANCHOR_FAILED=1
      break
    fi
  fi

  if [ $ok -eq 1 ]; then
    size=$(wc -c < "$tmp" | tr -d ' ')
    mv -f "$tmp" "$target"
    BYTES=$((BYTES + size))
    ADDED=$((ADDED + 1))
  else
    echo "失败 $r: ${err:-未知错误}"
    rm -f "$tmp"
    FAILED=$((FAILED + 1))
    FAILED_RANGES="$FAILED_RANGES $r"
  fi
done

echo "target=$OUT"
echo "planned=$PLANNED"
echo "added=$ADDED"
echo "skipped=$SKIPPED"
echo "failed=$FAILED"
echo "bytes=$BYTES"
echo "source=$SOURCE"
echo "failedRanges=$(printf '%s' "$FAILED_RANGES" | sed 's/^ //; s/ /,/g')"

if [ "$ANCHOR_FAILED" = "1" ]; then exit 3; fi
if [ "$FAILED" -gt 0 ]; then exit 1; fi
exit 0