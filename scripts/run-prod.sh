#!/usr/bin/env bash
# CloudAlbum 生产启动脚本（Linux / macOS）
# 用法：
#   ./scripts/run-prod.sh                          # 默认读取 ./data 与 ./server/target/*.jar
#   APP_DATA_DIR=/var/lib/cloudalbum SERVER_PORT=8080 ./scripts/run-prod.sh
#   ./scripts/run-prod.sh /opt/cloudalbum/cloudalbum-server-0.1.0.jar
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${1:-$ROOT/server/target/cloudalbum-server-0.1.0.jar}"
DATA_DIR="${APP_DATA_DIR:-$ROOT/data}"
PORT="${SERVER_PORT:-8080}"
JAVA_OPTS="${JAVA_OPTS:--Xms256m -Xmx2g -XX:+UseG1GC}"

if [[ ! -f "$JAR" ]]; then
  echo "Jar 不存在：$JAR" >&2
  echo "请先执行 ./scripts/build-single-jar.ps1（Windows）或在 Linux 上 mvn package 并复制 web/dist 到 static" >&2
  exit 1
fi

mkdir -p "$DATA_DIR" "$DATA_DIR/logs"

if [[ -z "${APP_SECRET_KEY:-}" ]]; then
  echo "警告：APP_SECRET_KEY 未设置，将使用临时密钥（重启后令牌与存储配置失效）" >&2
fi

echo "CloudAlbum 启动：port=$PORT data=$DATA_DIR jar=$JAR"
exec java $JAVA_OPTS \
  -Dfile.encoding=UTF-8 \
  -Duser.timezone="${TZ:-Asia/Shanghai}" \
  -jar "$JAR" \
  --spring.profiles.active=prod \
  --server.port="$PORT"