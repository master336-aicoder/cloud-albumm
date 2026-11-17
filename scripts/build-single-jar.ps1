$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
. "$root/scripts/lib/maven-env.ps1"
Set-MavenRepoEnv

Write-Host "构建前端..." -ForegroundColor Cyan
npm --prefix web run build
if ($LASTEXITCODE -ne 0) { throw "前端构建失败" }

$static = Join-Path $root "server/src/main/resources/static"
if (Test-Path $static) { Remove-Item $static -Recurse -Force }
New-Item -ItemType Directory -Path $static -Force | Out-Null
Copy-Item "web/dist/*" $static -Recurse -Force

Write-Host "打包后端（内嵌前端静态资源）..." -ForegroundColor Cyan
& "$root/server/mvnw.cmd" -f "$root/server/pom.xml" -DskipTests clean package
if ($LASTEXITCODE -ne 0) { throw "后端打包失败" }

& "$root/scripts/check-release-artifact.ps1" -Jar "$root/server/target/cloudalbum-server-0.1.0.jar"
if ($LASTEXITCODE -ne 0) { throw "发布物校验失败：jar 缺少 geo 模块或前端/字形资源" }

Write-Host "完成：server/target/cloudalbum-server-0.1.0.jar" -ForegroundColor Green