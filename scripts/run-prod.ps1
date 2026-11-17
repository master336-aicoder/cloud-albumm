<#
.SYNOPSIS
    CloudAlbum 生产启动脚本（Windows）。
.DESCRIPTION
    以 prod profile 启动单 Jar（前端已内嵌），数据目录默认 ./data。
.PARAMETER Jar
    Jar 路径，默认 server/target/cloudalbum-server-0.1.0.jar
.PARAMETER Port
    HTTP 端口，默认 8080
.PARAMETER DataDir
    数据目录，默认仓库下 data
.PARAMETER Heap
    JVM 最大堆，默认 2g
.EXAMPLE
    .\scripts\run-prod.ps1 -Port 8080 -DataDir D:\CloudAlbum\data
#>
param(
    [string]$Jar = "",
    [int]$Port = 8080,
    [string]$DataDir = "",
    [string]$Heap = "2g"
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
if (-not $Jar) { $Jar = Join-Path $root "server/target/cloudalbum-server-0.1.0.jar" }
if (-not (Test-Path $Jar)) {
    throw "Jar 不存在：$Jar。请先执行 .\scripts\build-single-jar.ps1"
}
if (-not $DataDir) { $DataDir = Join-Path $root "data" }
New-Item -ItemType Directory -Force -Path $DataDir, (Join-Path $DataDir "logs") | Out-Null

if (-not $env:APP_SECRET_KEY) {
    Write-Warning "APP_SECRET_KEY 未设置，将使用临时密钥（重启后令牌与存储配置失效）"
}

$env:APP_DATA_DIR = $DataDir
$env:SERVER_PORT = "$Port"
Write-Host "CloudAlbum 启动：port=$Port data=$DataDir jar=$Jar" -ForegroundColor Cyan

& java "-Xms256m" "-Xmx$Heap" "-XX:+UseG1GC" `
    "-Dfile.encoding=UTF-8" "-Duser.timezone=Asia/Shanghai" `
    "-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT" `
    -jar $Jar "--spring.profiles.active=prod" "--server.port=$Port"